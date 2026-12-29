package io.github.ryukadev.taczspray.client;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.Icon;
import io.github.ryukadev.taczspray.LookInbox;
import io.github.ryukadev.taczspray.Paintings;
import io.github.ryukadev.taczspray.Series;
import io.github.ryukadev.taczspray.ShippedPaintings;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.WearDisplay;
import io.github.ryukadev.taczspray.client.ui.ScreenCounts;
import io.github.ryukadev.taczspray.net.CatalogMessage;
import io.github.ryukadev.taczspray.net.CustomLookMessage;
import io.github.ryukadev.taczspray.net.PicturePartMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What the server told this client: its series' names, and the server owner's own finishes (how each looks, and its
 * pattern as a texture for the reveal). Replaced by every {@link CatalogMessage} and the finishes that follow it; empty
 * until the first. Client thread only for the finishes (they make textures).
 *
 * <p>A finish painted by hand arrives in several messages; it is kept aside until its picture is whole and reads as
 * the size the server said, and only then is it one of the finishes. What of all this is taken and what refused is
 * {@link LookInbox}'s to say.
 */
@EventBusSubscriber(modid = TaczSpray.MOD_ID, value = Dist.CLIENT)
public final class ClientCatalog {
    private static volatile Map<String, Map<String, String>> series = Map.of();
    private static final LookInbox inbox = new LookInbox();
    private static volatile double[] bands = Finish.defaultBandUppers();
    /** Whether the server has sent its catalog: until then the mode here is a guess. */
    private static volatile boolean known;
    private static volatile Mode mode = Mode.SPRAY;
    private static volatile WearDisplay wear = WearDisplay.SHOWN;
    private static final Map<String, CustomLook> custom = new HashMap<>();
    private static final Map<String, ResourceLocation> patterns = new HashMap<>();
    /** The swatches of the mod's own painted finishes, made when first shown; they outlast a server. */
    private static final Map<String, ResourceLocation> shipped = new HashMap<>();
    /** The frames of the icons of the owner's finishes, as textures. */
    private static final Map<String, ResourceLocation[]> icons = new HashMap<>();
    /** Those of the mod's own painted finishes, made when first shown; they outlast a server. */
    private static final Map<String, ResourceLocation[]> shippedIcons = new HashMap<>();
    /** Those of them that were asked for an icon and have none. */
    private static final Set<String> without = new HashSet<>();
    private static final AtomicBoolean READ_AHEAD = new AtomicBoolean();

    private ClientCatalog() {
    }

    public static void accept(CatalogMessage message) {
        known = true;
        series = message.series();
        bands = message.bands();
        mode = message.mode();
        wear = message.wear();
        if (mode == Mode.SPRAY) {
            ClientUnlocks.sprayMode();
        } else {
            ScreensAhead.begin();
        }
        // a server in spray mode has no rules of unlock mode, whatever it sent
        ClientUnlocks.catalog(message.table(), mode == Mode.UNLOCK ? message.rules() : new byte[0]);
        inbox.list(message.custom());
        // one still listed stays as it was until the server sends it again
        List.copyOf(custom.keySet()).stream().filter(look -> !inbox.lists(look)).forEach(ClientCatalog::drop);
    }

    /** A finish the server no longer has, or sent in a way that was refused: it is not shown as it was. */
    private static void drop(String look) {
        ResourceLocation pattern = patterns.remove(look);
        if (pattern != null) {
            Minecraft.getInstance().getTextureManager().release(pattern);
        }
        release(icons.remove(look));
        if (custom.remove(look) != null) {
            FinishTextures.instance().forget(look);
        }
    }

    /**
     * One of the owner's finishes, as the server sent it: a pattern is taken as it is, a painted one waits for its
     * picture. One the last catalog did not list is ignored.
     */
    public static void accept(CustomLookMessage message) {
        String look = message.look().look();
        try {
            CustomLook whole = inbox.look(message.look(), message.head(), message.far());
            // finishes of the list before that have to make room for what the server sends now
            inbox.outdated().forEach(ClientCatalog::drop);
            if (whole != null) {
                take(whole);
            }
        } catch (IllegalArgumentException e) {
            TaczSpray.LOG.warn("Custom finish {} from the server is ignored: {}", look, e.getMessage());
            drop(look);
        }
    }

