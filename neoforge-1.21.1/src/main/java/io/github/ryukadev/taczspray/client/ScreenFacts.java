package io.github.ryukadev.taczspray.client;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.GunTabType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.NewGuns;
import io.github.ryukadev.taczspray.RulesWire;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.UnlockOutcome;
import io.github.ryukadev.taczspray.UnlockProjection;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.UnlockWire;
import io.github.ryukadev.taczspray.Wallet;
import io.github.ryukadev.taczspray.client.ui.Chosen;
import io.github.ryukadev.taczspray.client.ui.Facts;
import io.github.ryukadev.taczspray.client.ui.Host;
import io.github.ryukadev.taczspray.client.ui.Rules;
import io.github.ryukadev.taczspray.client.ui.Words;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The game as the screens of unlock mode are worked out from it, and what they ask of the server: one for all of them,
 * so that they are of one mind. Game thread.
 *
 * <p>The screens compare what the server sent by its being the same object, so nothing here copies any of it.
 */
final class ScreenFacts implements Host {
    private static final ScreenFacts HOST = new ScreenFacts();
    /** TaCZ's types of guns, in the order its own table lists them. */
    private static final List<String> TYPES = Arrays.stream(GunTabType.values())
            .map(t -> t.name().toLowerCase(Locale.ROOT)).toList();
    private static final Words WORDS = new GameWords();
    /** What a series' pool is called, before the series' own name. */
    private static final String SERIES = "series.";
    private static final ResourceLocation ENGLISH = ResourceLocation.fromNamespaceAndPath("tacz", "lang/en_us.json");
    /** A player who is not there: nothing is chosen for them. */
    private static final UUID NOBODY = new UUID(0, 0);

    /** {@link #english()}; null until it is needed. */
    @Nullable
    private static Map<String, String> english;
    /** How often the resources or the gun packs were read, or the font changed. */
    private static int reads;
    private static boolean unicode;
    private static long index;
    /** The last gun made to be shown, and its id. */
    private static ItemStack crafted = ItemStack.EMPTY;
    @Nullable
    private static String craftedOf;
    /** Whether cans can be made here: told once a server's recipes, not each tick, since that is all of them. */
    private static boolean craft;
    @Nullable
    private RulesWire.Rules sent;
    @Nullable
    private Rules rules;

    private ScreenFacts() {
    }

    static ScreenFacts host() {
        return HOST;
    }

    /** The resources were read anew: names, the font and pictures may be others. */
    static void reloaded() {
        reads++;
        english = null;
        Swatches.forget();
        Silhouettes.forget();
    }

    /** The server sent its recipes. */
    static void recipes() {
        craft = CanRecipes.craftable();
    }

