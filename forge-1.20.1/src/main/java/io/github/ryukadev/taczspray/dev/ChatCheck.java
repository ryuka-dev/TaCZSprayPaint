package io.github.ryukadev.taczspray.dev;

import com.electronwill.nightconfig.core.file.FileWatcher;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.Mirror;
import io.github.ryukadev.taczspray.client.ClientUnlocks;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.dev.screenChat=true} ({@code selftest.sh
 * <version> screenchat}, in an unlock-mode world): what the commands of unlock mode say, read off the chat in several
 * languages, once the owner has given both currencies names of their own and reloaded.
 *
 * <ul>
 * <li>No line shows a translation's key or a place left unfilled.
 * <li>What names a currency names it as the owner does, never by the mod's own name for it.
 * <li>In a window 320 wide, a text over the hotbar that is wider than the window comes in the chat instead, and one
 * that is not stays there.
 * </ul>
 * Lines start {@code [screenchat]}, verdicts {@code [check]}; then the game quits. Not part of the mod's behaviour.
 */
public final class ChatCheck extends Script {
    public static final String PROPERTY = "taczspray.dev.screenChat";
    /** Words of no language here. */
    private static final String CREDITS = "Zorkmid";
    private static final String PIGMENT = "Quux";
    private static final List<String> LANGUAGES = List.of("zh_cn", "en_us", "de_de", "ru_ru", "pl_pl", "fr_fr",
            "pt_br", "ja_jp");
    private static final Pattern RAW = Pattern.compile("taczspray\\.[a-z]|%(\\d+\\$)?s|\\{.*\\}");
    private static final List<String> OVER_HOTBAR = List.of("taczspray.message.gun_in_off_hand",
            "taczspray.message.bad_can", "taczspray.message.records_unavailable", "taczspray.message.removed");
    /** The draw log is read on another thread, and written there before. */
    private static final int ANSWER = 30;

    private record Said(String text, boolean overHotbar) {
    }

    /** Game thread. */
    private final List<Said> heard = new ArrayList<>();

    private ChatCheck() {
        super("screenchat", 15);
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void begin() {
        ChatCheck check = new ChatCheck();
        // last, so that what the mod keeps from going over the hotbar is not heard
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ClientChatReceivedEvent.System.class,
                e -> check.heard.add(new Said(e.getMessage().getString(), e.isOverlay())));
        check.start();
    }

    @Override
    protected void run() throws Exception {
        rename();
        for (String language : LANGUAGES) {
            act(() -> {
                DevWindow.language(language);
                mc.options.broadcastOptions();
                DevWindow.size(1280, 720, 2);
            });
            ticks(5);
            commands(language);
            narrow(language);
        }
    }

    /**
     * Changed several times at once, as an editor may save, then a single {@code /reload}: what the file says last is
     * what is in effect. The game's own watcher, which may or may not see such a change, is told to leave the file alone.
     */
    private void rename() throws Exception {
        FileWatcher.defaultInstance().removeWatch(FinishTables.folder().resolve("settings.toml"));
        String translated = on(() -> Component.translatable("taczspray.currency.credits").getString());
        String title = title(Mirror.CREDITS, translated);
        checks.check("without a name the objective has the translation for its title", translated.equals(title), title);
        run("scoreboard objectives modify " + Mirror.PIGMENT + " displayname \"By hand\"");
        for (String name : List.of("Coins", "Tokens", CREDITS)) {
            SettingsEdit.set("unlock.names", "credits", "[\"*=" + name + "\"]");
            SettingsEdit.set("unlock.names", "pigment", "[\"*=" + (name.equals(CREDITS) ? PIGMENT : name) + "\"]");
        }
        ticks(40);
        server(p -> {
            p.server.getCommands().performPrefixedCommand(p.server.createCommandSourceStack(), "reload");
            return null;
        });
        boolean known = until(() -> ClientUnlocks.rules() != null
                && ClientUnlocks.rules().rules().creditsNames().containsValue(CREDITS)
                && ClientUnlocks.rules().rules().pigmentNames().containsValue(PIGMENT), 600);
        checks.check("the names given are taken up by /reload", known, known);
        title = title(Mirror.CREDITS, CREDITS);
        checks.check("the objective goes by the owner's name", CREDITS.equals(title), title);
        title = title(Mirror.PIGMENT, "By hand");
        checks.check("a title set with a command stays", "By hand".equals(title), title);
        run("scoreboard objectives modify " + Mirror.PIGMENT
                + " displayname {\"translate\":\"taczspray.currency.pigment\"}");
        run("reload");
        title = title(Mirror.PIGMENT, PIGMENT);
        checks.check("given the translation again it goes by the owner's name", PIGMENT.equals(title), title);
        // as the world's files give it back, and the owner's name for it is taken away and given again
        for (boolean named : new boolean[]{false, true}) {
            saved(Mirror.CREDITS);
            SettingsEdit.set("unlock.names", "credits", named ? "[\"*=" + CREDITS + "\"]" : "[]");
            run("reload");
            String wanted = named ? CREDITS : translated;
            title = title(Mirror.CREDITS, wanted);
            checks.check("a title read from the world's files is changed with the name " + (named ? "given" : "taken away"),
                    wanted.equals(title), title);
        }
        until(() -> ClientUnlocks.rules().rules().creditsNames().containsValue(CREDITS), 600);
    }

    /** The title written and read again as the world's files have it: another object, its style not the empty one. */
    private void saved(String objective) throws Exception {
        server(p -> {
            var o = p.server.getScoreboard().getObjective(objective);
            o.setDisplayName(Component.Serializer.fromJson(Component.Serializer.toJson(o.getDisplayName())));
            return null;
        });
    }

