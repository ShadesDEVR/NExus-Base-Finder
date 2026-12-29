package dev.nexusbasefinder.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.List;

public final class NexusBaseFinderClient implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("nexusbasefinder", "main"));

    private static KeyMapping playersKey;
    private static KeyMapping basesKey;
    private static boolean highlightPlayers = false;
    private static boolean highlightBases = false;
    private static int tickCounter;
    private static int scanCursor;
    private static long activeScanChunk = Long.MIN_VALUE;
    private static long lastPlayerChunk = Long.MIN_VALUE;
    private static int activeBlockCursor;
    private static final int BLOCKS_PER_TICK = 16384;
    private static final int MAX_DETECTIONS = 10000;
    private static final List<Long> SCAN_CHUNKS = new ArrayList<>();
    private static final Set<Long> SCANNED_CHUNKS = new HashSet<>();
    private static final List<Detection> DETECTIONS = new ArrayList<>();
    private static final Set<BlockPos> DISMISSED_BLOCKS = new HashSet<>();
    private static int clusterCacheTick = Integer.MIN_VALUE;
    private static Detection cachedStrongest;
    private static List<Detection> cachedOtherClusters = List.of();

    @Override
    public void onInitializeClient() {
        playersKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.nexusbasefinder.toggle_players", InputConstants.Type.KEYBOARD, InputConstants.KEY_R, CATEGORY));
        basesKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.nexusbasefinder.toggle_bases", InputConstants.Type.KEYBOARD, InputConstants.KEY_B, CATEGORY));

        registerRadarHud();
        NexusBaseWorldRenderer.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (playersKey.consumeClick()) {
                highlightPlayers = !highlightPlayers;
                updatePlayerGlow(client);
                send(client, Component.literal("Player highlighting " + (highlightPlayers ? "ON" : "OFF")));
            }
            while (basesKey.consumeClick()) {
                highlightBases = !highlightBases;
                if (highlightBases) beginLoadedChunkScan(client);
                send(client, Component.literal("Base block highlights " + (highlightBases ? "ON" : "OFF")
                        + (highlightBases ? " — " + DETECTIONS.size() + " markers found" : "")));
            }

            // Dismiss only the block under the crosshair on a left-click.
            if (highlightBases && client.options.keyAttack.consumeClick()
                    && client.hitResult instanceof BlockHitResult hit) {
                BlockPos clicked = hit.getBlockPos().immutable();
                DISMISSED_BLOCKS.add(clicked);
                DETECTIONS.removeIf(d -> d.pos.equals(clicked));
                cachedStrongest = null;
                cachedOtherClusters = List.of();
                clusterCacheTick = Integer.MIN_VALUE;
            }

            if (highlightPlayers) updatePlayerGlow(client);
            if (highlightBases && client.level != null && client.player != null) {
                tickCounter++;
                long playerChunk = chunkKey(client.player.blockPosition().getX() >> 4,
                        client.player.blockPosition().getZ() >> 4);
                if (playerChunk != lastPlayerChunk) {
                    // Re-entering a chunk forces a fresh full-height scan of that chunk.
                    if (lastPlayerChunk != Long.MIN_VALUE) {
                        SCANNED_CHUNKS.remove(playerChunk);
                        removeChunkDetections(playerChunk);
                    }
                    lastPlayerChunk = playerChunk;
                    refreshChunkQueue(client);
                } else if (tickCounter % 40 == 0) {
                    refreshChunkQueue(client);
                }
                // Prune broken/replaced blocks immediately; keep all other markers.
                removeChangedDetections(client);
                // Scan only chunks that are already loaded; never request/generate chunks.
                scanNextLoadedChunks(client, BLOCKS_PER_TICK);
            }
            if (client.level == null) {
                DETECTIONS.clear();
                DISMISSED_BLOCKS.clear();
                cachedStrongest = null;
                cachedOtherClusters = List.of();
                clusterCacheTick = Integer.MIN_VALUE;
                SCAN_CHUNKS.clear();
                SCANNED_CHUNKS.clear();
                scanCursor = 0;
                tickCounter = 0;
                lastPlayerChunk = Long.MIN_VALUE;
            }
        });


    }


    private static void registerRadarHud() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("nexusbasefinder", "radar_hud"), graphics -> {
            Minecraft client = Minecraft.getInstance();
            if (!highlightBases || client.player == null || client.level == null) return;
            List<String> lines = radarLines(client);
            int y = 12;
            for (String line : lines) {
                graphics.text(client.font, line, 10, y, 0xFFFFFFFF);
                y += 12;
            }
        });
    }

    private static List<String> radarLines(Minecraft client) {
        List<String> lines = new ArrayList<>();
        if (DETECTIONS.isEmpty()) {
            lines.add("NEXUS RADAR  |  Scanning loaded chunks...");
            lines.add("No suspicious blocks found yet");
            return lines;
        }
        Detection nearest = strongestClusterTarget(client);
        double dx = nearest.pos.getX() + 0.5 - client.player.getX();
        double dz = nearest.pos.getZ() + 0.5 - client.player.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz
                + Math.pow(nearest.pos.getY() + 0.5 - client.player.getY(), 2));
        String direction = direction(dx, dz);
        int nearby = 0;
        for (Detection detection : DETECTIONS) {
            double bx = detection.pos.getX() - nearest.pos.getX();
            double by = detection.pos.getY() - nearest.pos.getY();
            double bz = detection.pos.getZ() - nearest.pos.getZ();
            if (bx * bx + by * by + bz * bz <= 24 * 24) nearby++;
        }
        lines.add("NEXUS BASE RADAR  |  " + DETECTIONS.size() + " markers");
        lines.add("STRONGEST BASE CLUSTER: " + nearby + " markers  |  SCORE: " + clusterScore(nearest, 24));
        lines.add("TARGET: " + nearest.kind);
        lines.add("XYZ: " + nearest.pos.getX() + "  " + nearest.pos.getY() + "  " + nearest.pos.getZ());
        lines.add("DISTANCE: " + Math.round(distance) + " blocks  |  DIRECTION: " + direction);
        List<Detection> otherClusters = cachedOtherClusters;
        for (int i = 0; i < otherClusters.size(); i++) {
            Detection other = otherClusters.get(i);
            lines.add("OTHER BASE " + (i + 1) + ": " + other.kind + " @ "
                    + other.pos.getX() + ", " + other.pos.getY() + ", " + other.pos.getZ()
                    + "  SCORE " + clusterScore(other, 24));
        }
        return lines;
    }

    private static Detection strongestClusterTarget(Minecraft client) {
        int now = client.player.tickCount;
        if (cachedStrongest != null && now - clusterCacheTick < 20) return cachedStrongest;
        Detection best = DETECTIONS.get(0);
        int bestScore = -1;
        double bestDistance = Double.MAX_VALUE;
        for (Detection candidate : DETECTIONS) {
            int score = clusterScore(candidate, 24);
            double distance = candidate.pos.distToCenterSqr(client.player.position());
            if (score > bestScore || (score == bestScore && distance < bestDistance)) {
                best = candidate;
                bestScore = score;
                bestDistance = distance;
            }
        }
        cachedStrongest = best;
        clusterCacheTick = now;
        cachedOtherClusters = calculateOtherClusterTargets(best, 2);
        return best;
    }

    private static List<Detection> calculateOtherClusterTargets(Detection strongest, int limit) {
        List<Detection> ranked = new ArrayList<>(DETECTIONS);
        ranked.sort((a, b) -> Integer.compare(clusterScore(b, 24), clusterScore(a, 24)));
        List<Detection> selected = new ArrayList<>();
        selected.add(strongest);
        List<Detection> result = new ArrayList<>();
        for (Detection candidate : ranked) {
            if (candidate == strongest) continue;
            boolean separated = true;
            for (Detection chosen : selected) {
                if (candidate.pos.distToCenterSqr(new net.minecraft.world.phys.Vec3(chosen.pos.getX() + 0.5, chosen.pos.getY() + 0.5, chosen.pos.getZ() + 0.5)) < 24.0 * 24.0) {
                    separated = false;
                    break;
                }
            }
            if (separated) {
                result.add(candidate);
                selected.add(candidate);
                if (result.size() >= limit) break;
            }
        }
        return result;
    }

    private static int clusterScore(Detection center, int radius) {
        int score = 0;
        int radiusSq = radius * radius;
        for (Detection detection : DETECTIONS) {
            double dx = detection.pos.getX() - center.pos.getX();
            double dy = detection.pos.getY() - center.pos.getY();
            double dz = detection.pos.getZ() - center.pos.getZ();
            if (dx * dx + dy * dy + dz * dz <= radiusSq) {
                score += detection.kind.equals("Chest") || detection.kind.equals("Barrel")
                        || detection.kind.equals("Shulker Box") ? 2 : 1;
            }
        }
        return score;
    }

    private static String direction(double dx, double dz) {
        String horizontal = dx > 2 ? "E" : dx < -2 ? "W" : "";
        String vertical = dz > 2 ? "S" : dz < -2 ? "N" : "";
        if (horizontal.isEmpty() && vertical.isEmpty()) return "HERE";
        if (horizontal.isEmpty()) return vertical;
        if (vertical.isEmpty()) return horizontal;
        return vertical + horizontal;
    }

    private static void send(Minecraft client, Component message) {
        if (client.player == null) return;
        client.player.sendSystemMessage(message);
    }

    private static void beginLoadedChunkScan(Minecraft client) {
        DETECTIONS.clear();
        DISMISSED_BLOCKS.clear();
        cachedStrongest = null;
        cachedOtherClusters = List.of();
        clusterCacheTick = Integer.MIN_VALUE;
        SCANNED_CHUNKS.clear();
        SCAN_CHUNKS.clear();
        scanCursor = 0;
        activeScanChunk = Long.MIN_VALUE;
        activeBlockCursor = 0;
        refreshChunkQueue(client);
    }

    private static void refreshChunkQueue(Minecraft client) {
        if (client.level == null || client.player == null) return;
        int pcx = client.player.blockPosition().getX() >> 4;
        int pcz = client.player.blockPosition().getZ() >> 4;
        int radius = Math.max(2, Math.min(8, client.options.renderDistance().get())); // Bound the queue to loaded view distance.
        List<Long> next = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = pcx + dx;
                int z = pcz + dz;
                long key = chunkKey(x, z);
                if (!SCANNED_CHUNKS.contains(key)) next.add(key);
            }
        }
        next.sort(Comparator.comparingLong(key -> {
            int x = (int)(key >> 32);
            int z = (int)(long)key;
            long dx = x - pcx, dz = z - pcz;
            return dx * dx + dz * dz;
        }));
        if (activeScanChunk != Long.MIN_VALUE && next.remove(activeScanChunk)) {
            next.add(0, activeScanChunk);
        }
        SCAN_CHUNKS.clear();
        SCAN_CHUNKS.addAll(next);
        scanCursor = 0;
    }

    private static void removeChunkDetections(long key) {
        int chunkX = (int)(key >> 32);
        int chunkZ = (int)key;
        DETECTIONS.removeIf(d -> (d.pos.getX() >> 4) == chunkX && (d.pos.getZ() >> 4) == chunkZ);
        cachedStrongest = null;
        cachedOtherClusters = List.of();
        clusterCacheTick = Integer.MIN_VALUE;
    }

    private static void removeChangedDetections(Minecraft client) {
        if (client.level == null || DETECTIONS.isEmpty()) return;
        boolean changed = DETECTIONS.removeIf(d -> {
            if (!client.level.hasChunkAt(d.pos)) return false;
            boolean noLongerTarget = targetName(client.level.getBlockState(d.pos)) == null;
            if (noLongerTarget) DISMISSED_BLOCKS.remove(d.pos);
            return noLongerTarget;
        });
        if (changed) {
            cachedStrongest = null;
            cachedOtherClusters = List.of();
            clusterCacheTick = Integer.MIN_VALUE;
        }
    }

    private static void scanNextLoadedChunks(Minecraft client, int blockBudget) {
        if (client.level == null || client.player == null) return;
        int remaining = blockBudget;
        while (remaining > 0 && scanCursor < SCAN_CHUNKS.size()) {
            long key = SCAN_CHUNKS.get(scanCursor);
            int chunkX = (int)(key >> 32);
            int chunkZ = (int)key;
            var level = client.level;
            int minY = level.getMinY();
            int height = level.getMaxY() - minY;
            if (height <= 0) {
                SCANNED_CHUNKS.add(key);
                scanCursor++;
                activeScanChunk = Long.MIN_VALUE;
                activeBlockCursor = 0;
                continue;
            }
            int probeY = Math.max(minY, Math.min(level.getMaxY() - 1,
                    client.player.blockPosition().getY()));
            if (!level.hasChunkAt(new BlockPos((chunkX << 4) + 8, probeY, (chunkZ << 4) + 8))) {
                scanCursor++;
                activeScanChunk = Long.MIN_VALUE;
                activeBlockCursor = 0;
                continue;
            }
            if (activeScanChunk != key) {
                activeScanChunk = key;
                activeBlockCursor = 0;
            }
            int totalBlocks = 256 * height;
            int slice = Math.min(remaining, totalBlocks - activeBlockCursor);
            int baseX = chunkX << 4;
            int baseZ = chunkZ << 4;
            for (int i = 0; i < slice; i++) {
                int index = activeBlockCursor++;
                int localX = index / (16 * height);
                int remainder = index % (16 * height);
                int localZ = remainder / height;
                int y = minY + (remainder % height);
                BlockPos pos = new BlockPos(baseX + localX, y, baseZ + localZ);
                BlockState state = level.getBlockState(pos);
                String name = targetName(state);
                if (name != null && !DISMISSED_BLOCKS.contains(pos) && DETECTIONS.size() < MAX_DETECTIONS) {
                    DETECTIONS.add(new Detection(pos.immutable(), name));
                }
            }
            remaining -= slice;
            if (activeBlockCursor >= totalBlocks) {
                SCANNED_CHUNKS.add(key);
                scanCursor++;
                activeScanChunk = Long.MIN_VALUE;
                activeBlockCursor = 0;
                // Do not sort the entire detection list after every chunk.
            }
        }
    }

    private static long chunkKey(int x, int z) {
        return ((long)x << 32) | (z & 0xffffffffL);
    }

    private static String targetName(BlockState state) {
        if (state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST)) return "Chest";
        if (state.is(Blocks.ENDER_CHEST)) return "Ender Chest";
        if (state.getBlock() instanceof net.minecraft.world.level.block.BedBlock) return "Bed";
        if (state.is(Blocks.BARREL)) return "Barrel";
        if (state.is(Blocks.CRAFTING_TABLE)) return "Crafting Table";
        if (state.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock) return "Shulker Box";
        if (state.getBlock() instanceof net.minecraft.world.level.block.SignBlock) return "Sign";
        if (state.is(Blocks.FURNACE)) return "Furnace";
        if (state.is(Blocks.SMOKER)) return "Smoker";
        if (state.is(Blocks.BLAST_FURNACE)) return "Blast Furnace";
        if (state.is(Blocks.HOPPER)) return "Hopper";
        if (state.is(Blocks.DISPENSER) || state.is(Blocks.DROPPER)) return "Dispenser";
        if (state.is(Blocks.BREWING_STAND)) return "Brewing Stand";
        if (state.is(Blocks.LECTERN)) return "Lectern";
        if (state.is(Blocks.COMPOSTER)) return "Composter";
        if (state.is(Blocks.ENCHANTING_TABLE)) return "Enchanting Table";
        if (state.is(Blocks.LOOM) || state.is(Blocks.CARTOGRAPHY_TABLE)
                || state.is(Blocks.SMITHING_TABLE) || state.is(Blocks.STONECUTTER)) return "Workstation";
        if (state.is(Blocks.ANVIL) || state.is(Blocks.CHIPPED_ANVIL) || state.is(Blocks.DAMAGED_ANVIL)) return "Anvil";
        return null;
    }

    private static void updatePlayerGlow(Minecraft client) {
        if (client.level == null) return;
        for (Player player : client.level.players()) {
            if (player != client.player) player.setGlowingTag(highlightPlayers);
        }
    }

    static boolean isBaseHighlighting() { return highlightBases; }
    static List<BlockPos> renderTargets() {
        List<BlockPos> positions = new ArrayList<>();
        for (Detection detection : DETECTIONS) {
            if (positions.size() >= 512) break;
            positions.add(detection.pos);
        }
        return positions;
    }
    static BlockPos radarTarget() {
        if (DETECTIONS.isEmpty() || Minecraft.getInstance().player == null) return null;
        return strongestClusterTarget(Minecraft.getInstance()).pos;
    }

    private record Detection(BlockPos pos, String kind) {}
}
