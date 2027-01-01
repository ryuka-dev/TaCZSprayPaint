package io.github.ryukadev.taczspray.client;

import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import io.github.ryukadev.taczspray.CustomLook;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.PackPatterns;
import io.github.ryukadev.taczspray.client.region.RegionNames;
import io.github.ryukadev.taczspray.client.region.RegionService;
import io.github.ryukadev.taczspray.region.GunSpec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * The guns the server's table has no rows for (another gun pack's, or ones TaCZ has added since) as this client draws
 * them: the one {@link GunKeyTable}, the display file each is drawn from, and what a finish on one is composed of. In
 * unlock mode only, since only its table has them; forgotten when the server is left. Render thread.
 */
public final class PackGuns {
    private static final GunKeyTable KEYS = new GunKeyTable();
    /** Where a gun holds a display of its own, if it does. */
    private static final String DISPLAY_ID = "GunDisplayId";
    /** At most this many displays named on guns are kept for each gun: a server may name any. */
    private static final int MOST_DISPLAYS = 64;
    /**
     * The display file TaCZ draws each gun from, by the gun's id and then by the display the gun holds (empty for
     * none); an empty one where there is none. As TaCZ's index has it, until it is read afresh.
     */
    private static final Map<String, Map<String, String>> DISPLAYS = new HashMap<>();

    private PackGuns() {
    }

    /** What the finish of {@code look} on this gun is called here; null when it has no display, or there are too many. */
    @Nullable
    static String id(ItemStack stack, String gun, String look) {
        String display = display(stack, gun);
        return display.isEmpty() ? null : KEYS.id(gun, display, look);
    }

    /** What a finish's name stands for, when it is one given here; null for any other. */
    @Nullable
    public static GunKeyTable.Named named(String finish) {
        return KEYS.named(finish);
    }

    /** The display file TaCZ draws a gun held so from, by its id; empty where there is none. */
    static String display(ItemStack stack, String gun) {
        String held = LookResolver.held(stack, DISPLAY_ID);
        if (held == null) {
            held = "";
        }
        Map<String, String> of = DISPLAYS.computeIfAbsent(gun, g -> new HashMap<>());
        String known = of.get(held);
        if (known == null) {
            known = read(stack, gun);
            if (of.size() >= MOST_DISPLAYS) {
                of.clear();
            }
            of.put(held, known);
        }
        return known;
    }

    /** As {@code TimelessAPI.getGunDisplay} chooses: the gun's own display where it is one, else its index's. */
    private static String read(ItemStack stack, String gun) {
        IGun tacz = IGun.getIGunOrNull(stack);
        ResourceLocation id = ResourceLocation.tryParse(gun);
        if (tacz == null || id == null) {
            return "";
        }
        ResourceLocation own = tacz.getGunDisplayId(stack);
        if (own != null && !own.equals(DefaultAssets.DEFAULT_GUN_DISPLAY_ID)) {
            GunDisplayInstance drawn = TimelessAPI.getGunDisplay(own, id).orElse(null);
            GunDisplayInstance usual = TimelessAPI.getClientGunIndex(id).map(ClientGunIndex::getDefaultDisplay)
                    .orElse(null);
            if (drawn != null && drawn != usual) {
                return own.toString();
            }
        }
        return TimelessAPI.getCommonGunIndex(id).map(i -> i.getPojo().getDisplay()).map(ResourceLocation::toString)
                .orElse("");
    }

    /** What a finish on one of these guns is composed of; null, said why, when it is none of the looks that go on them. */
    @Nullable
    static Composer.Source source(String finish, GunKeyTable.Named of, long generation, long lookGeneration,
                                  BiConsumer<String, String> report) {
        String look = of.look();
        if (CustomLook.isCustom(look)) {
            CustomLook c = ClientCatalog.custom(look);
            if (c == null) {
                report.accept(finish, "the server has not sent " + look);
                return null;
            }
            return new Composer.Source(finish, look, Composer.Kind.CUSTOM, c, generation, lookGeneration,
                    new Composer.OnPack(of.region(c.full()), null, of.seed()));
        }
        PackPatterns.Pattern pattern = PackPatterns.of(look);
        if (pattern == null) {
            report.accept(finish, look + " is not one of the patterns that go on any gun");
            return null;
        }
        return new Composer.Source(finish, look, Composer.Kind.PATTERN, null, generation, lookGeneration,
                new Composer.OnPack(of.region(pattern.full()), pattern.files(), of.seed()));
    }

    /**
     * The region a finish of a name given here paints, whether or not anything of the finish was read; null for a name
     * not given here, or when its look is not known. Asks for nothing.
     */
    @Nullable
    static String region(String finish) {
        GunKeyTable.Named of = KEYS.named(finish);
        return of == null ? null : of.region(ClientCatalog::custom);
    }

    /**
     * Whether this gun was found to take no finish at all, for its own files' sake or because the player's override
     * file says so ({@link RegionService#refused}): known once a finish that paints its shell and one that paints the
     * whole of it were to be drawn, and only for a gun of the server's table's {@code packGuns}. It is of the gun; what
     * keeps one finish off one gun is asked of that finish ({@link FinishTextures#state}). Asks for nothing.
     */
    public static boolean unsupported(ItemStack stack) {
        String gun = FinishTables.gunId(stack);
        if (gun == null || !ClientUnlocks.projection().table().packGuns().contains(gun)) {
            return false;
        }
        String display = display(stack, gun);
        return !display.isEmpty() && ClientRegions.refused(gun, display);
    }

    /** For checks: whether a finish of that cover was found not to go on this gun, for its own sake. */
    public static boolean refused(ItemStack stack, GunSpec.Cover cover) {
        String gun = FinishTables.gunId(stack);
        String display = gun == null ? "" : display(stack, gun);
        return !display.isEmpty() && ClientRegions.peek(RegionNames.other(gun, display, cover))
                instanceof RegionSource.Failed failed && failed.refused();
    }

    /**
     * For checks: what of this gun (of its far model) a finish of that cover paints; null where that is not known, or
     * none.
     */
    @Nullable
    public static SkinTexels region(ItemStack stack, GunSpec.Cover cover, boolean far) {
        String gun = FinishTables.gunId(stack);
        String display = gun == null ? "" : display(stack, gun);
        if (display.isEmpty()
                || !(ClientRegions.peek(RegionNames.other(gun, display, cover)) instanceof RegionSource.Ready ready)) {
            return null;
        }
        return far ? ready.models().lod() : ready.models().main();
    }

    /** TaCZ read its index of guns afresh: which display each is drawn from may be another. */
    static void indexReloaded() {
        DISPLAYS.clear();
    }

    /** The server was left, or is in spray mode: nothing of its guns is kept. */
    static void forget() {
        if (KEYS.size() > 0) {
            ClientRegions.forgetOthers();
        }
        KEYS.clear();
        DISPLAYS.clear();
    }
}
