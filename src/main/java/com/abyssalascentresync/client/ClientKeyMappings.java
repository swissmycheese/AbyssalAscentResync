package com.abyssalascentresync.client;

import com.abyssalascentresync.AbyssalAscentResync;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = AbyssalAscentResync.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientKeyMappings {
    public static KeyMapping ULTRA_HARD_RESYNC;

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent e) {
        // Bind Ultra-Hard resync to F8
        ULTRA_HARD_RESYNC = new KeyMapping("key.abyssalascentresync.ultra_hard", GLFW.GLFW_KEY_F8, "key.categories.misc");
        e.register(ULTRA_HARD_RESYNC);
    }

    private ClientKeyMappings() {}
}