    /** The next part of a painted finish's picture; with the last, the finish is whole and taken in. */
    public static void accept(PicturePartMessage message) {
        try {
            CustomLook whole = inbox.part(message.look(), message.index(), message.part());
            if (whole != null) {
                take(whole);
            }
        } catch (IllegalArgumentException e) {
            TaczSpray.LOG.warn("The picture of custom finish {} did not arrive whole; ignored: {}", message.look(),
                    e.getMessage());
            drop(message.look());
        }
    }

    private static void take(CustomLook look) {
        if (look.sameAs(custom.get(look.look()))) {
            // sent again after a reload and not changed: guns painted with it go on showing it
            return;
        }
        custom.put(look.look(), look);
        patterns.put(look.look(), swatch(TaczSpray.id("custom_pattern/" + look.look()), look));
        // the icon it had may have had more frames than the one it has now
        release(icons.remove(look.look()));
        if (look.icon() != null) {
            icons.put(look.look(), frames("custom_icon/" + look.look(), look.icon()));
        }
        // only what is drawn with this finish is drawn again: the others arrive over many frames
        FinishTextures.instance().forget(look.look());
    }

    /** A look's pattern (a painted one's swatch) as a texture of that name. */
    private static ResourceLocation swatch(ResourceLocation id, CustomLook look) {
        NativeImage image = new NativeImage(look.size(), look.size(), false);
        for (int y = 0; y < look.size(); y++) {
            for (int x = 0; x < look.size(); x++) {
                int c = look.at(x, y);
                // NativeImage keeps ABGR
                image.setPixelRGBA(x, y, 0xFF000000 | ((c & 0xFF) << 16) | (c & 0xFF00) | ((c >> 16) & 0xFF));
            }
        }
        // registering again under the same name closes the texture before it
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
        return id;
    }

