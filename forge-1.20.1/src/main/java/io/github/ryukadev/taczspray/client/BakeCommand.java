package io.github.ryukadev.taczspray.client;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.tacz.guns.api.TimelessAPI;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.region.RegionBake;
import io.github.ryukadev.taczspray.client.region.ResourceUnavailable;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

/**
 * {@code /taczspray regions bake [threads] [default_guns | without <namespaces>] | check [the same] | stop}, for a
 * modpack's author: works out the regions of the pack's guns into the file it ships with ({@link RegionBake}), and
 * tells whether that file still fits them. In English only, as {@code /taczspray perf} is.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class BakeCommand {
    private static final String THREADS = "threads";
    private static final String DEFAULTS = "default_guns";
    private static final String WITHOUT = "without";
    private static final String NAMESPACES = "namespaces";
    /** Between two of the namespaces. */
    private static final Pattern GAP = Pattern.compile("[\\s,]+");
    private static final String DISPLAYS = "display/guns";
    private static final String JSON = ".json";

    private BakeCommand() {
    }

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(TaczSpray.MOD_ID).then(Commands.literal("regions")
                .then(of(Commands.literal("bake"), RegionBake::bake, c -> 0)
                        .then(of(Commands.argument(THREADS, IntegerArgumentType.integer(1, RegionBake.MAX_THREADS)),
                                RegionBake::bake, c -> IntegerArgumentType.getInteger(c, THREADS))))
                .then(of(Commands.literal("check"), RegionBake::check, c -> 1))
                .then(Commands.literal("stop").executes(c -> stop()))));
    }

    /** Of every gun, of the default guns alone, or of every gun but those of some packs. */
    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T of(T at,
            BiConsumer<RegionBake, RegionBake.Request> what, ToIntFunction<CommandContext<CommandSourceStack>> threads) {
        return at.executes(c -> run(what, false, threads.applyAsInt(c), null))
                .then(Commands.literal(DEFAULTS).executes(c -> run(what, true, threads.applyAsInt(c), null)))
                .then(Commands.literal(WITHOUT).then(Commands.argument(NAMESPACES, StringArgumentType.greedyString())
                        .suggests((c, typed) -> namespaces(typed))
                        .executes(c -> run(what, false, threads.applyAsInt(c), new TreeSet<>(
                                GAP.splitAsStream(StringArgumentType.getString(c, NAMESPACES))
                                        .filter(n -> !n.isEmpty()).toList())))));
    }

    private static int run(BiConsumer<RegionBake, RegionBake.Request> what, boolean defaults, int threads,
                           @Nullable Set<String> without) {
        RegionBake baker = ClientRegions.baker();
        if (baker == null) {
            return unavailable();
        }
        if (without != null && without.isEmpty()) {
            say("without: name at least one namespace, the part of a gun's id before the colon.");
            return 0;
        }
        String wrong = without == null ? null : without.stream().filter(n -> !ResourceLocation.isValidNamespace(n)).findFirst().orElse(null);
        if (wrong != null) {
            say("\"" + wrong + "\" is no namespace: the part of a gun's id before the colon.");
            return 0;
        }
        Map<String, String> guns = new TreeMap<>();
        Set<String> bare = new TreeSet<>();
        guns(guns, bare);
        what.accept(baker, new RegionBake.Request(guns, bare, defaults, threads, without == null ? Set.of() : without));
        return 1;
    }

    /** Those of the guns there are, for the last word typed. */
    private static CompletableFuture<Suggestions> namespaces(SuggestionsBuilder typed) {
        Set<String> all = new TreeSet<>();
        TimelessAPI.getAllCommonGunIndex().forEach(e -> all.add(e.getKey().getNamespace()));
        String before = typed.getRemaining();
        int last = Math.max(before.lastIndexOf(' '), before.lastIndexOf(',')) + 1;
        return SharedSuggestionProvider.suggest(all, typed.createOffset(typed.getStart() + last));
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

    /** The world's guns: into {@code guns} each with the display file it is drawn from, those that name none apart. */
    private static void guns(Map<String, String> guns, Set<String> bare) {
        TimelessAPI.getAllCommonGunIndex().forEach(e -> {
            ResourceLocation display = e.getValue().getPojo().getDisplay();
            if (display != null) {
                guns.put(e.getKey().toString(), display.toString());
            } else {
                bare.add(e.getKey().toString());
            }
        });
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
