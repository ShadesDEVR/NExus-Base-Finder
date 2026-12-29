package dev.nexusbasefinder.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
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
        playersKey = KeyBindingHelper.registerKeyMapping(new KeyMapping(
                "key.nexusbasefinder.toggle_players", InputConstants.Type.KEYSYM, InputConstants.KEY_R, CATEGORY));
        basesKey = KeyBindingHelper.registerKeyMapping(new KeyMapping(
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

        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(context -> {
            if (!highlightBases || DETECTIONS.isEmpty() || context.consumers() == null) return;
            Minecraft client = Minecraft.getInstance();
            if (client.player == null || client.level == null) return;
            Vec3 camera = client.gameRenderer.getMainCamera().position();
            var matrices = context.matrices();
            matrices.pushPose();
            matrices.translate(-camera.x, -camera.y, -camera.z);
            var lines = context.consumers().getBuffer(RenderType.lines());
            int rendered = 0;
            for (Detection detection : DETECTIONS) {
                if (rendered++ >= 180) break;
                AABB box = new AABB(detection.pos).inflate(0.002);
                float red = detection.kind.equals("Bed") ? 0.2f : 1.0f;
                float green = detection.kind.equals("Bed") ? 0.8f : 0.55f;
                float blue = detection.kind.equals("Bed") ? 1.0f : 0.1f;
                LevelRenderer.renderLineBox(matrices, lines, box, red, green, blue, 0.95f);
            }
            matrices.popPose();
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
