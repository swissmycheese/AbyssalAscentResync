package com.abyssalascentresync.client;

import com.abyssalascentresync.AbyssalAscentResync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = AbyssalAscentResync.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ClientKeyHandler {

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        if (ClientKeyMappings.ULTRA_HARD_RESYNC == null) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;

        while (ClientKeyMappings.ULTRA_HARD_RESYNC.consumeClick()) {
            // Clear carried to avoid ghost cursor item
            if (mc.player.containerMenu != null) {
                mc.player.containerMenu.setCarried(ItemStack.EMPTY);
            }

            ClientPacketListener net = mc.getConnection();
            boolean sent = false;
            if (net != null) {
                try { net.sendCommand("aarultrahardresync"); sent = true; } catch (Throwable ignored) {}
                if (!sent) { try { net.sendChat("/aarultrahardresync"); sent = true; } catch (Throwable ignored) {} }
            }
            mc.player.sendSystemMessage(Component.literal(sent
                    ? "[AAR] Requested ULTRA-HARD resync (server respawn + snapback)"
                    : "[AAR] Could not send resync command"));
        }
    }

    private ClientKeyHandler() {}
}
