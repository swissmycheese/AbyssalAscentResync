package com.abyssalascentresync.server;

import com.abyssalascentresync.AbyssalAscentResync;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = AbyssalAscentResync.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Deterrents {
    private static final long MANUAL_COOLDOWN_MS = 15_000;

    private static final Map<UUID, Long> manualCooldownUntil = new HashMap<>();
    private static final Set<UUID> pendingDebuffs = new HashSet<>();

    private Deterrents() {}

    /** Returns true if armed; false if on cooldown (and informs the player). */
    public static boolean checkAndArmManual(ServerPlayer sp) {
        final UUID id = sp.getUUID();
        final long now = System.currentTimeMillis();
        final long until = manualCooldownUntil.getOrDefault(id, 0L);
        if (now < until) {
            long sec = Math.max(1, (until - now + 999) / 1000);
            sp.sendSystemMessage(Component.literal("[AAR] Manual resync is on cooldown: " + sec + "s remaining."));
            return false;
        }
        manualCooldownUntil.put(id, now + MANUAL_COOLDOWN_MS);
        pendingDebuffs.add(id);
        return true;
    }

    /** EffectKeeper will call this AFTER it restores the player's effects. */
    public static void applyManualDebuffs(ServerPlayer sp) {
        // Nausea III 5s, Blindness 5s, Slowness 3s, Mining Fatigue 3s
        sp.addEffect(new MobEffectInstance(MobEffects.CONFUSION,         5 * 20, 2, false, true, true));
        sp.addEffect(new MobEffectInstance(MobEffects.BLINDNESS,         5 * 20, 0, false, true, true));
        sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 3 * 20, 0, false, true, true));
        sp.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN,      3 * 20, 0, false, true, true));
    }

    /** EffectKeeper queries this and consumes the flag. */
    public static boolean consumePendingDebuff(UUID id) {
        return pendingDebuffs.remove(id);
    }

    public static void clearFor(UUID id) {
        manualCooldownUntil.remove(id);
        pendingDebuffs.remove(id);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        clearFor(e.getEntity().getUUID());
    }
}
