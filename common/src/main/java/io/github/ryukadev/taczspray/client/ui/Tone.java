package io.github.ryukadev.taczspray.client.ui;

/**
 * The screens' colours: texts as {@code 0xRRGGBB}, fills as {@code 0xAARRGGBB}. A grade has two: a full one for bars
 * and borders, a lighter one for small letters, which the full one is too dark for on the rows' ground.
 */
public final class Tone {
    public static final int WHITE = 0xFFFFFF;
    public static final int SUB = 0xD0D0D0;
    public static final int HINT = 0x9A9A9A;
    public static final int GOLD = 0xF2C14E;
    /** Why a choice does nothing. */
    public static final int WARN = 0xE8935A;
    /** Too little of a currency. */
    public static final int SHORT = 0xFF7070;
    /** Letters on a plate, which are drawn without a shadow. */
    public static final int INK = 0x161208;
    /** A gun drawn as it is, where a grade's colour would be. */
    public static final int PLAIN_BAR = 0x8A8A8A;
    public static final int PLAIN_PLATE = 0xB8B8B8;
    static final int TAB_OFF = 0xB4B4B4;
    static final int MARK = 0xE8E8E8;
    static final int STAR_OFF = 0xE0E0E0;

    static final int BLACK = 0xFF000000;
    /** What the world is dimmed with, without its alpha. */
    static final int DIM = 0x08060C;
    static final int BAR = 0xFF0B0A0E;
    static final int TAB_ON = 0xFF26252E;
    static final int STAGE = 0xFF151515;
    static final int STAGE_EDGE = 0xFF505050;
    static final int ROW = 0xFF1B1B1F;
    static final int ROW_ON = 0xFF2B2A33;
    static final int LINE = 0xFF34343C;
    static final int AREA = 0x8C08080A;
    static final int NOTE = 0xFF2E2716;
    static final int EMPTY = 0xFF26262B;
    static final int STRIPE = 0xFF1E1E23;
    static final int PLAIN_CELL = 0xFF2A2A2E;
    static final int FIELD_EDGE = 0xFFA0A0A0;
    static final int BOX_EDGE = 0xFF9A9A9A;

    /** How dark the pattern of a look not had, or not for this gun, is drawn. */
    static final float FAINT = 0.38f;

    private static final int[] GRADE = {0x4FB848, 0x4B69FF, 0x8847FF, 0xD32CE6, 0xEB4B4B};
    private static final int[] GRADE_TEXT = {0x5CC455, 0x8199FF, 0xAB82FF, 0xE05CF0, 0xF06A6A};

    private Tone() {
    }

    /** A grade's colour for bars, borders and rings; grey for none. */
    public static int grade(int grade) {
        return grade >= 1 && grade <= GRADE.length ? GRADE[grade - 1] : 0xA0A0A0;
    }

    /** A grade's colour for small letters and the ground of plates; grey for none. */
    public static int gradeText(int grade) {
        return grade >= 1 && grade <= GRADE_TEXT.length ? GRADE_TEXT[grade - 1] : PLAIN_PLATE;
    }

    static int solid(int rgb) {
        return BLACK | rgb;
    }
}
