package io.github.ryukadev.taczspray;

import net.neoforged.neoforge.common.ModConfigSpec;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The server owner's switches, {@code config/taczspray/settings.toml} (NeoForge writes it, with these comments, on
 * the first start). Read when the server's data loads: on start and on {@code /reload}.
 */
public final class Settings {
    public static final String FILE = TaczSpray.MOD_ID + "/settings.toml";
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue CRAFT_SPRAY_CAN;
    private static final ModConfigSpec.BooleanValue CRAFT_SPRAY_CASE;
    private static final ModConfigSpec.BooleanValue CRAFT_PAINT_REMOVER;
    private static final ModConfigSpec.ConfigValue<List<?>> GRADES;
    private static final ModConfigSpec.ConfigValue<List<?>> WEAR_BANDS;
    private static final ModConfigSpec.ConfigValue<String> PLAIN_SERIES;
    private static final ModConfigSpec.ConfigValue<Object> WEAR_SHOW;
    private static final ModConfigSpec.ConfigValue<Object> KEEP_ORIGINAL;
    private static final ModConfigSpec.ConfigValue<Object> DEFAULT_MODE;
    /** The {@code [unlock]} values, keyed as {@link UnlockRules#read} takes them. */
    private static final Map<String, ModConfigSpec.ConfigValue<?>> UNLOCK = new LinkedHashMap<>();
    private static final ModConfigSpec.ConfigValue<Object> CRAFT_CANS;
    private static final ModConfigSpec.ConfigValue<Object> DRAW_LOG_ON;
    private static final ModConfigSpec.ConfigValue<Object> DRAW_LOG_DAYS;
    private static final ModConfigSpec.ConfigValue<Object> DRAW_LOG_MB;
    private static final ModConfigSpec.ConfigValue<Object> DRAW_LOG_HISTORY;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("TaCZ Spray Paint: the server owner's switches. Run /reload (or restart) after editing.",
                "Series and custom finishes go in the series/ and finishes/ folders next to this file;",
                "see examples/ and the server owners' guide.").push("crafting");
        b.comment("Spray mode's. In unlock mode cans and cases follow craft_cans, under [unlock]. A data pack's",
                "replacement for these recipes needs an id of its own: taczspray:spray_can and taczspray:spray_case",
                "exist only while the switch for the world's mode is on.");
        CRAFT_SPRAY_CAN = b.comment("Whether players can craft spray cans at a crafting table.",
                "Off: the recipe is gone; cans only come from /taczspray give (or whatever runs it).")
                .define("spray_can", true);
        CRAFT_SPRAY_CASE = b.comment("Whether players can craft spray can cases (ten finishes at once, one to keep;",
                "eight spray cans and a diamond).").define("spray_case", true);
        CRAFT_PAINT_REMOVER = b.comment("Whether players can craft paint remover.").define("paint_remover", true);
        b.pop().push("odds");
        GRADES = b.comment("Five weights for the grades, standard to unique, e.g. [79.92, 15.98, 3.2, 0.64, 0.26]",
                "(the default). A weight may be 0 (that grade never comes out); they need not add up to 100.",
                "Leave it empty, [], for the default. Series without their own \"grades\" use these too.")
                .<Object>defineList("grades", List.of(), () -> 0.0, Settings::anything);
        WEAR_BANDS = b.comment("Five weights for how worn a finish comes out: factory new, minimal wear, field-tested,",
                "well-worn, battle-scarred. The default is [3, 24, 33, 24, 16]. [3, 24, 33, 0, 0] never gives the",
                "two most worn. Leave it empty, [], for the default.")
                .<Object>defineList("wear_bands", List.of(), () -> 0.0, Settings::anything);
        b.pop().push("plain_can");
        PLAIN_SERIES = b.comment("A series (the name of a file in series/, without .json) that plain spray cans draw",
                "from: crafted ones and those given without a series or a finish. Empty: every finish, except",
                "custom finishes marked \"plain_cans\": false.")
                .define("series", "", o -> o instanceof String);
        b.pop().push("wear");
        WEAR_SHOW = b.comment("Whether painted guns show how worn they are, in both modes. Off: everyone sees every",
                "painted gun as new as its finish gets, and the wear is not told. The guns keep their wear, and spray",
                "cans still roll it: on again, it shows as before.")
                .define("show", (Object) true, Settings::present);
        b.pop().push("ten_pull");
        KEEP_ORIGINAL = b.comment("Whether the ten finishes of a spray can case can all be turned down, in spray mode:",
                "the gun then keeps the finish it had (or none), and the case is used up all the same.")
                .define("keep_original", (Object) false, Settings::present);
        b.pop().push("unlock");
        b.comment("Unlock mode: cans and credits unlock finishes for the player, who picks what their guns show",
                "(for servers and modpacks). A world's mode is in <world>/taczspray/mode.toml; the rest of this part",
                "applies to every world in unlock mode. Spray mode ignores it.");
        DEFAULT_MODE = b.comment("The mode a world starts in the first time: \"spray\" or \"unlock\". After that the",
                "world keeps its own (change it in the world's mode.toml and restart). A server's first world is",
                "often made before this file is seen: it is in spray mode then, until its mode.toml is changed.")
                .define("default_mode", (Object) "spray", Settings::present);
        UnlockRules d = UnlockRules.DEFAULT;
        CRAFT_CANS = b.comment("Whether spray cans and spray can cases can be crafted in unlock mode (the",
                "[crafting] switches are for spray mode). Off by default: crafted cans would be free draws.",
                "Recommended on for single player: without it, cans and credits come only from commands there.")
                .define("craft_cans", (Object) d.craftCans(), Settings::present);
        UNLOCK.put("craft_cans", CRAFT_CANS);
        UNLOCK.put("duplicates", b.comment("Whether a draw can give a pattern the player already has. When false, a draw",
                "with fewer new patterns left than it gives is refused and costs nothing.")
                .define("duplicates", (Object) d.duplicates(), Settings::present));
        UNLOCK.put("price", b.comment("Paint credits for one draw. A series takes credits only when its file has",
                "\"credits\": {\"price\": 260, \"ten_price\": 2600}, its own two prices.")
                .define("price", (Object) d.price(), Settings::present));
        UNLOCK.put("ten_price", b.comment("Paint credits for ten draws at once.")
                .define("ten_price", (Object) d.tenPrice(), Settings::present));
        b.push("pity");
        UNLOCK.put("pity.enabled", b.comment("The pity: one of these grades or better within so many draws, counted for",
                "each pool (plain cans, each series) separately.").define("enabled", (Object) d.pity().on(), Settings::present));
        UNLOCK.put("pity.grade", b.comment("The lowest grade it guarantees: 1 standard ... 4 collector, 5 unique.")
                .define("grade", (Object) d.pity().grade(), Settings::present));
        UNLOCK.put("pity.draws", b.comment("Within how many draws.")
                .define("draws", (Object) d.pity().draws(), Settings::present));
        b.pop().push("pigment");
        UNLOCK.put("pigment.per_grade", b.comment("Pigment a duplicate gives, by grade (five numbers, standard to unique).",
                "Only draws paid with credits give pigment; a can's duplicates give nothing.")
                .<Object>defineList("per_grade", List.of(1, 3, 10, 40, 100), () -> 0, Settings::anything));
        b.pop().push("exchange");
        UNLOCK.put("exchange.credits", b.comment("Whether players can turn pigment into paint credits.")
                .define("credits", (Object) d.creditsExchange(), Settings::present));
        UNLOCK.put("exchange.credits_percent", b.comment("What one pigment is worth, in percent of the price of a draw.")
                .define("credits_percent", (Object) d.creditsPercent(), Settings::present));
        UNLOCK.put("exchange.patterns", b.comment("Whether players can unlock a pattern of their choice with pigment.")
                .define("patterns", (Object) d.patternExchange(), Settings::present));
        UNLOCK.put("exchange.pattern_prices", b.comment("Pigment for a chosen pattern, by grade (five numbers, standard",
                "to unique); 0: that grade cannot be chosen (unique, by default).")
                .<Object>defineList("pattern_prices", List.of(20, 50, 150, 600, 0), () -> 0, Settings::anything));
        b.pop().push("names");
        UNLOCK.put("names.credits", b.comment("The server's name for paint credits, by language:",
                "[\"*=Coins\", \"zh_cn=金币\"]",
                "(* for every language without its own). Empty: the translations.")
                .<Object>defineList("credits", List.of(), () -> "", Settings::anything));
        UNLOCK.put("names.pigment", b.comment("The server's name for pigment, the same way.")
                .<Object>defineList("pigment", List.of(), () -> "", Settings::anything));
        b.pop().push("deposit");
        b.comment("/taczspray deposit <players> <objective> turns scores in an objective into paint credits, taking",
                "only the points it uses. See the server owners' guide.",
                "A deposit takes the points out of the objective. For a scoreboard that is also shown as a ranking,",
                "count the same event in a second objective and deposit from that one.");
        UnlockHooks h = UnlockHooks.DEFAULT;
        UNLOCK.put("deposit.rate", b.comment("Points to credits, written points:credits: \"1:1\", \"1:10\" (one point gives",
                "ten credits), \"50:1\" (fifty points give one). A deposit command may give its own.")
                .define("rate", (Object) h.rate().toString(), Settings::present));
        UNLOCK.put("deposit.minimum", b.comment("Points a player needs at least; below it nothing is taken.")
                .define("minimum", (Object) h.minimum(), Settings::present));
        UNLOCK.put("deposit.most_per_deposit", b.comment("Credits one player gets from one deposit at most; the points",
                "for the rest stay in their score for the next one.")
                .define("most_per_deposit", (Object) h.most(), Settings::present));
        UNLOCK.put("deposit.notify", b.comment("Whether a player who is on is told what a deposit gave them.")
                .define("notify", (Object) h.tellPlayer(), Settings::present));
        b.pop().push("commands");
        b.comment("Commands run when something happens to a player in unlock mode, as a list: ['say {name} got {look}'].",
                "They run at the end of the tick at permission level 2, as the player when they are on (so @s is them),",
                "else as the server at world spawn. A command that fails is written to the log, at most once a minute.",
                "Every trigger has {player} (for commands that pick a player: give, tp, tellraw), {name} (for",
                "scoreboard commands; either is the UUID when the name would not work there), {uuid}, and {credits}",
                "and {pigment} (the balances after the change).",
                "Write each in single quotes, as above; a command with a ' in it goes in triple single quotes:",
                "'''say {name}'s new finish: {look}'''");
        UNLOCK.put("commands.on_unlock", b.comment("When a player unlocks a pattern: {look} {grade} {pool} {source} (how:",
                "can, draw, exchange or command). An admin unlocking several at once runs none.")
                .<Object>defineList("on_unlock", List.of(), () -> "", Settings::anything));
        UNLOCK.put("commands.on_duplicate", b.comment("When a draw gives a pattern the player has: {look} {grade} {pool}",
                "{refund} (the pigment it gave, 0 for a can) {cost}.").<Object>defineList("on_duplicate", List.of(), () -> "", Settings::anything));
        UNLOCK.put("commands.on_balance", b.comment("When paint credits or pigment change: {currency} (credits or",
                "pigment) {amount} {change} (signed) {balance} {source} (why: draw, refund, exchange, deposit or",
                "command) {cost} {pool}.").<Object>defineList("on_balance", List.of(), () -> "", Settings::anything));
        b.pop().pop().push("draw_log");
        b.comment("The draw log: each draw, exchange and admin change, one line each, in <world>/taczspray/drawlog/",
                "(a tab-separated file a day). Admins read it with /taczspray log; the game never reads it to decide",
                "anything. It goes back with the world when a backup is restored: copy the folder aside first.");
        DRAW_LOG_ON = b.comment("Whether the draw log is written. Takes effect when the server starts.")
                .define("enabled", (Object) true, Settings::present);
        DRAW_LOG_DAYS = b.comment("Days of files kept, today being one; older ones are deleted as the server starts and",
                "as the day changes. 0 keeps every day.").define("keep_days", (Object) 180, Settings::present);
        DRAW_LOG_MB = b.comment("All the files together at most, in MB: past it the oldest are deleted (never the one",
                "being written). 0: no limit.").define("max_total_mb", (Object) 1024, Settings::present);
        DRAW_LOG_HISTORY = b.comment("Whether players can look at their own draws with /taczspray history: the latest 10",
                "of the last 3 days, at most once every 30 seconds.")
                .define("player_history", (Object) true, Settings::present);
        b.pop();
        SPEC = b.build();
    }

    private Settings() {
    }

    /**
     * NeoForge's own check would quietly rewrite a bad value (drop a list's bad numbers, empty a bad name) in the file;
     * every value is let through to ours instead, which logs what is wrong and keeps the file as the owner wrote it.
     * For a list's entries.
     */
    private static boolean anything(Object o) {
        return true;
    }

    /**
     * As {@link #anything}, for a single value: any value that is there is let through, but a missing one is not, so
     * NeoForge writes the key, with its comment, into the file.
     */
    private static boolean present(Object o) {
        return o != null;
    }

    /**
     * Whether {@code item} ("spray_can", "spray_case", "paint_remover") may be crafted in a world of {@code mode};
     * anything else may. In unlock mode cans and cases follow {@code craft_cans}, not the spray-mode switches. A null
     * mode is the recipes' first load, before the world's mode is read: an item either mode allows loads, and
     * {@link CraftingRecipes} takes out what this world's does not.
     */
    public static boolean craftable(String item, @Nullable Mode mode) {
        boolean can = item.equals("spray_can") || item.equals("spray_case");
        if (mode == null) {
            return can ? craftable(item, Mode.SPRAY) || craftable(item, Mode.UNLOCK) : craftable(item, Mode.SPRAY);
        }
        if (mode == Mode.UNLOCK && can) {
            return !loaded() || unlockCraftCans();
        }
        return switch (item) {
            case "spray_can" -> loaded() ? on(CRAFT_SPRAY_CAN) : true;
            case "spray_case" -> loaded() ? on(CRAFT_SPRAY_CASE) : true;
            case "paint_remover" -> loaded() ? on(CRAFT_PAINT_REMOVER) : true;
            default -> {
                TaczSpray.LOG.warn("A recipe asks whether \"{}\" may be crafted; only spray_can, spray_case and "
                        + "paint_remover have a switch", item);
                yield true;
            }
        };
    }

    /** The loader takes {@code "true"} in quotes for a yes too, and gives it back as the text it is. */
    static boolean on(ModConfigSpec.BooleanValue setting) {
        Object value = ((Supplier<?>) setting).get();
        return value instanceof Boolean yes ? yes : Boolean.parseBoolean(String.valueOf(value));
    }

    private static boolean unlockCraftCans() {
        return CRAFT_CANS.get() instanceof Boolean on ? on : UnlockRules.DEFAULT.craftCans();
    }

    /** The mode a world starts in the first time; a wrong value is logged and gives spray mode. */
    public static Mode defaultMode() {
        Object v = loaded() ? DEFAULT_MODE.get() : "spray";
        return Mode.parse(v instanceof String s ? s : null).orElseGet(() -> {
            TaczSpray.LOG.error("settings.toml [unlock] default_mode = {}: should be \"spray\" or \"unlock\"; using "
                    + "\"spray\"", v);
            return Mode.SPRAY;
        });
    }

    /** The unlock-mode rules as the file has them now, checked; what is wrong is logged. */
    public static UnlockRules unlockRules() {
        if (!loaded()) {
            return UnlockRules.DEFAULT;
        }
        Map<String, Object> values = new LinkedHashMap<>();
        UNLOCK.forEach((key, value) -> values.put(key, value.get()));
        return UnlockRules.read(values, problem -> TaczSpray.LOG.error("settings.toml {}", problem));
    }

    /** What the file calls the credits now, by language; nothing is logged, as {@link #unlockRules} does that. */
    public static Map<String, String> creditsNames() {
        if (!loaded()) {
            return Map.of();
        }
        String key = "names.credits";
        return UnlockRules.read(Map.of(key, UNLOCK.get(key).get()), problem -> { }).creditsNames();
    }

    /** The deposit settings and the commands unlock mode runs, as the file has them now; what is wrong is logged. */
    public static UnlockHooks unlockHooks() {
        if (!loaded()) {
            return UnlockHooks.DEFAULT;
        }
        Map<String, Object> values = new LinkedHashMap<>();
        UNLOCK.forEach((key, value) -> values.put(key, value.get()));
        return UnlockHooks.read(values, problem -> TaczSpray.LOG.error("settings.toml {}", problem));
    }

    /** The owner's grade weights, or null for the table's. */
    @Nullable
    public static double[] grades() {
        return loaded() ? weights(GRADES.get(), "grades") : null;
    }

    /** The owner's wear band weights, or null for the table's. */
    @Nullable
    public static double[] wearBands() {
        return loaded() ? weights(WEAR_BANDS.get(), "wear_bands") : null;
    }

    /** Whether wear shows; a wrong value is logged, at every load, and shows it. */
    public static boolean wearShown() {
        return !loaded() || WearDisplay.shown(WEAR_SHOW.get(),
                problem -> TaczSpray.LOG.error("settings.toml {}", problem));
    }

    /** Whether a ten-draw may be turned down as a whole, leaving the gun as it was; a wrong value is logged: it may not. */
    public static boolean keepOriginal() {
        return flag(KEEP_ORIGINAL, "[ten_pull] keep_original", false);
    }

    /**
     * The series plain cans draw from, or null for every finish. A name no series can have is still returned: plain
     * cans then refuse, as for a series that is not there, rather than quietly giving everything.
     */
    @Nullable
    public static String plainSeries() {
        String s = loaded() ? PLAIN_SERIES.get() : "";
        return s.isEmpty() ? null : s;
    }

    private static boolean loaded() {
        return SPEC.isLoaded();
    }

    /** The three of these the settings page shows, as the file has them: what is wrong is for the page to say. */
    public static SettingsForm.Field<Mode> pageDefaultMode() {
        return SettingsForm.mode(loaded() ? DEFAULT_MODE.get() : Mode.SPRAY.key());
    }

    public static SettingsForm.Field<Boolean> pageCraftCans() {
        boolean otherwise = UnlockRules.DEFAULT.craftCans();
        return SettingsForm.flag(loaded() ? CRAFT_CANS.get() : otherwise, otherwise);
    }

    public static SettingsForm.Field<Boolean> pageWear() {
        return SettingsForm.flag(loaded() ? WEAR_SHOW.get() : true, true);
    }

    /**
     * Writes what the settings page changed of these, and nothing else: every other value, a wrong one too, and the
     * comments stay as the file has them. Nothing takes effect before the file is read, as after an edit by hand.
     *
     * @return false when it could not be written (logged)
     */
    public static boolean write(SettingsForm form) {
        try {
            boolean changed = put(DEFAULT_MODE, form.defaultMode().toWrite().map(Mode::key))
                    | put(CRAFT_CANS, form.craftCans().toWrite())
                    | put(WEAR_SHOW, form.wear().toWrite());
            if (changed) {
                SPEC.save();
            }
            return true;
        } catch (RuntimeException e) {
            TaczSpray.LOG.error("Could not write {}", FILE, e);
            return false;
        }
    }

    private static boolean put(ModConfigSpec.ConfigValue<Object> setting, java.util.Optional<?> value) {
        value.ifPresent(setting::set);
        return value.isPresent();
    }

    /** The draw log's wrong values already logged (asked for at every command tree and completion: once is enough). */
    private static final java.util.Set<String> TOLD = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Whether the draw log is written; read as the server starts. */
    public static boolean drawLogOn() {
        return flag(DRAW_LOG_ON, "draw_log.enabled", true);
    }

    /** Whether players may look at their own draws ({@code /taczspray history}). */
    public static boolean playerHistory() {
        return flag(DRAW_LOG_HISTORY, "draw_log.player_history", true);
    }

    /** How much of the draw log is kept; read each time old files are looked for. */
    public static io.github.ryukadev.taczspray.drawlog.Cleanup.Limits drawLogLimits() {
        long days = whole(DRAW_LOG_DAYS, "draw_log.keep_days", 180, 36_500);
        long mb = whole(DRAW_LOG_MB, "draw_log.max_total_mb", 1024, 1L << 20);
        return new io.github.ryukadev.taczspray.drawlog.Cleanup.Limits((int) days, mb * 1024 * 1024);
    }

    private static boolean flag(ModConfigSpec.ConfigValue<Object> value, String key, boolean otherwise) {
        if (!loaded()) {
            return otherwise;
        }
        Object v = value.get();
        if (v instanceof Boolean on) {
            return on;
        }
        if (TOLD.add(key + "=" + v)) {
            TaczSpray.LOG.error("settings.toml {} = {}: should be true or false; using {}", key, v, otherwise);
        }
        return otherwise;
    }

    /** A whole number from 0 to {@code most}; a wrong one is logged and gives {@code otherwise}. */
    private static long whole(ModConfigSpec.ConfigValue<Object> value, String key, long otherwise, long most) {
        if (!loaded()) {
            return otherwise;
        }
        Object v = value.get();
        if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue()) && n.doubleValue() >= 0
                && n.doubleValue() <= most) {
            return n.longValue();
        }
        if (TOLD.add(key + "=" + v)) {
            TaczSpray.LOG.error("settings.toml {} = {}: should be a whole number from 0 to {}; using {}", key, v,
                    most, otherwise);
        }
        return otherwise;
    }

    @Nullable
    static double[] weights(List<?> list, String what) {
        if (list.isEmpty()) {
            return null;
        }
        if (list.size() != 5) {
            TaczSpray.LOG.error("settings.toml {}: needs five weights, has {}; using the default", what, list.size());
            return null;
        }
        double[] out = new double[5];
        double total = 0;
        for (int i = 0; i < 5; i++) {
            if (!(list.get(i) instanceof Number n) || !(n.doubleValue() >= 0 && n.doubleValue() < 1e9)) {
                TaczSpray.LOG.error("settings.toml {}: {} is not a weight (a number, 0 or more); using the default",
                        what, list.get(i));
                return null;
            }
            out[i] = n.doubleValue();
            total += out[i];
        }
        if (!(total > 0)) {
            TaczSpray.LOG.error("settings.toml {}: at least one weight must be over 0; using the default", what);
            return null;
        }
        return out;
    }
}