    private void run(String command) throws Exception {
        server(p -> {
            p.server.getCommands().performPrefixedCommand(p.server.createCommandSourceStack(), command);
            return null;
        });
    }

    /** What an objective is titled, for this game's language; as soon as it is what is waited for. */
    private String title(String objective, String waited) throws Exception {
        String is = null;
        for (int k = 0; k < 300 && !waited.equals(is); k++) {
            ticks(2);
            is = server(p -> {
                var o = p.server.getScoreboard().getObjective(objective);
                return o == null ? null : o.getDisplayName().getString();
            });
        }
        return is;
    }

    private void commands(String language) throws Exception {
        String credits = on(() -> Component.translatable("taczspray.currency.credits").getString());
        String pigment = on(() -> Component.translatable("taczspray.currency.pigment").getString());
        List<String> bad = new ArrayList<>();
        List<String> unnamed = new ArrayList<>();
        say(language, "taczspray credits set @s 5000", true, bad, unnamed, credits, pigment);
        say(language, "taczspray pigment set @s 900", true, bad, unnamed, credits, pigment);
        say(language, "taczspray credits get @s", true, bad, unnamed, credits, pigment);
        say(language, "taczspray draw", false, bad, unnamed, credits, pigment);
        say(language, "taczspray draw ten", false, bad, unnamed, credits, pigment);
        say(language, "taczspray exchange credits 5", true, bad, unnamed, credits, pigment);
        String look = server(ChatCheck::choosable);
        checks.check(language + ": a pattern can be chosen", !look.isEmpty(), look);
        say(language, "taczspray exchange pattern " + look, true, bad, unnamed, credits, pigment);
        say(language, "taczspray exchange pattern " + look, false, bad, unnamed, credits, pigment);
        say(language, "taczspray exchange credits 99999999", true, bad, unnamed, credits, pigment);
        say(language, "taczspray odds", false, bad, unnamed, credits, pigment);
        picture(language, "odds");
        say(language, "taczspray odds admin", false, bad, unnamed, credits, pigment);
        say(language, "taczspray show @s", true, bad, unnamed, credits, pigment);
        say(language, "taczspray reroll", false, bad, unnamed, credits, pigment);
        say(language, "taczspray log recent", true, bad, unnamed, credits, pigment);
        picture(language, "log");
        say(language, "taczspray log stats", true, bad, unnamed, credits, pigment);
        say(language, "taczspray history", true, bad, unnamed, credits, pigment);
        say(language, "taczspray credits set @s 1", true, bad, unnamed, credits, pigment);
        say(language, "taczspray draw", true, bad, unnamed, credits, pigment);
        checks.check(language + ": no line shows a key or a place left unfilled", bad.isEmpty(), bad);
        checks.check(language + ": the currencies go by the owner's names", unnamed.isEmpty(), unnamed);
    }

    /** @param names whether what it says is to name a currency */
    private void say(String language, String command, boolean names, List<String> bad, List<String> unnamed,
                     String credits, String pigment) throws Exception {
        act(() -> {
            heard.clear();
            mc.gui.getChat().clearMessages(true);
        });
        server(p -> {
            p.server.getCommands().performPrefixedCommand(source(p), command);
            return null;
        });
        until(() -> !heard.isEmpty(), ANSWER * 2);
        ticks(ANSWER);
        List<Said> said = on(() -> {
            // a draw opens what it drew
            mc.setScreen(null);
            return List.copyOf(heard);
        });
        log("{} /{}", language, command);
        said.forEach(s -> log("{}   {}{}", language, s.overHotbar() ? "(over the hotbar) " : "", s.text()));
        said.stream().map(Said::text).filter(t -> RAW.matcher(t).find()).forEach(bad::add);
        said.stream().map(Said::text).filter(t -> t.contains(credits) || t.contains(pigment)).forEach(unnamed::add);
        if (names && said.stream().noneMatch(s -> s.text().contains(CREDITS) || s.text().contains(PIGMENT))) {
            unnamed.add("/" + command + ": " + said);
        }
    }

    private static CommandSourceStack source(ServerPlayer player) {
        return player.createCommandSourceStack().withPermission(4);
    }

    /** The first pattern the command itself offers. */
    private static String choosable(ServerPlayer player) {
        var commands = player.server.getCommands().getDispatcher();
        return commands.getCompletionSuggestions(commands.parse("taczspray exchange pattern ", source(player))).join()
                .getList().stream().map(s -> s.getText()).findFirst().orElse("");
    }

    private void picture(String language, String of) throws Exception {
        act(() -> mc.setScreen(new ChatScreen("")));
        ticks(3);
        act(() -> {
            Screenshot.grab(mc.gameDirectory, "taczspray-chat-" + of + "-" + language + ".png",
                    mc.getMainRenderTarget(), c -> { });
            mc.setScreen(null);
        });
    }

    private void narrow(String language) throws Exception {
        act(() -> DevWindow.size(640, 480, 2));
        for (String key : OVER_HOTBAR) {
            act(heard::clear);
            int width = on(() -> mc.font.width(Component.translatable(key)));
            server(p -> {
                p.displayClientMessage(Component.translatable(key), true);
                return null;
            });
            until(() -> !heard.isEmpty(), ANSWER);
            ticks(2);
            List<Said> said = on(() -> List.copyOf(heard));
            boolean wide = width > 320;
            checks.check(language + ": " + key + ", " + width + " wide, is told " + (wide ? "in the chat"
                    : "over the hotbar"), said.size() == 1 && said.get(0).overHotbar() != wide, said);
        }
    }
}
