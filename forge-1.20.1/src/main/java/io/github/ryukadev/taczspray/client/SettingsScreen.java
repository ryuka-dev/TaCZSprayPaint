package io.github.ryukadev.taczspray.client;

import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.SettingsForm;
import io.github.ryukadev.taczspray.UnlockRules;
import io.github.ryukadev.taczspray.client.ui.Words;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.fml.ModLoadingContext;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * The mod's page behind the button in the mod list: the few settings that matter in a single-player game, where no one
 * looks for a file. The rest stay in the two files, which the page names. It edits a {@link SettingsForm}; Done writes
 * what was changed, Cancel and Esc nothing.
 *
 * <p>A list of the game's own with rows of one height: a row is a setting (its name on the left, two lines at most,
 * the control on the right) or two lines of text, and a longer text runs on through more rows, so that no language runs
 * out of room.
 */
public final class SettingsScreen extends Screen {
    private static final int TOP = 24;
    private static final int BOTTOM = 32;
    private static final int ROW = 24;
    /** Two to a row, so that lines run on evenly from one row into the next. */
    private static final int LINE = ROW / 2;
    /** Where one line stands in a row of its own: beside the middle of a control. */
    private static final int MIDDLE = LINE / 2;
    private static final int WIDEST = 340;
    private static final int CONTROL = 96;
    private static final int GAP = 8;
    private static final int WHITE = 0xFFFFFF;
    private static final int GRAY = 0xA0A0A0;
    private static final int RED = 0xFF5555;

    @Nullable
    private final Screen parent;
    private final SettingsForm form;
    /** What the draws' currency is called. */
    private final String credits;
    private final List<Watched> watched = new ArrayList<>();
    private final List<EditBox> boxes = new ArrayList<>();
    private Rows rows;
    private Button done;
    private boolean failed;

    /** A setting whose problem is said below it, and the rows that say it now. */
    private static final class Watched {
        final Row setting;
        final SettingsForm.Field<?> field;
        SettingsForm.Problem said = SettingsForm.Problem.NONE;
        List<Row> below = List.of();

        Watched(Row setting, SettingsForm.Field<?> field) {
            this.setting = setting;
            this.field = field;
        }
    }

    public SettingsScreen(@Nullable Screen parent) {
        super(Component.translatable("taczspray.settings.title"));
        this.parent = parent;
        Settings.readAgain();
        PlayerSettings.readAgain();
        form = new SettingsForm(Settings.pageDefaultMode(), Settings.pageCraftCans(), Settings.pageWear(),
                PlayerSettings.pageGlass(), PlayerSettings.pageDisplayGuns(), PlayerSettings.pageHeldGuns(),
                PlayerSettings.pageCloseWhenHurt());
        // the file this page edits is this computer's: its name for them, not that of a server the game is on
        String own = UnlockRules.nameFor(Settings.creditsNames(),
                Minecraft.getInstance().getLanguageManager().getSelected());
        String translated = Component.translatable("taczspray.currency.credits").getString();
        credits = own == null ? translated : Words.plain(own, translated);
    }

