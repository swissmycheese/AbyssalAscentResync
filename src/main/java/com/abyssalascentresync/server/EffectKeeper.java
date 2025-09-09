package com.abyssalascentresync.server;

import com.abyssalascentresync.AbyssalAscentResync;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

@Mod.EventBusSubscriber(modid = AbyssalAscentResync.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class EffectKeeper {
    // Wait a moment after respawn so other mods finish their own clears first.
    private static final int APPLY_DELAY_TICKS = 6; // ~0.3s

    // Snapshots captured right before a resync
    private static final Map<UUID, List<MobEffectInstance>> snapshots = new HashMap<>();
    // Countdown until we re-apply saved effects (keyed by player UUID)
    private static final Map<UUID, Integer> delay = new HashMap<>();

    private EffectKeeper() {}

    /** Capture all current active effects to restore after the respawn. */
    public static void snapshot(ServerPlayer sp) {
        List<MobEffectInstance> copy = new ArrayList<>();
        for (MobEffectInstance inst : sp.getActiveEffects()) {
            // Copy with same duration/amplifier/flags
            copy.add(new MobEffectInstance(
                    inst.getEffect(),
                    inst.getDuration(),
                    inst.getAmplifier(),
                    inst.isAmbient(),
                    inst.isVisible(),
                    inst.showIcon()
            ));
        }
        snapshots.put(sp.getUUID(), copy);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer sp)) return;
        UUID id = sp.getUUID();
        // If we had a snapshot, schedule its application after a short delay
        if (snapshots.containsKey(id)) {
            delay.put(id, APPLY_DELAY_TICKS);
        } else {
            // no snapshot => nothing to do
            delay.remove(id);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;

        // Ticking countdowns
        Iterator<Map.Entry<UUID, Integer>> it = delay.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> en = it.next();
            int left = en.getValue() - 1;
            if (left > 0) {
                en.setValue(left);
                continue;
            }
            it.remove();
            UUID id = en.getKey();

            // Try to find the player and apply
            ServerPlayer sp = null;
            for (ServerPlayer p : Objects.requireNonNull(e.getServer()).getPlayerList().getPlayers()) {
                if (p.getUUID().equals(id)) { sp = p; break; }
            }
            if (sp == null) {
                snapshots.remove(id);
                continue;
            }

            // Re-apply saved effects first
            List<MobEffectInstance> list = snapshots.remove(id);
            if (list != null) {
                for (MobEffectInstance inst : list) {
                    if (inst.getDuration() > 1) {
                        sp.addEffect(new MobEffectInstance(
                                inst.getEffect(),
                                inst.getDuration(), // we accept a small timing drift
                                inst.getAmplifier(),
                                inst.isAmbient(),
                                inst.isVisible(),
                                inst.showIcon()
                        ));
                    }
                }
            }

            // Then apply manual-only deterrents if armed
            if (Deterrents.consumePendingDebuff(id)) {
                Deterrents.applyManualDebuffs(sp);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        UUID id = e.getEntity().getUUID();
        snapshots.remove(id);
        delay.remove(id);
        // Deterrents has its own cleanup; no need to touch here.
    }
}
