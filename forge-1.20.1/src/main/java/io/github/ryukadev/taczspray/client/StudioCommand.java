package io.github.ryukadev.taczspray.client;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * {@code /taczpaint}, the painting studio's command. It runs on the client (it only touches this computer's files),
 * so it is there on any server and needs no permission:
 * <ul>
 * <li>{@code new <name>}: starts a painting for the gun held, in either hand</li>
 * <li>{@code open <name>}: goes on with one started before</li>
 * <li>{@code wear <0 to 1>}: shows the open painting that worn</li>
 * <li>{@code peel}: shows it with all the paint off that wear may take off, until {@code wear} is used again</li>
 * <li>{@code stop}: closes it</li>
 * </ul>
 * See {@link Studio}.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class StudioCommand {
    private StudioCommand() {
    }

    private interface Action {
        Component run() throws Studio.Problem;
    }

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("taczpaint")
                .then(Commands.literal("new").then(Commands.argument("name", StringArgumentType.word())
                        .executes(c -> run(() -> Studio.start(StringArgumentType.getString(c, "name"), heldGun())))))
                .then(Commands.literal("open").then(Commands.argument("name", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Studio.names(), b))
                        .executes(c -> run(() -> Studio.open(StringArgumentType.getString(c, "name"))))))
                .then(Commands.literal("wear").then(Commands.argument("wear", DoubleArgumentType.doubleArg(0, 1))
                        .executes(c -> run(() -> Studio.wear(DoubleArgumentType.getDouble(c, "wear"))))))
                .then(Commands.literal("peel").executes(c -> run(Studio::peel)))
                .then(Commands.literal("stop").executes(c -> run(Studio::stop))));
    }

    /** The gun in the main hand, else the one in the other; empty when neither holds one. */
    private static ItemStack heldGun() {
        Player player = Minecraft.getInstance().player;
        if (player == null) {
            return ItemStack.EMPTY;
        }
        return FinishTables.gunId(player.getMainHandItem()) != null ? player.getMainHandItem() : player.getOffhandItem();
    }

    private static int run(Action action) {
        Minecraft mc = Minecraft.getInstance();
        try {
            mc.gui.getChat().addMessage(action.run());
            Studio.sayOpening();
            return 1;
        } catch (Studio.Problem e) {
            mc.gui.getChat().addMessage(e.told().copy().withStyle(ChatFormatting.RED));
            return 0;
        }
    }
}
