package io.github.ryukadev.taczspray.client;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.tacz.guns.api.TimelessAPI;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockFacts;
import io.github.ryukadev.taczspray.client.region.RegionBake;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * {@code /taczspray regions bake [threads] [default_guns] | check | stop}, for a modpack's author: works out the
 * regions of the pack's guns into the file it ships with ({@link RegionBake}), and tells whether that file still fits
 * them. In English only, as {@code /taczspray perf} is.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class BakeCommand {
    private static final String THREADS = "threads";
    private static final String DEFAULTS = "default_guns";
    private static final String DISPLAYS = "display/guns";
    private static final String JSON = ".json";

    private BakeCommand() {
    }

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(TaczSpray.MOD_ID).then(Commands.literal("regions")
                .then(bake(Commands.literal("bake"), false)
                        .then(bake(Commands.literal(DEFAULTS), true))
                        .then(Commands.argument(THREADS, IntegerArgumentType.integer(1, RegionBake.MAX_THREADS))
                                .executes(c -> bake(c, false, true))
                                .then(Commands.literal(DEFAULTS).executes(c -> bake(c, true, true)))))
                .then(Commands.literal("check").executes(c -> check()))
                .then(Commands.literal("stop").executes(c -> stop()))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> bake(LiteralArgumentBuilder<CommandSourceStack> at,
                                                                   boolean defaults) {
        return at.executes(c -> bake(c, defaults, false));
    }

    private static int bake(CommandContext<CommandSourceStack> c, boolean defaults, boolean threads) {
        RegionBake baker = ClientRegions.baker();
        if (baker == null) {
            return unavailable();
        }
        baker.bake(new RegionBake.Request(guns(), defaults, threads ? IntegerArgumentType.getInteger(c, THREADS) : 0));
        return 1;
    }

    private static int check() {
        RegionBake baker = ClientRegions.baker();
        if (baker == null) {
            return unavailable();
        }
        baker.check(new RegionBake.Request(guns(), false, 1));
        return 1;
    }

    private static int stop() {
        RegionBake baker = ClientRegions.baker();
        if (baker == null) {
            return unavailable();
        }
        baker.stop();
        return 1;
    }

    private static int unavailable() {
        say("No regions are worked out in this game; the log says why.");
        return 0;
    }

    /** The world's guns the mod has no rules for, each with the display file it is drawn from. */
    private static Map<String, String> guns() {
        Map<String, String> out = new TreeMap<>();
        TimelessAPI.getAllCommonGunIndex().forEach(e -> {
            ResourceLocation display = e.getValue().getPojo().getDisplay();
            String gun = e.getKey().toString();
            if (display != null && !UnlockFacts.known(gun)) {
                out.put(gun, display.toString());
            }
        });
        return out;
    }

    /** A line for the author, from any thread: in the chat while there is one, and in the log. */
    static void say(String line) {
        TaczSpray.LOG.info("[regions] {}", line);
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.gui.getChat().addMessage(Component.literal(line)));
    }

    /** The game's resources, as a bake asks after them on its own threads. */
    static final class Resources implements RegionBake.Resources {
        @Override
        public Collection<String> displays() {
            try {
                return Minecraft.getInstance().getResourceManager()
                        .listResources(DISPLAYS, at -> at.getPath().endsWith(JSON)).keySet().stream()
                        .map(at -> at.getNamespace() + ":" + at.getPath().substring(DISPLAYS.length() + 1,
                                at.getPath().length() - JSON.length())).toList();
            } catch (RuntimeException e) {
                throw new ResourceUnavailable(DISPLAYS, e);
            }
        }

        @Override
        public List<String> packs(String file) {
            ResourceLocation at = ResourceLocation.tryParse(file);
            try {
                return at == null ? List.of() : Minecraft.getInstance().getResourceManager().getResourceStack(at).stream()
                        .map(Resource::sourcePackId).toList();
            } catch (RuntimeException e) {
                throw new ResourceUnavailable(file, e);
            }
        }
    }
}
