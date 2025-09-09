package com.abyssalascentresync.server;

import com.abyssalascentresync.AbyssalAscentResync;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.food.FoodData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/**
 * Two-stage restore:
 * - EARLY apply (fast) so HUD updates quickly after resync
 * - FINAL apply (later) to override any late "heal to full"
 * - Each apply re-sends HUD health packet(s) so the client locks in
 */
@Mod.EventBusSubscriber(modid = AbyssalAscentResync.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class StatsKeeper {

    // Timings (20 ticks = 1s)
    private static final int EARLY_APPLY_TICKS = 30;   // 1.5s after resync
    private static final int FINAL_APPLY_TICKS = 100;  // 5.0s after resync

    // HUD reassert nudges after an apply
    private static final int REASSERT_1 = 5;           // +0.25s
    private static final int REASSERT_2 = 25;          // +1.25s

    private static final int GLOBAL_TIMEOUT_TICKS = 20 * 30; // 30s safety

    private record Snapshot(float health, float absorption, int food, float saturation, float exhaustion) {}
    private static final class Pending {
        Snapshot snap;
        int earlyCountdown  = -1;   // counts down to early apply
        int finalCountdown  = -1;   // counts down to final apply
        int reassert1 = -1;         // HUD nudge countdowns (relative to last apply)
        int reassert2 = -1;
        boolean earlyDone = false;  // has early apply happened
        long createdAt;
        Pending(Snapshot s, long now) { this.snap = s; this.createdAt = now; }
    }

    private static final Map<UUID, Pending> pendings = new HashMap<>();
    private static long serverTickCounter = 0;

    private StatsKeeper() {}

    /** Call right BEFORE triggering the ultra hard resync. */
    public static void snapshot(ServerPlayer sp) {
        FoodData f = sp.getFoodData();
        Snapshot s = new Snapshot(
                sp.getHealth(),
                sp.getAbsorptionAmount(),
                f.getFoodLevel(),
                f.getSaturationLevel(),
                f.getExhaustionLevel()
        );
        pendings.put(sp.getUUID(), new Pending(s, serverTickCounter));
    }

    /** Arm both early and final applies. Call when you trigger the resync. */
    public static void armForRestore(ServerPlayer sp) {
        pendings.compute(sp.getUUID(), (id, p) -> {
            if (p == null) p = new Pending(defaultSnap(sp), serverTickCounter);
            p.earlyCountdown = EARLY_APPLY_TICKS;
            p.finalCountdown = FINAL_APPLY_TICKS;
            p.reassert1 = -1;
            p.reassert2 = -1;
            p.earlyDone = false;
            p.createdAt = serverTickCounter;
            return p;
        });
    }

    /** Re-arm on respawn so whichever happens later wins. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        if (e.getEntity() instanceof ServerPlayer sp) {
            Pending p = pendings.get(sp.getUUID());
            if (p != null) {
                p.earlyCountdown = EARLY_APPLY_TICKS;
                p.finalCountdown = FINAL_APPLY_TICKS;
                p.earlyDone = false;
                p.reassert1 = -1;
                p.reassert2 = -1;
                p.createdAt = serverTickCounter;
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        pendings.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        serverTickCounter++;
        MinecraftServer srv = e.getServer();
        if (srv == null) return;

        Iterator<Map.Entry<UUID, Pending>> it = pendings.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Pending> en = it.next();
            UUID id = en.getKey();
            Pending p = en.getValue();

            // safety timeout
            if (serverTickCounter - p.createdAt > GLOBAL_TIMEOUT_TICKS) { it.remove(); continue; }

            ServerPlayer sp = find(srv, id);
            if (sp == null || sp.isDeadOrDying()) continue;

            // countdowns
            if (p.earlyCountdown > 0) p.earlyCountdown--;
            if (p.finalCountdown > 0) p.finalCountdown--;

            // EARLY apply
            if (p.earlyCountdown == 0 && !p.earlyDone) {
                applyAll(sp, p.snap);
                // small HUD nudge after the early apply
                p.reassert1 = REASSERT_1;
                p.reassert2 = -1; // only one nudge on early
                p.earlyDone = true;
                p.earlyCountdown = -1;
            }

            // FINAL apply
            if (p.finalCountdown == 0) {
                applyAll(sp, p.snap);
                // stronger HUD reasserts after the final apply
                p.reassert1 = REASSERT_1;
                p.reassert2 = REASSERT_2;
                p.finalCountdown = -1;
            }

            // HUD reasserts
            if (p.reassert1 > 0) {
                p.reassert1--;
            } else if (p.reassert1 == 0) {
                pushHud(sp);
                p.reassert1 = -1;
            }

            if (p.reassert2 > 0) {
                p.reassert2--;
            } else if (p.reassert2 == 0) {
                pushHud(sp);
                // fully done after final reassert
                it.remove();
            }
        }
    }

    // ----- helpers -----

    private static void applyAll(ServerPlayer sp, Snapshot snap) {
        // food first (prevents immediate natural regen from skewing)
        FoodData f = sp.getFoodData();
        f.setFoodLevel(snap.food());
        f.setSaturation(snap.saturation());
        f.setExhaustion(snap.exhaustion());

        // clamp health to current max (handles armor/effect bonus hearts)
        float target = Math.min(snap.health(), sp.getMaxHealth());
        if (target < 0.5f) target = 0.5f;

        sp.setHealth(target);
        sp.setAbsorptionAmount(Math.max(0f, snap.absorption()));

        pushHud(sp);
    }

    private static void pushHud(ServerPlayer sp) {
        FoodData f = sp.getFoodData();
        sp.connection.send(new ClientboundSetHealthPacket(sp.getHealth(), f.getFoodLevel(), f.getSaturationLevel()));
    }

    private static ServerPlayer find(MinecraftServer srv, UUID id) {
        for (ServerPlayer p : srv.getPlayerList().getPlayers())
            if (p.getUUID().equals(id)) return p;
        return null;
    }

    private static Snapshot defaultSnap(ServerPlayer sp) {
        FoodData f = sp.getFoodData();
        return new Snapshot(sp.getHealth(), sp.getAbsorptionAmount(), f.getFoodLevel(), f.getSaturationLevel(), f.getExhaustionLevel());
    }
}