    @Override
    public Facts facts() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        UnlockProjection projection = ClientUnlocks.projection();
        UnlockProjection.View own = ClientUnlocks.own();
        RulesWire.Rules now = ClientUnlocks.rules();
        if (now != sent) {
            sent = now;
            rules = now == null ? null : new Rules(now.rules(), now.pools());
        }
        if (mc.options.forceUnicodeFont().get() != unicode) {
            unicode = !unicode;
            reads++;
        }
        if (ClientRegions.index() != index) {
            index = ClientRegions.index();
            reads++;
            craftedOf = null;
            Silhouettes.forget();
        }
        Map<String, ItemStack> guns = player == null ? Map.of() : guns(player);
        Map<String, String> painted = new LinkedHashMap<>();
        guns.forEach((id, stack) -> {
            Finish on = FinishTag.peek(stack) == null ? null : FinishText.shownOn(stack);
            if (on != null) {
                painted.put(id, on.look());
            }
        });
        return new Facts(mc.getLanguageManager().getSelected(), reads,
                mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(),
                player == null ? NOBODY : player.getUUID(), own,
                own == null ? UnlockWire.Config.NONE : ClientUnlocks.wishes().over(own.config()), projection.mine(),
                projection.table(), rules, WORDS, TYPES, player == null ? List.of() : carried(player),
                player == null ? null : LookResolver.gunId(player.getMainHandItem()), painted,
                mc.hasSingleplayerServer() && !mc.getSingleplayerServer().isPublished(), craft);
    }

    // --- the guns the player has with them

    /** Of each gun the one in hand, else the first as they lie: the one a page shows, and whose paint it speaks of. */
    private static Map<String, ItemStack> guns(LocalPlayer player) {
        Map<String, ItemStack> out = new LinkedHashMap<>();
        add(out, player.getMainHandItem());
        Inventory all = player.getInventory();
        for (int i = 0; i < all.getContainerSize(); i++) {
            add(out, all.getItem(i));
        }
        return out;
    }

    private static void add(Map<String, ItemStack> to, ItemStack stack) {
        String id = stack.isEmpty() ? null : LookResolver.gunId(stack);
        if (id != null) {
            to.putIfAbsent(id, stack);
        }
    }

    private static List<String> carried(LocalPlayer player) {
        Map<String, ItemStack> out = new LinkedHashMap<>();
        Inventory all = player.getInventory();
        for (int i = 0; i < all.getContainerSize(); i++) {
            add(out, all.getItem(i));
        }
        return new ArrayList<>(out.keySet());
    }

    /** The player's own gun of that kind, the very stack; empty when they carry none. */
    static ItemStack carriedGun(String gun) {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? ItemStack.EMPTY : guns(player).getOrDefault(gun, ItemStack.EMPTY);
    }

    /**
     * A gun of that kind to show: the player's own, the very stack, or a new one when they carry none; empty for a
     * kind this game has not. Not to be changed.
     */
    static ItemStack gun(String gun) {
        ItemStack own = carriedGun(gun);
        ResourceLocation id = own.isEmpty() ? ResourceLocation.tryParse(gun) : null;
        if (id == null) {
            return own;
        }
        if (!gun.equals(craftedOf)) {
            craftedOf = gun;
            crafted = TimelessAPI.getCommonGunIndex(id).map(index -> {
                // loaded: a finish may have an item in place of a cartridge
                GunItemBuilder builder = NewGuns.start(id).setAmmoCount(index.getGunData().getAmmoAmount())
                        .setAmmoInBarrel(true);
                // TaCZ makes the attachments' items from the registries
                ClientLevel level = Minecraft.getInstance().level;
                ItemStack built = level == null ? builder.build() : builder.build(level.registryAccess());
                return built.isEmpty() && level != null ? builder.forceBuild(level.registryAccess()) : built;
            }).orElse(ItemStack.EMPTY);
        }
        return crafted;
    }

    // --- what is asked of the server

    @Override
    public boolean asking() {
        return ClientUnlocks.asking().waiting() != null;
    }

    @Override
    public boolean slow() {
        return ClientUnlocks.slow();
    }

    @Override
    public void choose(UnlockWire.Layer layer, @Nullable String key, @Nullable Chosen choice) {
        ClientUnlocks.wishes().choose(layer, key, choice == null ? null : choice.choice());
    }

    @Override
    public void favorite(String look, boolean on) {
        ClientUnlocks.wishes().favorite(look, on);
    }

    @Override
    public void reroll() {
        ClientUnlocks.wishes().reroll();
    }

    @Override
    public void draw(String pool, boolean ten, long seen) {
        ClientUnlocks.spend(n -> new UnlockWire.Draw(n, ten, pool, seen));
    }

    @Override
    public void exchangePattern(String look, long seen) {
        ClientUnlocks.spend(n -> new UnlockWire.ExchangePattern(n, look, seen));
    }

    @Override
    public void exchangeCredits(long pigment, long seen) {
        ClientUnlocks.spend(n -> new UnlockWire.ExchangeCredits(n, pigment, seen));
    }

    // --- what things are called

    /** What TaCZ and its packs call things in English, for a language whose file has a name blank; read when one is. */
    private static Map<String, String> english() {
        if (english == null) {
            Map<String, String> read = new HashMap<>();
            for (Resource file : Minecraft.getInstance().getResourceManager().getResourceStack(ENGLISH)) {
                try (InputStream in = file.open()) {
                    Language.loadFromJson(in, read::put);
                } catch (IOException | RuntimeException e) {
                    TaczSpray.LOG.warn("Could not read {} of {}", ENGLISH, file.sourcePackId(), e);
                }
            }
            english = read;
        }
        return english;
    }

    private static final class GameWords implements Words {
        @Override
        public String say(String key, Object... args) {
            return Component.translatable(key, args).getString();
        }

        /** The loader's button, so the loader's text: its translations do not all call it as the mod's own do. */
        @Override
        public String modsButton() {
            return Component.translatable("fml.menu.mods").getString();
        }

        @Override
        public String look(String look) {
            return ClientCatalog.lookName(look).getString();
        }

        @Override
        public String gun(String gun) {
            ResourceLocation id = ResourceLocation.tryParse(gun);
            return id == null ? gun : TimelessAPI.getClientGunIndex(id)
                    .map(index -> Component.translatable(index.getName()).getString()).orElse(gun);
        }

        @Override
        public String type(String type) {
            String key = "tacz.type." + type + ".name";
            return Words.or(Component.translatable(key).getString(), key, () -> english().get(key), type);
        }

        @Override
        public String series(String pool) {
            return ClientCatalog.seriesName(pool.startsWith(SERIES) ? pool.substring(SERIES.length()) : pool);
        }

        @Override
        public String told(String key, List<UnlockOutcome.Arg> args) {
            return say(key, args.stream().map(this::word).toArray());
        }

        private String word(UnlockOutcome.Arg arg) {
            if (arg instanceof UnlockOutcome.Num n) {
                return Long.toString(n.n());
            } else if (arg instanceof UnlockOutcome.Look l) {
                return Words.plain(look(l.look()), l.look());
            } else if (arg instanceof UnlockOutcome.Currency c) {
                return currency(c.key());
            }
            return Words.plain(((UnlockOutcome.Text) arg).text());
        }

        /** As the server's owner calls it, or as the game does. */
        private static String currency(String key) {
            RulesWire.Rules now = ClientUnlocks.rules();
            Map<String, String> names = now == null ? Map.of() : key.equals(Wallet.PIGMENT) ? now.rules().pigmentNames()
                    : now.rules().creditsNames();
            String own = UnlockRules.nameFor(names, Minecraft.getInstance().getLanguageManager().getSelected());
            return own != null ? Words.plain(own)
                    : Component.translatable("taczspray.currency." + key).getString();
        }
    }

}
