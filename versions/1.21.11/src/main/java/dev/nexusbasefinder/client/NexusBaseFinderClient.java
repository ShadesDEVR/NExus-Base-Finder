package dev.nexusbasefinder.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class NexusBaseFinderClient implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("nexusbasefinder", "main"));

    private static KeyMapping playersKey;
    private static KeyMapping basesKey;
    private static boolean highlightPlayers = false;
    private static boolean highlightBases = false;
    private static int tickCounter;
    private static final List<Detection> DETECTIONS = new ArrayList<>();

    @Override
    public void onInitializeClient() {
        playersKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.nexusbasefinder.toggle_players", InputConstants.Type.KEYSYM, InputConstants.KEY_R, CATEGORY));
        basesKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.nexusbasefinder.toggle_bases", InputConstants.Type.KEYSYM, InputConstants.KEY_B, CATEGORY));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (playersKey.consumeClick()) {
                highlightPlayers = !highlightPlayers;
                updatePlayerGlow(client);
                send(client, Component.literal("Player highlighting " + (highlightPlayers ? "ON" : "OFF")));
            }
            while (basesKey.consumeClick()) {
                highlightBases = !highlightBases;
                if (highlightBases) scanLoadedArea(client);
                send(client, Component.literal("Base block highlights " + (highlightBases ? "ON" : "OFF")
                        + (highlightBases ? " — " + DETECTIONS.size() + " markers found" : "")));
            }

            if (highlightPlayers) updatePlayerGlow(client);
            if (highlightBases && client.level != null && client.player != null && ++tickCounter >= 40) {
                tickCounter = 0;
                scanLoadedArea(client);
            }
            if (client.level == null) {
                DETECTIONS.clear();
                tickCounter = 0;
            }
        });

        // Draw lightweight client-side particle tracers instead of depending on
        // version-specific world-render internals. This works across both target versions.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!highlightBases || client.level == null || client.player == null) return;
            if (client.player.tickCount % 6 != 0) return;
            Vec3 eye = client.player.getEyePosition();
            int shown = 0;
            for (Detection detection : DETECTIONS) {
                if (shown++ >= 16) break;
                Vec3 target = Vec3.atCenterOf(detection.pos);
                Vec3 delta = target.subtract(eye);
                double distance = delta.length();
                int steps = Math.min(18, Math.max(2, (int) (distance / 3.0)));
                for (int i = 1; i <= steps; i++) {
                    double t = (double) i / steps;
                    Vec3 point = eye.add(delta.scale(t));
                    client.level.addParticle(
                            detection.kind.equals("Bed") ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.END_ROD,
                            point.x, point.y, point.z, 0.0, 0.0, 0.0);
                }
                client.level.addParticle(ParticleTypes.END_ROD,
                        target.x, target.y + 0.4, target.z, 0.0, 0.02, 0.0);
            }
        });
    }

    private static void send(Minecraft client, Component message) {
        if (client.player == null) return;
        client.player.displayClientMessage(message, true);
    }

    private static void scanLoadedArea(Minecraft client) {
        var level = client.level;
        var player = client.player;
        if (level == null || player == null) return;

        int cx = player.blockPosition().getX();
        int cy = player.blockPosition().getY();
        int cz = player.blockPosition().getZ();
        List<Detection> found = new ArrayList<>();

        for (int x = cx - 32; x <= cx + 32; x++) {
            for (int z = cz - 32; z <= cz + 32; z++) {
                for (int y = Math.max(level.getMinY(), cy - 24);
                     y <= Math.min(level.getMaxY() - 1, cy + 24); y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.hasChunkAt(pos)) continue;
                    BlockState state = level.getBlockState(pos);
                    String name = targetName(state);
                    if (name != null) {
                        found.add(new Detection(pos.immutable(), name));
                        if (found.size() >= 500) break;
                    }
                }
                if (found.size() >= 500) break;
            }
            if (found.size() >= 500) break;
        }
        DETECTIONS.clear();
        DETECTIONS.addAll(found);
        DETECTIONS.sort(Comparator.comparingDouble(d -> d.pos.distToCenterSqr(player.position())));
    }

    private static String targetName(BlockState state) {
        if (state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST)) return "Chest";
        if (state.is(Blocks.ENDER_CHEST)) return "Ender Chest";
        if (state.getBlock() instanceof net.minecraft.world.level.block.BedBlock) return "Bed";
        if (state.is(Blocks.BARREL)) return "Barrel";
        if (state.is(Blocks.CRAFTING_TABLE)) return "Crafting Table";
        if (state.is(Blocks.SHULKER_BOX)) return "Shulker Box";
        if (state.is(Blocks.FURNACE)) return "Furnace";
        if (state.is(Blocks.SMOKER)) return "Smoker";
        if (state.is(Blocks.ANVIL) || state.is(Blocks.CHIPPED_ANVIL) || state.is(Blocks.DAMAGED_ANVIL)) return "Anvil";
        return null;
    }

    private static void updatePlayerGlow(Minecraft client) {
        if (client.level == null) return;
        for (Player player : client.level.players()) {
            if (player != client.player) player.setGlowingTag(highlightPlayers);
        }
    }

    private record Detection(BlockPos pos, String kind) {}
}