    /** The button in the mod list. Called in a game with a screen only: a server never loads this class. */
    public static void register() {
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((minecraft, parent) -> new SettingsScreen(parent)));
    }

    @Override
    protected void init() {
        double scrolled = rows == null ? 0 : rows.getScrollAmount();
        watched.clear();
        boxes.clear();
        rows = new Rows(minecraft, width, height);
        fill();
        addRenderableWidget(rows);
        done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> save())
                .bounds(width / 2 - 154, height - 26, 150, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                .bounds(width / 2 + 4, height - 26, 150, 20).build());
        check();
        rows.setScrollAmount(scrolled);
    }

    private void fill() {
        if (failed) {
            text(Component.translatable("taczspray.settings.failed"), RED);
        }
        heading("taczspray.settings.worlds");
        setting("taczspray.settings.default_mode", form.defaultMode(), name -> CycleButton
                .<Mode>builder(m -> Component.translatable("taczspray.settings.mode." + m.key()))
                .withValues(Mode.values()).withInitialValue(form.defaultMode().value()).displayOnlyValue()
                .create(0, 0, CONTROL, 20, name, (b, v) -> changed(form.defaultMode(), v)));
        note("taczspray.settings.default_mode.note");
        setting("taczspray.settings.craft_cans", form.craftCans(), name -> onOff(name, form.craftCans()));
        text(Component.translatable("taczspray.settings.craft_cans.note", credits), GRAY);
        setting("taczspray.settings.wear", form.wear(), name -> onOff(name, form.wear()));
        note("taczspray.settings.wear.note");
        note("taczspray.settings.server");
        if (minecraft.level != null) {
            note("taczspray.settings.reload");
        }
        heading("taczspray.settings.display");
        setting("taczspray.settings.glass", form.glass(), name -> onOff(name, form.glass()));
        note("taczspray.settings.glass.note");
        setting("taczspray.settings.display_guns", form.displayGuns(), name -> number(name, form.displayGuns()));
        note("taczspray.settings.display_guns.note");
        setting("taczspray.settings.held_guns", form.heldGuns(), name -> number(name, form.heldGuns()));
        note("taczspray.settings.held_guns.note");
        setting("taczspray.settings.close_when_hurt", form.closeWhenHurt(), name -> onOff(name, form.closeWhenHurt()));
        note("taczspray.settings.more");
    }

    private CycleButton<Boolean> onOff(Component name, SettingsForm.Field<Boolean> field) {
        return CycleButton.onOffBuilder(field.value()).displayOnlyValue()
                .create(0, 0, CONTROL, 20, name, (b, v) -> changed(field, v));
    }

    private EditBox number(Component name, SettingsForm.Field<Integer> field) {
        EditBox box = new EditBox(font, 0, 0, CONTROL, 20, name);
        box.setMaxLength(5);
        box.setFilter(s -> s.chars().allMatch(c -> c >= '0' && c <= '9'));
        box.setValue(field.value() == null ? "" : String.valueOf(field.value()));
        box.setResponder(s -> changed(field, SettingsForm.typed(s)));
        boxes.add(box);
        return box;
    }

    private <T> void changed(SettingsForm.Field<T> field, @Nullable T value) {
        field.set(value);
        check();
    }

    /** Says below each setting what is wrong with it, and lets the page be done with once nothing typed is wrong. */
    private void check() {
        for (Watched w : watched) {
            SettingsForm.Problem now = w.field.problem();
            if (now == w.said) {
                continue;
            }
            rows.children().removeAll(w.below);
            w.said = now;
            w.below = now == SettingsForm.Problem.NONE ? List.of() : wrap(now == SettingsForm.Problem.BAD_IN_FILE
                    ? Component.translatable("taczspray.settings.bad_in_file")
                    : Component.translatable("taczspray.settings.out_of_range", SettingsForm.MOST_GUNS), RED, false);
            rows.children().addAll(rows.children().indexOf(w.setting) + 1, w.below);
        }
        rows.setScrollAmount(rows.getScrollAmount());
        done.active = form.canSave();
    }

    private void save() {
        if (!form.canSave()) {
            return;
        }
        boolean owners = Settings.write(form);
        if (PlayerSettings.write(form) && owners) {
            onClose();
        } else {
            failed = true;
            rebuildWidgets();
            // to the line that says so, also the second time
            rows.setScrollAmount(0);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void tick() {
        boxes.forEach(EditBox::tick);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 8, WHITE);
    }

    // --- rows

    private void heading(String key) {
        rows.children().addAll(wrap(Component.translatable(key).withStyle(ChatFormatting.BOLD), WHITE, true));
    }

    private void note(String key) {
        text(Component.translatable(key), GRAY);
    }

    private void text(Component text, int color) {
        rows.children().addAll(wrap(text, color, false));
    }

    /** A text, two lines to a row, from the top of the first; one line alone in the middle of its row. */
    private List<Row> wrap(Component text, int color, boolean centered) {
        List<FormattedCharSequence> lines = font.split(text, rows.getRowWidth());
        List<Row> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i += 2) {
            out.add(new Row(lines.subList(i, Math.min(i + 2, lines.size())), lines.size() == 1 ? MIDDLE : 0, color,
                    centered, null, text));
        }
        return out;
    }

    private void setting(String key, SettingsForm.Field<?> field,
                         java.util.function.Function<Component, AbstractWidget> control) {
        Component name = Component.translatable(key);
        List<FormattedCharSequence> lines = font.split(name, rows.getRowWidth() - CONTROL - GAP);
        // the last two lines beside the control; what a long name has before them, above, an odd line at the bottom of
        // its row to run on into the next
        int above = Math.max(0, lines.size() - 2);
        for (int i = -(above % 2); i < above; i += 2) {
            rows.children().add(new Row(lines.subList(Math.max(0, i), i + 2), i < 0 ? LINE : 0, WHITE, false, null,
                    name));
        }
        Row row = new Row(lines.subList(above, lines.size()), lines.size() == 1 ? MIDDLE : 0, WHITE, false,
                control.apply(name), name);
        rows.children().add(row);
        watched.add(new Watched(row, field));
    }

    private static final class Rows extends ContainerObjectSelectionList<Row> {
        Rows(Minecraft minecraft, int width, int height) {
            super(minecraft, width, height, TOP, height - BOTTOM, ROW);
        }

        @Override
        public int getRowWidth() {
            return Math.min(WIDEST, width - 30);
        }

        @Override
        protected int getScrollbarPosition() {
            return width / 2 + getRowWidth() / 2 + 6;
        }
    }

    /** Up to two lines of text, with a control beside them or alone. */
    private final class Row extends ContainerObjectSelectionList.Entry<Row> {
        private final List<FormattedCharSequence> lines;
        /** How far below the top of the row the first line is. */
        private final int down;
        private final int color;
        private final boolean centered;
        @Nullable
        private final AbstractWidget control;
        private final Component said;

        Row(List<FormattedCharSequence> lines, int down, int color, boolean centered,
            @Nullable AbstractWidget control, Component said) {
            this.lines = List.copyOf(lines);
            this.down = down;
            this.color = color;
            this.centered = centered;
            this.control = control;
            this.said = said;
        }

        @Override
        public void render(GuiGraphics g, int index, int top, int left, int rowWidth, int rowHeight, int mouseX,
                           int mouseY, boolean hovered, float partialTick) {
            int y = top + down;
            for (FormattedCharSequence line : lines) {
                g.drawString(font, line, centered ? left + (rowWidth - font.width(line)) / 2 : left, y, color);
                y += LINE;
            }
            if (control != null) {
                control.setX(left + rowWidth - control.getWidth() - 4);
                control.setY(top);
                control.render(g, mouseX, mouseY, partialTick);
            }
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return control == null ? List.of() : List.of(control);
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return control != null ? List.of(control) : List.of(new NarratableEntry() {
                @Override
                public NarrationPriority narrationPriority() {
                    return NarrationPriority.HOVERED;
                }

                @Override
                public void updateNarration(NarrationElementOutput output) {
                    output.add(NarratedElementType.TITLE, said);
                }
            });
        }
    }
}
