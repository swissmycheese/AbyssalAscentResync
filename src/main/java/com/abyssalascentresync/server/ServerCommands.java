package com.abyssalascentresync.server;

import com.abyssalascentresync.AbyssalAscentResync;
import net.minecraft.commands.Commands;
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
                        .requires(src -> src.hasPermission(0)) // everyone
                        .executes(ctx -> {
                            ServerPlayer sp = ctx.getSource().getPlayerOrException();
                            ServerResync.ultraHardResync(sp);
                            return 1;
                        })
        );
    }
    private ServerCommands() {}
}
