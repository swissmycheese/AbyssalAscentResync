package com.abyssalascentresync.server;

import com.abyssalascentresync.AbyssalAscentResync;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = AbyssalAscentResync.MODID)
public final class ServerCommands {
    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent e) {
        e.getDispatcher().register(
                Commands.literal("aarultrahardresync")
                        .requires(src -> src.hasPermission(0))
                        .executes(ctx -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();

                            // Must be grounded
                            if (!sp.onGround()) {
                                sp.sendSystemMessage(Component.literal("[AAR] Player must be grounded to force a resync."));
                                return 0;
                            }

                            // Manual cooldown + arm debuffs (if on cooldown, this returns false and informs player)
                            if (!Deterrents.checkAndArmManual(sp)) {
                                return 0;
                            }

                            // Tell the auto-watcher we are doing this intentionally so it doesn’t loop
                            DimensionAutoResync.noteManualResync(sp);

                            // >>> NEW: snapshot current effects so we can restore them after respawn
                            EffectKeeper.snapshot(sp);

                            StatsKeeper.snapshot(sp);//hp hunger absorption saturation and exhaustion restore
                            StatsKeeper.armForRestore(sp);

                            // Perform the ultra-hard resync (will show “Joining world…” once)
                            ServerResync.ultraHardResync(sp);

                            // Stamp again just in case
                            DimensionAutoResync.markCurrentDim(sp);
                            return 1;
                        })
        );
    }

    private ServerCommands() {}
}
