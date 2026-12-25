package io.github.ryukadev.taczspray.client.ui;

import io.github.ryukadev.taczspray.LookPick;

import java.util.Locale;

/**
 * The language file's keys the screens use, in one place, so that a test can hold the files to them. What a sentence's
 * arguments are stands with it; amounts come as they are shown, names as the player reads them.
 */
public final class Texts {
    private static final String S = "taczspray.screen.";

    public static final String CREDITS = "taczspray.currency.credits";
    public static final String PIGMENT = "taczspray.currency.pigment";
    private static final String GRADE = "taczspray.grade.";

    /** What stands between the parts of what is read out. */
    public static final String AND = S + "and";
    public static final String TAB_LOOKS = S + "tab.looks";
    public static final String TAB_GUNS = S + "tab.guns";
    public static final String TAB_DRAW = S + "tab.draw";

    // --- the gun and its three layers
    public static final String RULE = S + "rule";
    public static final String NO_TYPE = S + "no_type";
    public static final String UNSET = S + "unset";
    public static final String PLAIN = S + "plain";
    public static final String PLAIN_ONLY = S + "plain.only";
    public static final String IN_USE = S + "in_use";
    /** look, scope ({@link #where}) */
    public static final String IN_USE_WHERE = S + "in_use.where";
    /** look */
    public static final String IN_USE_LOOK = S + "in_use.look";
    public static final String IN_USE_PLAIN = S + "in_use.plain";
    public static final String USE = S + "use";
    public static final String CLEAR = S + "clear";
    /** what the gun shows then */
    public static final String AFTER_CLEAR = S + "after_clear";
    public static final String PREVIEW = S + "preview";
    public static final String LEAVE = S + "leave";
    public static final String SWAP = S + "swap";
    public static final String NOT_HAD = S + "locked.stage";
    /** look and grade */
    public static final String WILL = S + "will";
    /** gun */
    public static final String BOUND = S + "bound";
    /** look */
    public static final String MISSING = S + "missing";
    public static final String OTHER_GUN = S + "other.gun";
    public static final String PAINTED = S + "painted";
    public static final String NO_LOOKS = S + "no_looks";

    // --- the note under the gun
    /** scope, the gun's own choice, the choice applied */
    public static final String NOTE_OWN = S + "note.own";
    public static final String NOTE_CLEAR_OWN = S + "note.clear_own";
    /** the type's scope, its choice, the choice applied */
    public static final String NOTE_TYPE = S + "note.type";
    /** scope, look */
    public static final String NOTE_MISS = S + "note.miss";
    /** scope */
    public static final String NOTE_MISS_FAVORITES = S + "note.miss_favorites";
    /** scope */
    public static final String NOTE_MISS_UNLOCKED = S + "note.miss_unlocked";
    /** look */
    public static final String NOTE_BOUGHT = S + "note.bought";
    /** look */
    public static final String NOTE_BOUGHT_IDLE = S + "note.bought_idle";
    public static final String NOTE_PAINTED = S + "note.painted";
    public static final String NOTE_NO_GUN = S + "note.no_gun";
    public static final String NOTE_PRICE = S + "note.price_changed";
    public static final String NOTE_LATE = S + "note.no_answer";
    public static final String NOTE_CHECK = S + "note.check";
    public static final String NOTE_LIMITED = S + "note.limited";
    /** the most a player may have */
    public static final String NOTE_FAVORITES_FULL = S + "note.favorites_full";
    public static final String NOTE_UNAVAILABLE = "taczspray.message.records_unavailable";

