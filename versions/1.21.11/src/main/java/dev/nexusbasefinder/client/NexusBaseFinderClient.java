package dev.nexusbasefinder.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class NexusBaseFinderClient implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("nexusbasefinder", "main"));

    private static KeyMapping openPanelKey;
    private static KeyMapping scanKey;
    private static KeyMapping playersKey;

    private static boolean scanning = true;
    private static boolean highlightPlayers = true;
    private static int tickCounter;
    private static final List<Detection> DETECTIONS = new ArrayList<>();

    @Override
    public void onInitializeClient() {
        openPanelKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.nexusbasefinder.open_panel", InputConstants.Type.KEYSYM, InputConstants.KEY_R, CATEGORY));
        scanKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.nexusbasefinder.toggle_scan", InputConstants.Type.KEYSYM, InputConstants.KEY_V, CATEGORY));
        playersKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.nexusbasefinder.toggle_players", InputConstants.Type.KEYSYM, InputConstants.KEY_B, CATEGORY));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openPanelKey.consumeClick()) {
                if (client.player != null) {
                    client.player.displayClientMessage(Component.literal(
                            "NEXUS SCANNER  |  " + (scanning ? "SCANNING" : "PAUSED")
                                    + "  |  " + DETECTIONS.size() + " detections"), false);
                    for (Detection d : DETECTIONS.stream().limit(12).toList()) {
                        client.player.displayClientMessage(Component.literal(
                                d.name + "  [" + d.pos.getX() + ", " + d.pos.getY() + ", " + d.pos.getZ() + "]"), false);
                    }
                }
            }
            while (scanKey.consumeClick()) {
                scanning = !scanning;
                if (client.player != null) client.player.displayClientMessage(
                        Component.literal("Nexus scanning " + (scanning ? "enabled" : "paused")), true);
            }
            while (playersKey.consumeClick()) {
                highlightPlayers = !highlightPlayers;
                updatePlayerGlow(client);
                if (client.player != null) client.player.displayClientMessage(
                        Component.literal("Player highlighting " + (highlightPlayers ? "enabled" : "disabled")), true);
            }

            if (scanning && client.level != null && client.player != null && ++tickCounter >= 40) {
                tickCounter = 0;
                scanLoadedArea(client);
            }
        });
    }

    private static void scanLoadedArea(Minecraft client) {
        var level = client.level;
        var player = client.player;
        if (level == null || player == null) return;

        int cx = player.blockPosition().getX();
        int cy = player.blockPosition().getY();
        int cz = player.blockPosition().getZ();
        int horizontal = 32;
        int vertical = 24;
        List<Detection> found = new ArrayList<>();

        for (int x = cx - horizontal; x <= cx + horizontal; x++) {
            for (int z = cz - horizontal; z <= cz + horizontal; z++) {
                for (int y = Math.max(level.getMinY(), cy - vertical);
                     y <= Math.min(level.getMaxY() - 1, cy + vertical); y++) {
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
        if (state.is(Blocks.WHITE_BED) || state.is(Blocks.RED_BED) || state.getBlock() instanceof net.minecraft.world.level.block.BedBlock) return "Bed";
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

    private record Detection(BlockPos pos, String name) {}
}
