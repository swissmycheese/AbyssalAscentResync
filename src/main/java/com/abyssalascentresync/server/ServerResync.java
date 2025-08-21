package com.abyssalascentresync.server;

import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Optional;

public class ServerResync {

    /** ULTRA-HARD: reflectively call PlayerList#respawn(...) (any shape), snap back to same coords, rebuild HUD. */
    public static void ultraHardResync(ServerPlayer oldSp) {
        try {
            final ServerLevel oldLevel = oldSp.serverLevel();
            final ResourceKey<net.minecraft.world.level.Level> oldDim = oldLevel.dimension();
            final double px = oldSp.getX(), py = oldSp.getY(), pz = oldSp.getZ();
            final float  yaw = oldSp.getYRot(), pit = oldSp.getXRot();

            if (oldSp.containerMenu != null) oldSp.containerMenu.setCarried(net.minecraft.world.item.ItemStack.EMPTY);
            oldSp.closeContainer();

            MinecraftServer server = oldSp.getServer();
            Object          list   = server.getPlayerList();

            ServerPlayer newSp = callAnyRespawn(list, oldSp, true);
            if (newSp == null) {
                oldSp.sendSystemMessage(Component.literal("[AAR] Ultra-hard resync failed: respawn method not found"));
                return;
            }

            ServerLevel target = server.getLevel(oldDim);
            if (target != null && newSp.serverLevel() != target) {
                newSp.teleportTo(target, px, py, pz, yaw, pit);
            } else {
                newSp.connection.teleport(px, py, pz, yaw, pit);
            }

            // Rebuild menu + HUD values
            newSp.initInventoryMenu();
            newSp.connection.send(new ClientboundSetCarriedItemPacket(newSp.getInventory().selected));
            newSp.onUpdateAbilities();
            newSp.connection.send(new ClientboundSetExperiencePacket(newSp.experienceProgress, newSp.totalExperience, newSp.experienceLevel));
            newSp.connection.send(new ClientboundSetHealthPacket(newSp.getHealth(), newSp.getFoodData().getFoodLevel(), newSp.getFoodData().getSaturationLevel()));

            newSp.sendSystemMessage(Component.literal("[AAR] Ultra-hard resync applied"));
            System.out.println("[AAR] Ultra-hard: used respawn method; player now " + newSp.getGameProfile().getName());
        } catch (Throwable t) {
            oldSp.sendSystemMessage(Component.literal("[AAR] Ultra-hard resync failed: " + t.getClass().getSimpleName()));
        }
    }

    // ---------- reflect helpers ----------

    private static ServerPlayer callAnyRespawn(Object playerList, ServerPlayer sp, boolean keepEverything) {
        Method[] methods = playerList.getClass().getMethods();
        Arrays.sort(methods, (a,b) -> {
            boolean ar = a.getName().equals("respawn");
            boolean br = b.getName().equals("respawn");
            return (ar == br) ? 0 : (ar ? -1 : 1);
        });

        for (Method m : methods) {
            if (!ServerPlayer.class.isAssignableFrom(m.getReturnType())) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 0 || !p[0].isAssignableFrom(ServerPlayer.class)) continue;

            Object[] args = buildArgsForRespawn(m, sp, keepEverything);
            if (args == null) continue;

            try {
                m.setAccessible(true);
                Object out = m.invoke(playerList, args);
                if (out instanceof ServerPlayer) return (ServerPlayer) out;
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static Object[] buildArgsForRespawn(Method m, ServerPlayer sp, boolean keepEverything) {
        Class<?>[] t = m.getParameterTypes();
        Object[] a = new Object[t.length];

        ServerLevel level = sp.serverLevel();
        var gm   = sp.gameMode.getGameModeForPlayer();
        var prev = sp.gameMode.getPreviousGameModeForPlayer() != null ? sp.gameMode.getPreviousGameModeForPlayer() : gm;
        Optional<GlobalPos> lastDeath = sp.getLastDeathLocation();
        int portalCd = sp.getPortalCooldown();

        int boolCount = 0, gtCount = 0, intCount = 0;

        for (int i = 0; i < t.length; i++) {
            Class<?> c = t[i];
            String   n = c.getName();

            if (c.isAssignableFrom(ServerPlayer.class)) a[i] = sp;
            else if (c == boolean.class) a[i] = (boolCount++ == 0) || true;
            else if (n.contains("RemovalReason") && c.isEnum()) a[i] = chooseRemovalReason(c);
            else if (c.isAssignableFrom(ServerLevel.class)) a[i] = level;
            else if (n.contains("ResourceKey")) a[i] = level.dimension();
            else if (n.contains("Holder")) a[i] = level.dimensionTypeRegistration();
            else if (c == long.class) a[i] = level.getSeed();
            else if (n.endsWith("GameType")) a[i] = (gtCount++ == 0) ? gm : prev;
            else if (n.contains("Optional")) a[i] = lastDeath;
            else if (c == int.class) a[i] = (intCount++ == 0) ? 3 : portalCd; // dataToKeep / portal cooldown
            else if (c == byte.class) a[i] = (byte)3;
            else return null; // unknown hard type → bail on this method
        }
        return a;
    }

    private static Object chooseRemovalReason(Class<?> rrEnum) {
        if (rrEnum.isEnum()) {
            Object[] vals = rrEnum.getEnumConstants();
            for (Object v : vals) if (v.toString().equalsIgnoreCase("CHANGED_DIMENSION")) return v;
            for (Object v : vals) if (v.toString().toUpperCase().contains("CHANGE")) return v;
            return vals.length > 0 ? vals[0] : null;
        }
        return null;
    }
}