    // --- the looks
    public static final String RANDOM_HEAD = S + "random.head";
    public static final String REROLL = S + "reroll";
    public static final String NO_RANDOM = S + "no.random";
    /** how many there are, how many of them go on the gun */
    public static final String FITS = S + "fits";
    public static final String NO_FAVORITES = S + "no.favorites";
    public static final String FAVORITES_HOW = S + "favorites.how";
    public static final String STAR = S + "star.add";
    public static final String UNSTAR = S + "star.remove";
    public static final String PRIVACY = S + "privacy";
    public static final String HAD = S + "unlocked";
    public static final String LACKED = S + "locked";
    /** amount, pigment's name */
    public static final String PRICE = S + "price";
    /** amount, pigment's name */
    public static final String PRICE_SHORT = S + "price.short";
    /** how much is missing, pigment's name */
    public static final String SHORT_PIGMENT = S + "short.pigment";
    public static final String DRAW_ONLY = S + "draw_only";
    public static final String CAN_ONLY = S + "can_only";
    public static final String NOT_HERE = S + "not_here";
    /** the grade as a number, how many grades there are */
    public static final String GRADE_OF = S + "grade_of";
    public static final String NOTHING = S + "nothing.title";
    /** credits' name, pigment's name */
    public static final String NOTHING_HOW = S + "nothing.how";
    /** credits' name, pigment's name */
    public static final String NOTHING_HOW_ALONE = S + "nothing.how.alone";
    /** credits' name, pigment's name */
    public static final String NOTHING_HOW_CRAFT = S + "nothing.how.craft";
    public static final String OPEN_DRAW = S + "open_draw";
    public static final String NO_TABLE = S + "no_table";

    // --- the guns
    public static final String SEARCH = S + "search";
    public static final String CARRIED = S + "carried";
    /** The heading over guns without a type. */
    public static final String OTHER_GUNS = S + "other_guns";
    /** scope */
    public static final String FOLLOW = S + "follow";
    /** what is searched for */
    public static final String NOT_FOUND = S + "not_found";

    // --- the box that asks before pigment is spent
    /** look */
    public static final String BUY = S + "buy.title";
    /** guns carried, those of them it goes on */
    public static final String BUY_FITS = S + "buy.fits";
    /** The first look a player has goes on every gun at once. */
    public static final String BUY_FIRST = S + "buy.first";
    public static final String BUY_FINAL = S + "buy.final";
    public static final String CANCEL = S + "cancel";
    public static final String WAITING = S + "waiting";

    // --- draws
    public static final String POOL_PLAIN = S + "pool.plain";
    /** how many more pools there are */
    public static final String MORE_POOLS = S + "pool.more";
    /** credits' name, amount */
    public static final String PER = S + "draw.per";
    /** credits' name, amount */
    public static final String DRAW_ONE = S + "draw.one";
    /** credits' name, amount */
    public static final String DRAW_TEN = S + "draw.ten";
    /** credits' name, how much is missing */
    public static final String SHORT_ONE = S + "draw.short_one";
    /** credits' name, how much is missing */
    public static final String SHORT_TEN = S + "draw.short";
    /** draws, the grade's name */
    public static final String PITY = S + "draw.pity";
    /** pigment's name */
    public static final String PITY_NOTE = S + "draw.pity_note";
    /** chance */
    public static final String NEXT_NEW = S + "draw.next";
    public static final String COLUMN_HAD = S + "column.have";
    /** pigment's name */
    public static final String COLUMN_REFUND = S + "column.refund";
    public static final String COLUMN_BASE = S + "column.base";
    public static final String COLUMN_LONG = S + "column.long";
    /** how many looks the strip leaves out */
    public static final String MORE_LOOKS = S + "draw.more";
    public static final String NO_RULES = S + "no_rules";
    public static final String NOTHING_LEFT = "taczspray.message.nothing_new";
    public static final String NOTHING_TO_DRAW = "taczspray.message.nothing_to_unlock";

    // --- pigment turned into credits
    /** pigment's name, credits' name */
    public static final String CONVERT = S + "convert";
    /** pigment's name */
    public static final String CONVERT_SHORT = S + "convert.short";
    /** pigment's name */
    public static final String NO_PIGMENT = S + "no.pigment";
    /** pigment's name */
    public static final String AMOUNT = S + "trade.amount";
    public static final String MOST = S + "trade.most";
    public static final String LESS = S + "trade.less";
    public static final String MORE = S + "trade.more";
    /** credits, pigment they cost, credits' name, pigment's name */
    public static final String RATE = S + "trade.rate";
    public static final String TRADE = S + "trade.yes";

