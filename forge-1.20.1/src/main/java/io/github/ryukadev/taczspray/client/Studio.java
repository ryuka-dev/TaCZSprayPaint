package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.Layouts;
import io.github.ryukadev.taczspray.StudioFiles;
import io.github.ryukadev.taczspray.StudioWork;
import io.github.ryukadev.taczspray.TaczRelease;
import io.github.ryukadev.taczspray.TaczSpray;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The painting studio: a player paints a finish for a gun in a model editor and sees it on the gun as they save.
 * Client only, and it touches nothing but this computer's files, so it works in singleplayer and on any server.
 *
 * <p>The files are {@link StudioWork}'s. This class gives it the gun's model and texture from the player's own gun
 * pack, looks at the open painting twice a second from the client's own tick (no thread, no file watcher), tells the
 * player what came of it, and has every gun of that kind drawn with the painting while it is open
 * ({@link #preview}).
 *
 * <p>One painting is open at a time. Leaving the world closes it; its files stay. Client thread only.
 */
@Mod.EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class Studio {
    private static final int LOOK_EVERY_TICKS = 10;

    @Nullable
    private static StudioWork work;
    /** How worn the open painting is shown. */
    private static double wear;
    /** Whether it is shown with all the paint off that wear may take off; it is shown with no wear otherwise. */
    private static boolean peeled;
    /** The finish guns are drawn with for the open painting at that wear; made when first asked for. */
    @Nullable
    private static Finish shown;
    private static int ticks;
    /** Whether what the tiles mark on parts this mod does not know is still to be said, once the painting is drawn. */
    private static boolean looseOwed;
    /** Whether what the open painting had to say on being started or opened has been said. */
    private static boolean openingSaid = true;

    private Studio() {
    }

    /** Something the player is to be told in place of the command's result. */
    public static final class Problem extends Exception {
        private final transient Component told;

        Problem(Component told) {
            super(told.getString());
            this.told = told;
        }

        public Component told() {
            return told;
        }
    }

    private static Path studioFolder() {
        return FinishTables.folder().resolve("studio");
    }

    private static Path finishesFolder() {
        return FinishTables.folder().resolve("finishes");
    }

    /** The paintings there are, by name. */
    public static List<String> names() {
        return StudioWork.names(studioFolder());
    }

    /**
     * Starts a painting for the gun held: writes its work folder and opens it.
     *
     * @return what to tell the player
     */
    public static Component start(String name, ItemStack held) throws Problem {
        String gun = FinishTables.gunId(held);
        if (gun == null) {
            throw new Problem(Component.translatable("taczspray.studio.no_gun"));
        }
        // said before its files are looked for: a gun of another pack has finishes no more than it has these files
        Layouts layouts = layouts();
        if (layouts.of(gun) == null) {
            throw new Problem(Component.translatable("taczspray.studio.unsupported"));
        }
        ResourceManager resources = Minecraft.getInstance().getResourceManager();
        StudioWork.Model model;
        try {
            String display = text(resources, located(gun, "display/guns/", "_display.json"));
            model = model(resources, StudioFiles.display(display));
        } catch (IOException | IllegalArgumentException e) {
            TaczSpray.LOG.warn("The studio could not find the files of {}: {}", gun, e.getMessage());
            throw new Problem(Component.translatable("taczspray.studio.no_files"));
        }
        try {
            StudioWork.Model far = farOf(gun);
            // a gun laid out otherwise, near or far, is painted on its own paper
            StudioWork.Laid laid = StudioWork.checkLaidOut(layouts, gun, layouts.of(gun), model, far);
            open(StudioWork.start(studioFolder(), finishesFolder(), layouts, name, gun, model, far, laid));
        } catch (StudioWork.Refused e) {
            throw new Problem(told(e.note()));
        }
        return Component.translatable("taczspray.studio.started", name, work.model().toString())
                .append(" ").append(folderLink(work.model().getParent()));
    }

    /** Opens a painting started before, to go on with it. */
    public static Component open(String name) throws Problem {
        try {
            Layouts layouts = layouts();
            StudioWork opened = StudioWork.open(studioFolder(), finishesFolder(), layouts, name, Studio::farOf,
                    (gun, layout) -> {
                        StudioWork.Model own = modelOf(gun);
                        return own == null ? null : StudioWork.checkLaidOut(layouts, gun, layout, own, farOf(gun));
                    });
            StudioWork.Model model = modelOf(opened.gun());
            // the work folder has only the model written for the editor: which parts the gun has is asked afresh
            open(opened.modelled(model == null ? null : model.geoJson()));
        } catch (StudioWork.Refused e) {
            throw new Problem(told(e.note()));
        }
        return Component.translatable("taczspray.studio.opened", name, work.model().toString())
                .append(" ").append(folderLink(work.model().getParent()));
    }

    /**
     * What the painting just started or opened is to tell the player, which does not stop it: in yellow, under the
     * command's own answer. Said once.
     */
    static void sayOpening() {
        if (work != null && !openingSaid) {
            openingSaid = true;
            say(Minecraft.getInstance(), work.opening(), ChatFormatting.YELLOW);
        }
    }

    /** How many lines of one kind a save puts in the chat at most. */
    private static final int LINES_AT_ONCE = 5;

    private static void open(StudioWork opened) {
        close();
        work = opened.knowing(Studio::isItem).framing(FinishTextures.instance()::framesOf)
                .sizing(FinishTextures.instance()::frameSizeOf);
        looseOwed = true;
        openingSaid = false;
    }

    /** Shows the open painting as worn as this, 0 to 1, and no longer {@link #peel() peeled}. */
    public static Component wear(double to) throws Problem {
        StudioWork open = opened();
        wear = Math.max(0, Math.min(1, to));
        peeled = false;
        shown = null;
        FinishTextures.instance().forget(CustomLook.PREFIX + open.name());
        return Component.translatable("taczspray.studio.wear", String.format(Locale.ROOT, "%.2f", wear));
    }

    /**
     * Shows the open painting with all the paint off that wear may take off, as no gun ever is, for its painter to see
     * what is under it: through every save, until the wear to show it at is given again. The gun is as new otherwise,
     * so that the second layer is in the colours it is painted in.
     */
    public static Component peel() throws Problem {
        StudioWork open = opened();
        StudioWork.Peelable peelable = open.peelable();
        if (peelable == null) {
            throw new Problem(Component.translatable("taczspray.studio.bare"));
        }
        if (peelable.marked() == 0) {
            throw new Problem(Component.translatable("taczspray.studio.peel_none"));
        }
        peeled = true;
        wear = 0;
        shown = null;
        FinishTextures.instance().forget(CustomLook.PREFIX + open.name());
        return Component.translatable("taczspray.studio.peel", peelable.marked(), peelable.second());
    }

    /** Whether that finish is the open painting on its own gun, {@link #peel() peeled}. */
    static boolean peeled(String finish) {
        return peeled && look(finish) != null;
    }

    /** Closes the open painting: guns are drawn as they are again. The files stay. */
    public static Component stop() throws Problem {
        StudioWork open = opened();
        close();
        return open.hasFinish()
                ? Component.translatable("taczspray.studio.stopped", open.name(), open.finishDir().toString())
                        .append(" ").append(folderLink(open.finishDir()))
                : Component.translatable("taczspray.studio.stopped_bare", open.name());
    }

    private static StudioWork opened() throws Problem {
        if (work == null) {
            throw new Problem(Component.translatable("taczspray.studio.none"));
        }
        return work;
    }

    private static void close() {
        if (work != null) {
            FinishTextures.instance().forget(CustomLook.PREFIX + work.name());
        }
        work = null;
        shown = null;
        wear = 0;
        peeled = false;
    }

    private static Layouts layouts() throws Problem {
        try {
            return Layouts.load(TaczRelease.version());
        } catch (IOException e) {
            throw new Problem(Component.translatable("taczspray.studio.failed", String.valueOf(e.getMessage())));
        }
    }

    /**
     * A model and its texture among the game's resources, as a gun's display in TaCZ's own gun pack names them
     * ({@code <gun>_display}), which is what this mod's layout of the gun's texture was made from.
     *
     * @param named {model, texture}, like {@code tacz:gun/ak47_geo} and {@code tacz:gun/uv/ak47}
     */
    private static StudioWork.Model model(ResourceManager resources, String[] named) throws IOException {
        ResourceLocation texture = located(named[1], "textures/", ".png");
        int[][] image = Composer.readImage(resources, texture).orElseThrow(() -> new IOException("no " + texture));
        return new StudioWork.Model(text(resources, located(named[0], "geo_models/", ".json")), image[0],
                image[1][0], image[1][1]);
    }

    /**
     * The model a gun is drawn by at a distance and its texture; null when the gun has none, or its files are not to
     * be found: the painting then goes without, and is carried over to that model as it is painted on the gun.
     */
    @Nullable
    private static StudioWork.Model farOf(String gun) {
        ResourceManager resources = Minecraft.getInstance().getResourceManager();
        try {
            String[] named = StudioFiles.displayFar(text(resources, located(gun, "display/guns/", "_display.json")));
            return named == null ? null : model(resources, named);
        } catch (IOException | IllegalArgumentException e) {
            TaczSpray.LOG.warn("The studio could not find the far model of {}: {}", gun, e.getMessage());
            return null;
        }
    }

    /** A gun's own model and texture as its gun pack has them; null when they are not to be found. */
    @Nullable
    private static StudioWork.Model modelOf(String gun) {
        ResourceManager resources = Minecraft.getInstance().getResourceManager();
        try {
            return model(resources, StudioFiles.display(text(resources, located(gun, "display/guns/", "_display.json"))));
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    /** Whether an id names an item of this game: asked for the item a finish puts inside a gun. */
    private static boolean isItem(String id) {
        ResourceLocation name = ResourceLocation.tryParse(id);
        return name != null && ForgeRegistries.ITEMS.containsKey(name) && ForgeRegistries.ITEMS.getValue(name) != Items.AIR;
    }

    /** {@code tacz:gun/uv/ak47} to {@code tacz:textures/gun/uv/ak47.png}, as TaCZ's own loader does. */
    private static ResourceLocation located(String named, String folder, String extension) throws IOException {
        ResourceLocation id = ResourceLocation.tryParse(named);
        ResourceLocation at = id == null ? null
                : ResourceLocation.tryBuild(id.getNamespace(), folder + id.getPath() + extension);
        if (at == null) {
            throw new IOException("bad resource name " + named);
        }
        return at;
    }

    private static String text(ResourceManager resources, ResourceLocation at) throws IOException {
        Optional<Resource> r = resources.getResource(at);
        if (r.isEmpty()) {
            throw new IOException("no " + at + " among the resources");
        }
        try (InputStream in = r.get().open()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Component told(StudioWork.Note note) {
        // what a note says may be another note
        return Component.translatable(note.key(), note.args().stream()
                .map(arg -> arg instanceof StudioWork.Note inner ? told(inner) : arg).toArray());
    }

    private static MutableComponent folderLink(Path folder) {
        return Component.translatable("taczspray.studio.folder").withStyle(style -> style
                .withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, folder.toString())));
    }

    /**
     * The finish a gun is drawn with while a painting for its kind is open and has paint on it, at the wear being
     * looked at; null otherwise, and the gun is drawn by its own finish.
     */
    @Nullable
    public static Finish preview(ItemStack gun) {
        StudioWork open = work;
        CustomLook look = open == null ? null : open.look();
        if (look == null || !open.gun().equals(FinishTables.gunId(gun))) {
            return null;
        }
        if (shown == null) {
            double[] bands = ClientCatalog.bands();
            int band = 1;
            while (band < bands.length && wear >= bands[band - 1]) {
                band++;
            }
            shown = new Finish(finishId(open, look), look.look(), Finish.GRADES, band, wear, 0, 1);
        }
        return shown;
    }

    /** The open painting on its gun, as a finish is named: {@code ak47_custom_<name>}. */
    private static String finishId(StudioWork open, CustomLook look) {
        return open.gun().substring(open.gun().indexOf(':') + 1) + "_" + look.look();
    }

    /**
     * The open painting's finish when {@code finish} is it on its own gun: there it stands in for one of that name
     * the server may have sent. On any other gun the server's finish of that name is the server's.
     */
    @Nullable
    public static CustomLook look(String finish) {
        StudioWork open = work;
        CustomLook painted = open == null ? null : open.look();
        return painted != null && finishId(open, painted).equals(finish) ? painted : null;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || work == null || ++ticks % LOOK_EVERY_TICKS != 0) {
            return;
        }
        StudioWork.Seen seen = work.poll();
        Minecraft mc = Minecraft.getInstance();
        if (seen != null) {
            if (seen.changed()) {
                shown = null;
                FinishTextures.instance().forget(CustomLook.PREFIX + work.name());
                looseOwed = true;
            }
            if (seen.status() != null) {
                MutableComponent status = told(seen.status()).copy();
                mc.gui.setOverlayMessage(peeled ? status.append(Component.translatable("taczspray.studio.peeled"))
                        : status, false);
            }
            say(mc, seen.problems(), ChatFormatting.RED);
            say(mc, seen.remarks(), ChatFormatting.YELLOW);
            say(mc, seen.told(), ChatFormatting.GRAY);
        }
        // known only once a gun has been drawn with the painting since it changed
        CustomLook look = work.look();
        if (looseOwed && look != null && look.tilings().isEmpty()) {
            looseOwed = false;
        } else if (looseOwed && look != null) {
            int[] loose = FinishTextures.instance().looseTiles(finishId(work, look));
            if (loose != null) {
                looseOwed = false;
                say(mc, StudioWork.looseNotes(look, loose), ChatFormatting.YELLOW);
            }
        }
    }

    /**
     * Puts notes in the chat, each on a line of its own; past {@link #LINES_AT_ONCE} the rest come up once those
     * before them are put right.
     */
    private static void say(Minecraft mc, List<StudioWork.Note> notes, ChatFormatting colour) {
        for (int i = 0; i < Math.min(notes.size(), LINES_AT_ONCE); i++) {
            mc.gui.getChat().addMessage(told(notes.get(i)).copy().withStyle(colour));
        }
    }

    /** Left the server (or the world): the painting is closed; its files stay for {@code /taczpaint open}. */
    @SubscribeEvent
    public static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        close();
    }
}