    /** An icon's frames as textures, named {@code name/0} and on. */
    private static ResourceLocation[] frames(String name, Icon icon) {
        ResourceLocation[] ids = new ResourceLocation[icon.frames().size()];
        for (int i = 0; i < ids.length; i++) {
            int[] argb = icon.frames().get(i);
            NativeImage image = new NativeImage(icon.size(), icon.size(), false);
            for (int at = 0; at < argb.length; at++) {
                int c = argb[at];
                // NativeImage keeps ABGR
                image.setPixelRGBA(at % icon.size(), at / icon.size(),
                        (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >> 16) & 0xFF));
            }
            ids[i] = TaczSpray.id(name + "/" + i);
            Minecraft.getInstance().getTextureManager().register(ids[i], new DynamicTexture(image));
        }
        return ids;
    }

    private static void release(@Nullable ResourceLocation[] textures) {
        if (textures != null) {
            for (ResourceLocation id : textures) {
                Minecraft.getInstance().getTextureManager().release(id);
            }
        }
    }

    /**
     * In a world: the mod's own painted finishes are read, once a game, on a thread of their own that ends with it, so
     * that the first gun painted with one does not wait for its folder of pictures. One asked for meanwhile is read as
     * it is anyway.
     */
    @SubscribeEvent
    public static void loggedIn(ClientPlayerNetworkEvent.LoggingIn event) {
        if (READ_AHEAD.compareAndSet(false, true)) {
            Thread t = new Thread(() -> {
                ShippedPaintings all = Paintings.shipped();
                all.entries().forEach(e -> all.content(e.look()));
            }, "taczspray-paintings");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        }
    }

    /** Left the server (or the world): nothing it sent is kept for the next one. */
    @SubscribeEvent
    public static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        forget();
    }

    /** Before anything the server sends: behind a proxy, this may be another server than the last, never left. */
    @SubscribeEvent
    public static void loggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        forget();
    }

    private static void forget() {
        known = false;
        series = Map.of();
        inbox.clear();
        bands = Finish.defaultBandUppers();
        mode = Mode.SPRAY;
        wear = WearDisplay.SHOWN;
        custom.clear();
        patterns.values().forEach(id -> Minecraft.getInstance().getTextureManager().release(id));
        patterns.clear();
        icons.values().forEach(ClientCatalog::release);
        icons.clear();
        FinishTextures.instance().forgetSoon();
    }

    /** Whether the server has said what it has and which mode it is in. */
    public static boolean known() {
        return known;
    }

    /** The mode of the world the player is in (spray when the server has not said: {@link #known}). */
    public static Mode mode() {
        return mode;
    }

    /** Whether this server shows wear, and what guns are drawn at when it does not. */
    public static WearDisplay wear() {
        return wear;
    }

    /** Where each wear band ends on this server, factory new first. */
    public static double[] bands() {
        return bands.clone();
    }

    /** The same, not copied, for a hot path that only reads it (it is replaced, never changed). */
    static double[] bandsAsKept() {
        return bands;
    }

    /** The series' name in the game's language. */
    public static String seriesName(String id) {
        return Series.name(series.getOrDefault(id, Map.of()), language(), id);
    }

    /** A pattern's name: ours by the game's translation, the owner's as the server sent it. */
    public static Component lookName(String look) {
        if (!CustomLook.isCustom(look)) {
            return Component.translatable("taczspray.pattern." + look);
        }
        CustomLook c = custom.get(look);
        return Component.literal(c != null ? c.name(language()) : look);
    }

    /** The owner's finish, or null when it is ours or the server did not send it. */
    @Nullable
    public static CustomLook custom(String look) {
        return custom.get(look);
    }

    /** The pattern of a finish as one texture, for the reveal's cells. */
    public static ResourceLocation pattern(String finish, String look) {
        if (CustomLook.isCustom(look)) {
            ResourceLocation id = patterns.get(look);
            return id != null ? id : MissingTextureAtlasSprite.getLocation();
        }
        if (Paintings.shipped().has(look)) {
            // one of the mod's own painted finishes: a swatch of the painting, as a server owner's has
            return shipped.computeIfAbsent(look, l -> Paintings.shipped().content(l)
                    .map(c -> swatch(TaczSpray.id("painted_pattern/" + l), c))
                    .orElse(MissingTextureAtlasSprite.getLocation()));
        }
        return TaczSpray.id("finishes/" + finish + "/pattern.png");
    }

    /**
     * What stands for a finish where finishes are drawn from: the icon its author gave it, the gun itself for one
     * painted by hand without an icon, its pattern for any other.
     */
    public static Preview preview(String finish, String look) {
        if (Paintings.shipped().has(look)) {
            Icon icon = Paintings.shipped().icon(look).orElse(null);
            // shown by its icon, no more of it is read: its swatch takes the whole folder, longer than a frame has
            return icon != null ? new Preview(icon, shippedIcons.computeIfAbsent(look, l -> frames("painted_icon/" + l,
                    icon)), MissingTextureAtlasSprite.getLocation(), false)
                    : new Preview(null, null, pattern(finish, look), true);
        }
        CustomLook known = CustomLook.isCustom(look) ? custom.get(look) : null;
        ResourceLocation pattern = pattern(finish, look);
        if (known == null) {
            return new Preview(null, null, pattern, false);
        }
        Icon icon = known.icon();
        ResourceLocation[] frames = icon == null ? null : icons.get(look);
        if (frames != null) {
            return new Preview(icon, frames, pattern, false);
        }
        return new Preview(null, null, pattern, known.picture() != null);
    }

    /**
     * {@link #preview} of one of the mod's own painted finishes, for a screen that shows many: its textures are made
     * within what a frame may make ({@link ScreenCounts#take}), and its folder is never read here. Null until it can be
     * shown.
     */
    @Nullable
    static Preview painted(String look) {
        if (!shippedIcons.containsKey(look) && !shipped.containsKey(look)) {
            ShippedPaintings all = Paintings.shipped();
            if (without.contains(look) && !all.read(look) || !ScreenCounts.take()) {
                return null;
            }
            if (!without.contains(look) && all.icon(look).isEmpty()) {
                without.add(look);
                return null;
            }
        }
        return preview("", look);
    }

    static String language() {
        return Minecraft.getInstance().getLanguageManager().getSelected();
    }
}