    // --- what a draw gave
    public static final String NEW = S + "result.new";
    public static final String ON_EVERY_GUN = S + "result.every_gun";
    /** gun */
    public static final String ON_ITS_GUN = S + "result.its_gun";
    /** pigment's name */
    public static final String AGAIN_PITY = S + "result.pity";
    /** pigment's name */
    public static final String AGAIN_CAN = S + "result.can";
    /** pigment's name */
    public static final String AGAIN_POOL = S + "result.pool";
    /** gun */
    public static final String PUT_ON = S + "put_on";
    public static final String GO_ON = S + "go_on";
    public static final String DONE = S + "done";
    public static final String TEN = S + "ten.title";
    public static final String TEN_NEW = S + "ten.new";
    /** pigment's name */
    public static final String TEN_BACK = S + "ten.back";
    /** pigment's name; the amount follows */
    public static final String TEN_AGAIN = S + "ten.duplicate";
    public static final String TEN_AGAIN_NOTHING = S + "ten.duplicate_nothing";
    /** which of how many */
    public static final String TEN_AT = S + "ten.at";
    /** While the ten turn over: the spray cans' ten say the same. */
    public static final String TURN_ALL = "taczspray.pick.skip";
    public static final String KEEP = S + "keep";
    public static final String KEEP_SURE = S + "keep.sure";
    public static final String KEEP_NONE = S + "keep.none";

    // --- beside the mouse, on items
    public static final String TIP_PAINTED = S + "tip.painted";
    public static final String TIP_WAIT = S + "tip.wait";
    public static final String TIP_NONE = S + "tip.none";
    public static final String TIP_CAN = S + "tip.can";
    public static final String TIP_CASE = S + "tip.case";
    public static final String TIP_NEW = S + "tip.new";
    public static final String TIP_AGAIN = S + "tip.dup";

    // --- the screen asked for in spray mode
    public static final String SPRAY_WORLD = S + "spray.world";
    /** the file */
    public static final String SPRAY_ADMIN = S + "spray.admin";

    private Texts() {
    }

    public static String grade(int grade) {
        return GRADE + grade;
    }

    /** What a layer covers, as a heading; the type's takes the type's name. */
    static String layer(LookPick.Layer layer) {
        return S + "layer." + layer.name().toLowerCase(Locale.ROOT);
    }

    /** The same inside a sentence. */
    static String where(LookPick.Layer layer) {
        return S + "where." + layer.name().toLowerCase(Locale.ROOT);
    }

    /** Why a layer gave the gun nothing; the look's name (or, for a finish of one gun, that gun's) is its argument. */
    static String skip(LookPick.Skip why) {
        return switch (why) {
            case NO_LOOKS_ON_GUN -> NO_LOOKS;
            case NOT_SET -> UNSET;
            case NO_TYPE -> NO_TYPE;
            case NOT_ON_GUN -> S + "skip.not_on_gun";
            case ONE_GUN_FINISH -> BOUND;
            case NO_FAVORITE_ON_GUN -> S + "skip.no_favorite_on_gun";
            case NO_UNLOCKED_ON_GUN -> S + "skip.no_unlocked_on_gun";
        };
    }

    /** The same in a few words, for a list. */
    static String skipShort(LookPick.Skip why) {
        return switch (why) {
            case NOT_ON_GUN, ONE_GUN_FINISH -> S + "skip.short.not_on_gun";
            case NO_FAVORITE_ON_GUN -> S + "skip.short.no_favorite_on_gun";
            case NO_UNLOCKED_ON_GUN -> S + "skip.short.no_unlocked_on_gun";
            case NO_LOOKS_ON_GUN, NOT_SET, NO_TYPE -> skip(why);
        };
    }

    static String random(Chosen.Kind kind) {
        return S + "random." + (kind == Chosen.Kind.FAVORITES ? "favorites" : "unlocked");
    }

    static String randomShort(Chosen.Kind kind) {
        return random(kind) + ".short";
    }
}
