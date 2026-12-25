package io.github.ryukadev.taczspray.client;

import com.tacz.guns.api.item.IGun;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.LookOrder;
import io.github.ryukadev.taczspray.LookPicks;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.ui.ShownAs;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The finish a gun is drawn with, in {@link LookOrder}'s order: the studio's painting, the finish on the gun, the
 * holder's choice; before them, on a gun a screen shows with another ({@link #shownAs}), that one.
 *
 * <p>The world's mode is the server's ({@link ClientCatalog#mode}): in spray mode no choice is ever read. In unlock
 * mode a gun whose holder's choices are known to apply ({@link Holder#chooser}) gets what those give it, from the views
 * and table the server sent ({@link ClientUnlocks}); the holder's own client reads its own view as every other client
 * does. Client thread only: asked on another, the choices give nothing.
 *
 * <p>Working out a choice that throws turns choices off until restart (logged once): guns are then drawn as nothing
 * were chosen, a finish on a gun still shows, and nothing else is turned off with them.
 */
final class LookResolver {
    private static final LookPicks PICKS = new LookPicks();
    private static final ShownAs<ItemStack, Finish> SHOWN = new ShownAs<>();
    /** TaCZ's gun id for the id text a gun holds, as {@link FinishTables#gunId} makes it: made once, not each frame. */
    private static final Map<String, String> GUN_IDS = new HashMap<>();
    private static final int MOST_GUN_IDS = 1024;
    /**
     * The finishes read this tick, by the compound itself each is in: a gun is drawn several times a tick, and a gun
     * whose finish changes has another compound. Emptied each tick ({@link #tick}).
     */
    private static final Map<CompoundTag, Optional<Finish>> ON_GUNS = new IdentityHashMap<>();
    private static boolean broken;
    /** Where TaCZ keeps a gun's id. */
    private static final String GUN_ID = "GunId";

    private LookResolver() {
    }

    /**
     * Has this very stack taken to have another finish, or none, while a screen draws it, asks for its textures or asks
     * about them: all of them then speak of the same one. It is asked before everything else a gun may have.
     *
     * @param finish the same object each time, so that what it is drawn with is found by it; empty for the gun as it is
     */
    static <T> T shownAs(ItemStack gun, Optional<Finish> finish, Supplier<T> work) {
        return SHOWN.during(gun, finish, work);
    }

    @Nullable
    static Finish of(ItemStack gun, Holder holder) {
        Optional<Finish> shown = SHOWN.of(gun);
        if (shown != null) {
            return shown.orElse(null);
        }
        UUID chooser = holder.chooser();
        return LookOrder.resolve(ClientCatalog.mode(), () -> Studio.preview(gun), () -> onGun(gun),
                chooser != null, () -> chosen(gun, chooser));
    }

    /**
     * The finish on the gun, at the wear this server has it drawn at ({@link ClientCatalog#wear}): the one place that is
     * worked out, so that what is asked for, kept and drawn is one finish. A choice starts at its least wear already,
     * and the studio previews the wear the painter asked for. None for a finish called as this client's own are
     * ({@link LookPicks#isOwn}): no gun has one.
     */
    @Nullable
    private static Finish read(ItemStack gun) {
        Finish on = FinishTag.of(gun);
        return on == null || LookPicks.isOwn(on.id()) ? null
                : ClientCatalog.wear().drawn(on, ClientCatalog.bandsAsKept());
    }

    /** {@link #read}, once a tick: the same finish each time, so that what it is drawn with is found by it. */
    @Nullable
    private static Finish onGun(ItemStack gun) {
        CompoundTag at = FinishTag.peek(gun);
        if (at == null || !Minecraft.getInstance().isSameThread()) {
            return read(gun);
        }
        Optional<Finish> read = ON_GUNS.get(at);
        if (read == null) {
            read = Optional.ofNullable(read(gun));
            ON_GUNS.put(at, read);
        }
        return read.orElse(null);
    }

    /** A tick begins. */
    static void tick() {
        ON_GUNS.clear();
    }

    @Nullable
    private static Finish chosen(ItemStack gun, UUID chooser) {
        if (broken || !Minecraft.getInstance().isSameThread()) {
            return null;
        }
        try {
            String id = gunId(gun);
            if (id == null) {
                return null;
            }
            return PICKS.finish(ClientUnlocks.projection(), chooser, id, ClientCatalog.bandsAsKept(),
                    (g, look) -> PackGuns.id(gun, g, look));
        } catch (RuntimeException e) {
            broken = true;
            TaczSpray.LOG.error("Working out the look a player's choices give a gun failed; until restart guns are "
                    + "drawn as if nothing were chosen (a finish on a gun still shows)", e);
            return null;
        }
    }

    /** The text a TaCZ gun holds under {@code key}, as it is held; null for a stack that is no TaCZ gun or holds none. */
    @Nullable
    static String held(ItemStack gun, String key) {
        CustomData data = gun.get(DataComponents.CUSTOM_DATA);
        return data != null && IGun.getIGunOrNull(gun) != null
                && data.getUnsafe().get(key) instanceof StringTag text ? text.getAsString() : null;
    }

    /**
     * {@link FinishTables#gunId}, kept by the id text the gun holds: the same answer (TaCZ's id is made from that text
     * alone), without making a new id and text for it on every drawing.
     */
    @Nullable
    private static String gunId(ItemStack gun) {
        String held = held(gun, GUN_ID);
        if (held == null) {
            return FinishTables.gunId(gun);
        }
        String id = GUN_IDS.get(held);
        if (id == null) {
            id = FinishTables.gunId(gun);
            if (id == null) {
                return null;
            }
            if (GUN_IDS.size() >= MOST_GUN_IDS) {
                GUN_IDS.clear();
            }
            GUN_IDS.put(held, id);
        }
        return id;
    }

    /** What the server sent is gone (left, or a server in spray mode): no pick worked out from it is kept. */
    static void forget() {
        PICKS.clear();
    }
}
