package com.abyssalascentresync.server;

import com.abyssalascentresync.AbyssalAscentResync;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = AbyssalAscentResync.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DimensionAutoResync {
    // Dim must be stable (unchanged) for this many ticks before we consider it real.
    private static final int STABLE_TICKS   = 10;   // ~0.5s
    // After we detect a real change and the world settles, wait a bit more before resync.
    private static final int SETTLE_TICKS   = 40;   // ~2.0s
    // After any resync (manual/auto), ignore auto triggers for a while to avoid loops.
    private static final long LOCK_MS       = 7000; // 7s
    // Don’t auto-resync too frequently even across legit changes.
    private static final long COOLDOWN_MS   = 6000; // 6s

    // --- State ---
    private static final Map<UUID, Integer> pending       = new HashMap<>(); // countdown to auto-resync
    private static final Map<UUID, ResourceKey<Level>> lastDim  = new HashMap<>(); // last accepted dimension
    private static final Map<UUID, ResourceKey<Level>> seenDim  = new HashMap<>(); // current observed dimension
    private static final Map<UUID, Integer> stableCount   = new HashMap<>(); // ticks current 'seenDim' has stayed the same
    private static final Map<UUID, Long>     lastAuto     = new HashMap<>(); // last auto-resync time
    private static final Map<UUID, Long>     lockUntil    = new HashMap<>(); // do nothing while now < lockUntil

    private DimensionAutoResync() {}

    // ===== Helpers for other classes =====

    /** Call before a MANUAL resync (F8) to prevent the auto watcher from retriggering. */
    public static void noteManualResync(ServerPlayer sp) {
        final UUID id = sp.getUUID();
        final long now = System.currentTimeMillis();
        lockUntil.put(id, now + LOCK_MS);
        // Stamp dimension & debounce state so we don't "discover" a fake change
        ResourceKey<Level> cur = sp.level().dimension();
        lastDim.put(id, cur);
        seenDim.put(id, cur);
        stableCount.put(id, STABLE_TICKS);
        pending.remove(id);
    }

    /** Conservative stamp of the player's current dimension. */
    public static void markCurrentDim(ServerPlayer sp) {
        final UUID id = sp.getUUID();
        ResourceKey<Level> cur = sp.level().dimension();
        lastDim.put(id, cur);
        seenDim.put(id, cur);
        stableCount.put(id, STABLE_TICKS);
    }

    // ===== Lifecycle bookkeeping =====

    @SubscribeEvent
    public static void onChangedDim(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer sp)) return;
        final UUID id = sp.getUUID();
        // Reset debounce; we'll confirm in the tick loop
        seenDim.put(id, sp.level().dimension());
        stableCount.put(id, 0);
        // Do NOT schedule here; let the debouncer/tick handle it
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp) {
            markCurrentDim(sp);
            // brief lock against mods that shuffle right as you join
            lockUntil.put(sp.getUUID(), System.currentTimeMillis() + 3000);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp) {
            // New ServerPlayer instance but same UUID; stamp & short lock
            markCurrentDim(sp);
            lockUntil.put(sp.getUUID(), System.currentTimeMillis() + 3000);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        UUID id = e.getEntity().getUUID();
        pending.remove(id);
        lastDim.remove(id);
        seenDim.remove(id);
        stableCount.remove(id);
        lastAuto.remove(id);
        lockUntil.remove(id);
    }

    // ===== Main tick watcher =====

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer sp) || sp.level().isClientSide) return;

        final UUID id = sp.getUUID();
        final long nowMs = System.currentTimeMillis();

        // While locked: keep state in sync, but never schedule.
        Long until = lockUntil.get(id);
        if (until != null && nowMs < until) {
            markCurrentDim(sp);
            pending.remove(id);
            return;
        }

        // Debounce dimension observations
        ResourceKey<Level> cur = sp.level().dimension();
        ResourceKey<Level> seen = seenDim.get(id);
        if (seen == null || seen != cur) {
            seenDim.put(id, cur);
            stableCount.put(id, 0);
        } else {
            stableCount.put(id, stableCount.getOrDefault(id, 0) + 1);
        }

        // When stable long enough and different from last accepted, schedule
        int stable = stableCount.getOrDefault(id, 0);
        ResourceKey<Level> accepted = lastDim.get(id);
        if (stable >= STABLE_TICKS && (accepted == null || accepted != cur)) {
            long last = lastAuto.getOrDefault(id, 0L);
            if (nowMs - last >= COOLDOWN_MS) {
                pending.put(id, SETTLE_TICKS);
                // Accept this as the "current" dim now so we don't re-schedule again
                lastDim.put(id, cur);
            }
        }

        // Handle any countdowns
        Integer left = pending.get(id);
        if (left == null) return;

        if (--left > 0) {
            pending.put(id, left);
            return;
        }

        // Fire auto-resync once
        pending.remove(id);
        lastAuto.put(id, nowMs);
        lockUntil.put(id, nowMs + LOCK_MS);
        markCurrentDim(sp); // stamp before
        // >>> NEW: snapshot effects for AUTO resync as well (we don't add debuffs for auto)
        EffectKeeper.snapshot(sp);
        StatsKeeper.snapshot(sp); // hp hunger saturation exhuastion and absorption restore
        StatsKeeper.armForRestore(sp);

        ServerResync.ultraHardResync(sp);
        markCurrentDim(sp); // and after
    }
}
