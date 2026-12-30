package io.github.ryukadev.taczspray.dev;

import com.tacz.guns.api.item.IGun;
import io.github.ryukadev.taczspray.Checks;
import java.nio.file.Path;
import java.nio.file.Files;
import net.minecraft.world.level.storage.LevelResource;
import io.github.ryukadev.taczspray.WorldMode;
import io.github.ryukadev.taczspray.ModeFile;
import io.github.ryukadev.taczspray.Mode;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishOffer;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.ItemData;
import io.github.ryukadev.taczspray.Paintings;
import io.github.ryukadev.taczspray.Settings;
import io.github.ryukadev.taczspray.ShippedPaintings;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.TenPull;
import io.github.ryukadev.taczspray.client.ClientCatalog;
import io.github.ryukadev.taczspray.client.FinishText;
import io.github.ryukadev.taczspray.client.FinishTextures;
import io.github.ryukadev.taczspray.client.LookState;
import io.github.ryukadev.taczspray.client.PickScreen;
import io.github.ryukadev.taczspray.client.RevealScreen;
import io.github.ryukadev.taczspray.client.WearBar;
import io.github.ryukadev.taczspray.client.perf.Meter;
import io.github.ryukadev.taczspray.client.perf.SwapLog;
import io.github.ryukadev.taczspray.item.CanLabel;
import io.github.ryukadev.taczspray.item.ModItems;
import io.github.ryukadev.taczspray.item.TenPullChoices;
import io.github.ryukadev.taczspray.net.ChooseMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.ClientCommandHandler;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.MixinEnvironment;

import java.io.IOException;
import java.util.function.Consumer;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.selftest=true}. In a singleplayer world,
 * with no input: audits every mixin; puts a spray can in the main hand and an AK-47 in the off hand and finishes a
 * spray on the server (the real roll, the real reveal); screenshots the reveal, then the painted gun in hand next to
 * two more painted ones on the ground; then takes the paint off with the remover and checks it is gone; quits. Along
 * the way it checks that a can and a remover are used up only when they do their work, and not in creative mode.
 * The gun is {@code -Dtaczspray.selftest.gun=<TaCZ gun id>} (default tacz:ak47). Not part of the mod's behaviour.
 */
public final class SelfTest {
    public static final String PROPERTY = "taczspray.selftest";
    /** The verdicts the self-test script reads ({@code [check]} lines, then the summary). */
    private static final Checks CHECKS = new Checks(TaczSpray.LOG::info);
    /** Not a gun of TaCZ's: every gun of its own pack has finishes, so a gun with none is one no pack has. */
    private static final String NO_FINISHES = "tacz:taczspray_no_gun";
    private static final String SERIES = "selftest_metal";
    /** The self-test script's own finishes: one for a can, one kept out of plain cans. */
    private static final String CUSTOM = "custom_selftest_stripes";
    private static final String KEPT = "custom_selftest_kept";

    private int ticks = -1;

    private SelfTest() {
    }

    public static boolean enabled() {
        return Boolean.getBoolean(PROPERTY);
    }

    public static void start() {
        NeoForge.EVENT_BUS.addListener(new SelfTest()::tick);
    }

    /**
     * Loads every class a mixin is for, of every mod there is. {@code -Dtaczspray.selftest.audit=false} leaves that out
     * in a modpack, where another mod's class may not be loaded this early.
     */
    public static void audit() {
        if (!Boolean.parseBoolean(System.getProperty(PROPERTY + ".audit", "true"))) {
            return;
        }
        try {
            MixinEnvironment.getCurrentEnvironment().audit();
            TaczSpray.LOG.info("[selftest] mixin audit passed");
        } catch (Throwable t) {
            TaczSpray.LOG.error("[selftest] mixin audit failed", t);
        }
    }

    private void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        ticks++;
        switch (ticks) {
            // the test world is reused; a player who died in it (an earlier run, or anything else) starts again
            case 40 -> {
                if (mc.player.isDeadOrDying()) {
                    mc.player.respawn();
                }
            }
            case 60 -> onServer(mc, SelfTest::setUp);
            case 80 -> onServer(mc, SelfTest::spray);
            case 250 -> {
                TaczSpray.LOG.info("[selftest] reveal screen open: {}", mc.screen != null);
                shot(mc, "reveal");
            }
            case 270 -> {
                mc.setScreen(null);
                onServer(mc, player -> {
                    ItemStack gun = player.getOffhandItem().copy();
                    player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                    player.getInventory().setItem(0, gun);
                });
                mc.player.getInventory().selected = 0;
                mc.player.setXRot(55f);
            }
            case 340 -> {
                TaczSpray.LOG.info("[selftest] painted gun in hand: {}", FinishTag.of(mc.player.getMainHandItem()));
                shot(mc, "painted");
            }
            case 350 -> onServer(mc, player -> {
                ItemStack gun = player.getMainHandItem().copy();
                player.setItemInHand(InteractionHand.OFF_HAND, gun);
                ItemStack remover = new ItemStack(ModItems.PAINT_REMOVER.get());
                player.getInventory().setItem(0, remover);
                GameType mode = player.gameMode.getGameModeForPlayer();
                player.setGameMode(GameType.SURVIVAL);
                remover.getItem().finishUsingItem(remover, player.level(), player);
                player.setGameMode(mode);
                TaczSpray.LOG.info("[selftest] after the remover: {}; removers left {} (expect 0)",
                        FinishTag.of(player.getOffhandItem()), player.getMainHandItem().getCount());
                CHECKS.check("remover", FinishTag.of(player.getOffhandItem()) == null && player.getMainHandItem().getCount() == 0, "removers left " + player.getMainHandItem().getCount());
            });
            case 370 -> onServer(mc, SelfTest::labels);
            case 400 -> {
                ItemStack can = new ItemStack(ModItems.SPRAY_CAN.get());
                CanLabel.ofSeries(SERIES).writeTo(can);
                TaczSpray.LOG.info("[selftest] client: series {} is called \"{}\"; a can of it says {}", SERIES,
                        ClientCatalog.seriesName(SERIES), can.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.NORMAL).stream()
                                .map(Component::getString).toList());
                Paintings.shipped().entries().forEach(painted -> TaczSpray.LOG.info("[selftest] client: painted "
                                + "finish {} is called \"{}\"; its swatch is {}", painted.look(),
                        ClientCatalog.lookName(painted.look()).getString(), ClientCatalog.pattern(
                                painted.gun().substring(painted.gun().indexOf(':') + 1) + "_" + painted.look(),
                                painted.look())));
                TaczSpray.LOG.info("[selftest] reveal open for the one-finish can: {}", mc.screen != null);
                shot(mc, "reveal-one");
            }
            case 420 -> {
                mc.setScreen(null);
                onServer(mc, SelfTest::owner);
            }
            case 470 -> {
                // JEI shows the recipes the server sent to the client; a recipe switched off never gets here
                var recipes = mc.level.getRecipeManager();
                TaczSpray.LOG.info("[selftest] client recipes (what JEI can show): spray can {}, paint remover {} "
                                + "(expect false, true); JEI loaded {}",
                        recipes.byKey(TaczSpray.id("spray_can")).isPresent(),
                        recipes.byKey(TaczSpray.id("paint_remover")).isPresent(),
                        ModList.get().isLoaded("jei"));
                CHECKS.check("client recipes", !mc.level.getRecipeManager().byKey(TaczSpray.id("spray_can")).isPresent() && mc.level.getRecipeManager().byKey(TaczSpray.id("paint_remover")).isPresent(), "spray can off, remover on");
                TaczSpray.LOG.info("[selftest] reveal open for the custom finish: {}", mc.screen != null);
                shot(mc, "reveal-custom");
            }
            case 480 -> {
                mc.setScreen(null);
                mc.player.getInventory().selected = 0;
                mc.player.setXRot(55f);
            }
            case 540 -> {
                ItemStack held = mc.player.getMainHandItem();
                TaczSpray.LOG.info("[selftest] client: holds {}; the server sent {}: {}; tooltip {}", FinishTag.of(held),
                        CUSTOM, ClientCatalog.custom(CUSTOM) != null, held.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player,
                                TooltipFlag.NORMAL).stream().map(Component::getString).limit(3).toList());
                shot(mc, "custom");
            }
            case 545 -> {
                // the tooltips as the game draws them, in whatever language the game is in
                ItemStack can = new ItemStack(ModItems.SPRAY_CAN.get());
                TaczSpray.LOG.info("[selftest] {}: can tooltip {}", mc.getLanguageManager().getSelected(),
                        can.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.NORMAL).stream()
                                .map(c -> c.getString() + " (" + mc.font.width(c) + " px)").toList());
                showTooltip(mc, can);
            }
            case 550 -> shot(mc, "tooltip-can");
            case 551 -> {
                showTooltip(mc, mc.player.getMainHandItem().copy());
                watch();
            }
            case 556 -> {
                if (noFrameYet()) {
                    return;
                }
                wearBar("a tooltip", true, mc.screen != null);
                shot(mc, "tooltip-gun");
            }
            // skipping a reveal, and being hurt during one: both close it and put the result in the chat
            case 560 -> onServer(mc, SelfTest::sprayOnce);
            case 572 -> {
                boolean open = mc.screen instanceof RevealScreen;
                if (open) {
                    mc.screen.keyPressed(GLFW.GLFW_KEY_SPACE, 0, 0);
                }
                TaczSpray.LOG.info("[selftest] skip: reveal was open {}, closed after a key {} (expect true, true)",
                        open, mc.screen == null);
                CHECKS.check("reveal skips on a key", open && mc.screen == null, "open " + open + ", closed " + (mc.screen == null));
            }
            case 576 -> shot(mc, "skipped");
            case 580 -> onServer(mc, SelfTest::sprayOnce);
            case 590 -> onServer(mc, player -> {
                GameType mode = player.gameMode.getGameModeForPlayer();
                player.setGameMode(GameType.SURVIVAL);
                player.hurt(player.damageSources().generic(), 1f);
                player.setGameMode(mode);
                player.setHealth(player.getMaxHealth());
            });
            case 595 -> {
                TaczSpray.LOG.info("[selftest] hurt during a reveal: closed {} (expect true)", mc.screen == null);
                CHECKS.check("reveal closes when hurt", mc.screen == null, mc.screen);
                shot(mc, "hurt");
            }
            // a ten-pull: ten cans gone, the gun keeps its finish until one of the ten is kept; closing leaves them
            case 600 -> onServer(mc, SelfTest::tenPull);
            case 614 -> {
                boolean open = mc.screen instanceof PickScreen;
                if (open) {
                    mc.screen.keyPressed(GLFW.GLFW_KEY_SPACE, 0, 0);
                }
                TaczSpray.LOG.info("[selftest] ten-pull screen open {} (expect true)", open);
                CHECKS.check("ten-pull screen opens", open, open);
            }
            case 618 -> shot(mc, "pick");
            case 620 -> {
                if (mc.screen instanceof PickScreen pick) {
                    pick.pick(3);
                }
                watch();
            }
            case 628 -> {
                if (noFrameYet()) {
                    return;
                }
                wearBar("the case screen", true, mc.screen instanceof PickScreen pick && pick.picked() == 3);
                shot(mc, "pick-3");
            }
            case 630 -> {
                if (mc.screen != null) {
                    mc.screen.onClose();
                }
                TaczSpray.LOG.info("[selftest] closed without keeping: the ten still on the gun {} (expect true)",
                        TenPull.of(mc.player.getOffhandItem()) != null);
                CHECKS.check("ten stay on the gun when closed", TenPull.of(mc.player.getOffhandItem()) != null, "ten on the gun");
            }
            case 634 -> shot(mc, "pick-later");
            case 636 -> onServer(mc, player -> player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack(), "taczspray choose"));
            case 644 -> {
                boolean open = mc.screen instanceof PickScreen;
                if (mc.screen instanceof PickScreen pick) {
                    pick.pick(3);
                    pick.keep();
                }
                TaczSpray.LOG.info("[selftest] /taczspray choose opened it again {} (expect true)", open);
                CHECKS.check("choose opens it again", open, open);
            }
            case 652 -> onServer(mc, player -> {
                ItemStack gun = player.getOffhandItem();
                TaczSpray.LOG.info("[selftest] kept the fourth: {}; the ten gone {} (expect true, true)",
                        tenPull != null && tenPull.finishes().get(3).equals(FinishTag.of(gun)), TenPull.of(gun) == null);
                CHECKS.check("the kept one is on the gun", tenPull != null && tenPull.finishes().get(3).equals(FinishTag.of(gun)) && TenPull.of(gun) == null, FinishTag.of(gun));
            });
            // none of the ten: refused while the owner does not allow it, else the gun is as it was
            case 653 -> {
                patience = SETTINGS_READ;
                onServer(mc, player -> {
                    turnDown(player, false);
                    keepBefore = setKeepOriginal("true");
                });
            }
            case 654 -> {
                if (keepNotYet(true)) {
                    return;
                }
                patience = SETTINGS_READ;
                onServer(mc, player -> {
                    turnDown(player, true);
                    setKeepOriginal(keepBefore);
                });
            }
            case 655 -> {
                if (keepNotYet(false)) {
                    return;
                }
            }
            case 656 -> shot(mc, "kept");
            // cases from the command; then the icons in the hotbar: a plain can, a series can, a one-finish can (those
            // two labelled), a plain case, a series case, a remover
            case 657 -> onServer(mc, player -> {
                player.getInventory().clearContent();
                player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack(),
                        "taczspray give @s case series " + SERIES + " 2");
                int cases = player.getInventory().countItem(ModItems.SPRAY_CASE.get());
                TaczSpray.LOG.info("[selftest] /taczspray give @s case series ... 2: {} series cases (expect 2, true)",
                        cases + ", " + CanLabel.of(player.getInventory().getItem(0)).map(l -> SERIES.equals(l.series()))
                                .orElse(false));
                CHECKS.check("give case series", cases == 2 && CanLabel.of(player.getInventory().getItem(0)).map(l -> SERIES.equals(l.series())).orElse(false), "cases " + cases);
                ItemStack seriesCan = new ItemStack(ModItems.SPRAY_CAN.get());
                CanLabel.ofSeries(SERIES).writeTo(seriesCan);
                ItemStack look = new ItemStack(ModItems.SPRAY_CAN.get());
                CanLabel.ofLook("gold").writeTo(look);
                ItemStack seriesCase = player.getInventory().getItem(0).copy();
                player.getInventory().setItem(0, new ItemStack(ModItems.SPRAY_CAN.get()));
                player.getInventory().setItem(1, seriesCan);
                player.getInventory().setItem(2, look);
                player.getInventory().setItem(3, new ItemStack(ModItems.SPRAY_CASE.get()));
                player.getInventory().setItem(4, seriesCase);
                player.getInventory().setItem(5, new ItemStack(ModItems.PAINT_REMOVER.get()));
                player.getInventory().selected = 6;
            });
            case 662 -> shot(mc, "icons");
            // the recording help: /hidehud takes every overlay away (hotbar, crosshair, TaCZ's ammo counter) and
            // leaves the held gun drawn; a second /hidehud brings them back
            case 663 -> onServer(mc, player -> player.getInventory().setItem(6, DevGuns.make("tacz:ak47")));
            case 666 -> mc.player.getInventory().selected = 6;
            case 672 -> shot(mc, "hidehud-before");
            case 673 -> {
                boolean ran = ClientCommandHandler.runCommand("hidehud");
                TaczSpray.LOG.info("[selftest] /hidehud ran: {} (expect true)", ran);
                CHECKS.check("/hidehud", ran, ran);
            }
            case 676 -> shot(mc, "hidehud");
            case 677 -> {
                boolean ran = ClientCommandHandler.runCommand("hidehud");
                TaczSpray.LOG.info("[selftest] /hidehud again ran: {} (expect true)", ran);
                CHECKS.check("/hidehud again", ran, ran);
            }
            case 681 -> shot(mc, "hidehud-off");
            // the filming rig: a plain can lands on the rigged pattern, and its reel still scrolls through others
            case 685 -> onServer(mc, player -> {
                var commands = player.server.getCommands();
                commands.performPrefixedCommand(player.createCommandSourceStack(), "taczspray_dev rig " + RIGGED);
                sprayOnce(player);
                Finish got = FinishTag.of(player.getOffhandItem());
                TaczSpray.LOG.info("[selftest] rigged to {}, a plain can gave {} (expect the same)", RIGGED,
                        got == null ? null : got.look());
                CHECKS.check("the rig lands", got != null && RIGGED.equals(got.look()), got);
                commands.performPrefixedCommand(player.createCommandSourceStack(), "taczspray_dev rig off");
            });
            case 705 -> {
                watch();
                shot(mc, "rigged-scrolling");
            }
            case 880 -> {
                wearBar("the reveal", true, mc.screen instanceof RevealScreen);
                shot(mc, "rigged-landed");
            }
            case 885 -> {
                mc.setScreen(null);
                onServer(mc, player -> {
                    sprayOnce(player);
                    Finish got = FinishTag.of(player.getOffhandItem());
                    TaczSpray.LOG.info("[selftest] rig off, a plain can gave {} (gold now and then by chance)",
                            got == null ? null : got.look());
                });
            }
            case 890 -> mc.setScreen(null);
            case 895 -> pickWithPaintings(mc);
            case 915 -> shot(mc, "pick-painted");
            // the owner turns wear off and on again: what is drawn and told changes, what the gun stores does not
            case 920 -> holdWornGun(mc, 9);
            case 930 -> {
                worn(mc, true);
                wearSwitch = WearSwitch.to(false);
            }
            case 931 -> awaitWearSwitch(mc);
            case 935 -> {
                worn(mc, false);
                showTooltip(mc, mc.player.getMainHandItem().copy());
                watch();
                // the same gun handed back with another count of rounds, as on firing: no change of gun, though its
                // finish has been drawn at another wear since it was last read
                changes = SwapLog.RENDER.written();
                onServer(mc, player -> {
                    ItemStack gun = player.getInventory().getItem(0).copy();
                    IGun of = IGun.getIGunOrNull(gun);
                    of.setCurrentAmmoCount(gun, of.getCurrentAmmoCount(gun) + 1);
                    player.getInventory().setItem(0, gun);
                });
            }
            case 940 -> {
                if (noFrameYet()) {
                    return;
                }
                wearBar("a tooltip", false, mc.screen != null);
                shot(mc, "tooltip-no-wear");
            }
            case 942 -> {
                pickWithPaintings(mc);
                watch();
            }
            case 956 -> {
                if (noFrameYet()) {
                    return;
                }
                CHECKS.check("wear not shown: the same gun handed back is no change of gun",
                        !SwapLog.RENDER.waiting() && SwapLog.RENDER.written() == changes
                                && rounds(mc.player.getMainHandItem()) > 0,
                        SwapLog.RENDER.written() - changes + " recorded, waiting " + SwapLog.RENDER.waiting()
                                + ", rounds " + rounds(mc.player.getMainHandItem()));
                if (mc.screen instanceof PickScreen) {
                    mc.screen.keyPressed(GLFW.GLFW_KEY_SPACE, 0, 0);
                }
            }
            case 960 -> {
                if (mc.screen instanceof PickScreen pick) {
                    pick.pick(1);
                }
                watch();
            }
            case 963 -> {
                if (noFrameYet()) {
                    return;
                }
                wearBar("the case screen", false, mc.screen instanceof PickScreen pick && pick.picked() == 1);
                shot(mc, "pick-no-wear");
            }
            case 964 -> {
                mc.setScreen(null);
                watch();
                onServer(mc, SelfTest::sprayOnce);
            }
            case 1160 -> {
                wearBar("the reveal", false, mc.screen instanceof RevealScreen);
                shot(mc, "reveal-no-wear");
            }
            // never held with wear shown: only at its least wear was its texture ever made
            case 1165 -> holdWornGun(mc, 10);
            case 1195 -> {
                worn(mc, false);
                // the change of gun is told from the gun's own data and closed by what is drawn: both of one wear
                SwapLog log = SwapLog.RENDER;
                SwapLog.Outcome outcome = log.size() == 0 ? null : log.outcome(log.size() - 1);
                CHECKS.check("wear not shown: the gun change log saw the gun painted", !log.waiting()
                        && (outcome == SwapLog.Outcome.PAINTED_AT_ONCE || outcome == SwapLog.Outcome.PAINTED_LATER),
                        outcome + (log.waiting() ? ", and one not closed" : ""));
                LookState state = FinishTextures.instance().state(mc.player.getMainHandItem(),
                        io.github.ryukadev.taczspray.client.Holder.own(mc.player.getUUID()));
                CHECKS.check("wear not shown: the texture asked about is the one drawn", state == LookState.READY, state);
                wearSwitch = WearSwitch.to(true);
            }
            case 1196 -> awaitWearSwitch(mc);
            case 1200 -> worn(mc, true);
            // the world is kept, and the other loader's check counts the painted guns it finds in it
            case 1203 -> onServer(mc, player -> player.getInventory().setItem(0, ItemStack.EMPTY));
            case 1205 -> {
                // every image made for a texture is one kept or one let go of, also when a registration failed
                String leaks = FinishTextures.instance().leaks();
                TaczSpray.LOG.info("[selftest] composed textures add up: {} (expect null)", leaks);
                CHECKS.check("composed textures add up", leaks == null, leaks);
                if (Boolean.getBoolean("taczspray.dev.failGlassRegister")) {
                    int failed = FinishTextures.instance().glassFailed();
                    TaczSpray.LOG.info("[selftest] glass registrations made to fail: {} (expect more than 0)", failed);
                    CHECKS.check("glass registrations made to fail", failed > 0, failed);
                }
                TaczSpray.LOG.info("[selftest] done");
                CHECKS.summary();
                mc.stop();
            }
            default -> {
            }
        }
    }

    /**
     * In survival: a gun with no finishes takes no can; a spray takes one; then in creative a spray takes none. The
     * player's game mode is put back after.
     */
    /**
     * Opens a case's ten made up here, to see how finishes that are not shown by a pattern are: the painted finish
     * the rig is set to, or else the mod's first, fresh and worn (the gun itself), the owner's finish with an icon,
     * the rest as they are rolled.
     * Nothing of it reaches the server.
     */
    private static void pickWithPaintings(Minecraft mc) {
        ShippedPaintings.Entry painted = riggedPainting();
        if (painted == null) {
            painted = Paintings.shipped().entries().stream().findFirst().orElse(null);
        }
        String gunId = painted == null ? "tacz:ak47" : painted.gun();
        String gun = gunId.substring(gunId.indexOf(':') + 1);
        java.util.List<Finish> ten = new java.util.ArrayList<>();
        if (painted != null) {
            ten.add(new Finish(gun + "_" + painted.look(), painted.look(), painted.grade(), 1, 0.02, 0, 0));
            ten.add(new Finish(gun + "_" + painted.look(), painted.look(), painted.grade(), 4, 0.42, 0, 0));
        }
        ten.add(new Finish(gun + "_custom_selftest_stripes", "custom_selftest_stripes", 3, 1, 0.05, 0, 0));
        java.util.Random random = new java.util.Random(7);
        while (ten.size() < TenPull.SIZE) {
            ten.add(FinishTables.current().roll(gunId, random::nextDouble).orElseThrow());
        }
        PickScreen.open(new io.github.ryukadev.taczspray.net.ChoiceMessage(gun(gunId), new TenPull(1, ten), false, false));
        TaczSpray.LOG.info("[selftest] a ten with {} painted finishes of ours and one with an icon: {}",
                painted == null ? 0 : 2, ClientCatalog.preview(ten.get(ten.size() > 2 ? 2 : 0).id(),
                        "custom_selftest_stripes"));
    }

    /** The pattern the filming rig is tried with; {@code -Dtaczspray.selftest.rig=} for another. */
    private static final String RIGGED = System.getProperty("taczspray.selftest.rig", "gold");

    /** The ten-pull the self-test made, to check which one ends up on the gun. */
    private static TenPull tenPull;

    /** How many ticks the game may take to read the settings file again. */
    private static final int SETTINGS_READ = 600;
    /** What {@code [ten_pull] keep_original} was set to before the check changed it. */
    private static String keepBefore = "false";

    /** Puts the ten on the gun in the off hand once more and asks to keep it as it was. */
    private static void turnDown(ServerPlayer player, boolean allowed) {
        ItemStack gun = player.getOffhandItem();
        Finish had = FinishTag.of(gun);
        String what = "keeping the gun as it was, " + (allowed ? "allowed: only the ten are gone"
                : "not allowed: the ten stay");
        if (tenPull == null || had == null) {
            CHECKS.check(what, false, "no ten, or no finish on the gun: " + had);
            return;
        }
        TenPull again = new TenPull(tenPull.nonce() + (allowed ? 2 : 1), tenPull.finishes());
        again.writeTo(gun);
        TenPullChoices.choose(player, again.nonce(), ChooseMessage.KEEP);
        TenPull left = TenPull.of(gun);
        CHECKS.check(what, (left == null) == allowed && had.equals(FinishTag.of(gun)), "the ten "
                + (left == null ? "gone" : "there") + ", " + FinishTag.of(gun));
        TenPull.remove(gun);
    }

    /** @return what stood in the settings file before */
    private static String setKeepOriginal(String value) {
        try {
            return SettingsEdit.set("ten_pull", "keep_original", value);
        } catch (IOException e) {
            CHECKS.check("[ten_pull] keep_original set to " + value, false, e);
            return value;
        }
    }

    /** Stays on this step until the game has read the setting again, or it was not in time. */
    private boolean keepNotYet(boolean allowed) {
        if (Settings.keepOriginal() == allowed) {
            return false;
        }
        if (patience-- > 0) {
            ticks--;
            return true;
        }
        CHECKS.check("[ten_pull] keep_original = " + allowed + " is read", false, "not in time");
        return false;
    }

    /** A spray can case, in survival, on an AK-47 that already has a finish; then a can and a remover on it. */
    private static void tenPull(ServerPlayer player) {
        GameType mode = player.gameMode.getGameModeForPlayer();
        player.setGameMode(GameType.SURVIVAL);
        ItemStack gun = gun("tacz:ak47");
        Finish before = FinishTables.current().roll("tacz:ak47", player.getRandom()::nextDouble).orElseThrow();
        FinishTag.write(before, gun);
        player.setItemInHand(InteractionHand.OFF_HAND, gun);
        ItemStack cases = new ItemStack(ModItems.SPRAY_CASE.get());
        player.getInventory().setItem(0, cases);
        player.getInventory().selected = 0;
        cases.getItem().finishUsingItem(cases, player.level(), player);
        ItemStack held = player.getOffhandItem();
        tenPull = TenPull.of(held);
        TaczSpray.LOG.info("[selftest] ten-pull: cases left {}, ten on the gun {}, its finish unchanged {} "
                + "(expect 0, true, true)", cases.getCount(), tenPull != null, before.equals(FinishTag.of(held)));
        CHECKS.check("ten-pull", cases.getCount() == 0 && tenPull != null && before.equals(FinishTag.of(held)), "cases left " + cases.getCount());
        ItemStack one = new ItemStack(ModItems.SPRAY_CAN.get());
        player.getInventory().setItem(0, one);
        one.getItem().finishUsingItem(one, player.level(), player);
        ItemStack remover = new ItemStack(ModItems.PAINT_REMOVER.get());
        player.getInventory().setItem(1, remover);
        remover.getItem().finishUsingItem(remover, player.level(), player);
        TaczSpray.LOG.info("[selftest] while the ten wait: a can kept {}, a remover kept {}, finish still there {} "
                + "(expect true, true, true)", one.getCount() == 1, remover.getCount() == 1,
                before.equals(FinishTag.of(held)));
        CHECKS.check("nothing else while the ten wait", one.getCount() == 1 && remover.getCount() == 1 && before.equals(FinishTag.of(held)), "can " + one.getCount() + ", remover " + remover.getCount());
        player.getInventory().setItem(1, ItemStack.EMPTY);
        player.setGameMode(mode);
    }

    /** One plain can on the AK-47 in the off hand, for a reveal to skip. */
    private static void sprayOnce(ServerPlayer player) {
        ItemStack can = new ItemStack(ModItems.SPRAY_CAN.get());
        player.getInventory().setItem(0, can);
        player.getInventory().selected = 0;
        ShippedPaintings.Entry painted = riggedPainting();
        player.setItemInHand(InteractionHand.OFF_HAND, gun(painted == null ? "tacz:ak47" : painted.gun()));
        can.getItem().finishUsingItem(can, player.level(), player);
    }

    /** The painted finish of the mod's the rig is set to, when it is one: the rig sprays the gun it is for. */
    private static ShippedPaintings.Entry riggedPainting() {
        return Paintings.shipped().entries().stream().filter(e -> e.look().equals(RIGGED)).findFirst().orElse(null);
    }

    private static void spray(ServerPlayer player) {
        ItemStack can = player.getMainHandItem();
        ItemStack gun = player.getOffhandItem();
        GameType mode = player.gameMode.getGameModeForPlayer();
        player.setGameMode(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.OFF_HAND, gun(NO_FINISHES));
        can.getItem().finishUsingItem(can, player.level(), player);
        int refused = can.getCount();
        player.setItemInHand(InteractionHand.OFF_HAND, gun);
        can.getItem().finishUsingItem(can, player.level(), player);
        int sprayed = can.getCount();
        player.setGameMode(GameType.CREATIVE);
        can.getItem().finishUsingItem(can, player.level(), player);
        int creative = can.getCount();
        player.setGameMode(mode);
        TaczSpray.LOG.info("[selftest] sprayed: {}", FinishTag.of(player.getOffhandItem()));
        TaczSpray.LOG.info("[selftest] cans 2 -> {} on a gun with no finishes, {} after a spray, {} after one in "
                + "creative (expect 2, 1, 1)", refused, sprayed, creative);
        CHECKS.check("cans taken", refused == 2 && sprayed == 1 && creative == 1, refused + ", " + sprayed + ", " + creative);
    }

    /**
     * Labelled cans, in survival: one of the series sprays one of its patterns; one for a single finish sprays that
     * (and its reveal has nothing to scroll past); a series the server lacks, a finish the gun lacks and a damaged label
     * spray nothing and take no can. Then {@code /taczspray give}. The series comes from the test game's
     * {@code config/taczspray/series/}, which the self-test script writes.
     */
    private static void labels(ServerPlayer player) {
        GameType mode = player.gameMode.getGameModeForPlayer();
        player.setGameMode(GameType.SURVIVAL);
        TaczSpray.LOG.info("[selftest] series loaded: {}", FinishTables.series().keySet());
        TaczSpray.LOG.info("[selftest] series can: {}", sprayWith(player, CanLabel.ofSeries(SERIES), "tacz:ak47"));
        TaczSpray.LOG.info("[selftest] missing series: {}", sprayWith(player, CanLabel.ofSeries("no_such_series"),
                "tacz:ak47"));
        TaczSpray.LOG.info("[selftest] finish the gun lacks: {}", sprayWith(player, CanLabel.ofLook("gold"),
                "tacz:m4a1"));
        // the mod's own painted finishes: a can for one on its gun, and on a gun it was not painted for
        for (ShippedPaintings.Entry painted : Paintings.shipped().entries()) {
            String other = painted.gun().equals("tacz:m4a1") ? "tacz:ak47" : "tacz:m4a1";
            TaczSpray.LOG.info("[selftest] painted finish of ours, {} on {}: {}; on {}: {}", painted.look(),
                    painted.gun(), sprayWith(player, CanLabel.ofLook(painted.look()), painted.gun()), other,
                    sprayWith(player, CanLabel.ofLook(painted.look()), other));
        }
        ItemStack damaged = new ItemStack(ModItems.SPRAY_CAN.get());
        // as a 1.20.1 world brings one: under the old tag name in custom_data
        CustomData.update(DataComponents.CUSTOM_DATA, damaged, t -> t.putString("TaczSprayCan", "not a label"));
        TaczSpray.LOG.info("[selftest] damaged label: {}", sprayWith(player, damaged, "tacz:ak47"));
        TaczSpray.LOG.info("[selftest] one-finish can: {}", sprayWith(player, CanLabel.ofLook("gold"), "tacz:ak47"));
        player.setGameMode(mode);
        player.getInventory().clearContent();
        player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(4),
                "taczspray give " + player.getGameProfile().getName() + " series " + SERIES + " 20");
        int given = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.is(ModItems.SPRAY_CAN.get()) && CanLabel.of(s).map(l -> SERIES.equals(l.series())).orElse(false)) {
                given += s.getCount();
            }
        }
        TaczSpray.LOG.info("[selftest] /taczspray give ... 20: {} labelled cans in the inventory (expect 20)", given);
        CHECKS.check("give 20", given == 20, given);
    }

    /**
     * The server owner's files, which the self-test script writes: settings.toml (spray cans not craftable, only the
     * two least worn bands), finishes/ (one kept out of plain cans, one broken). Ends holding an AK-47 sprayed with
     * a can of the owner's finish.
     */
    private static void owner(ServerPlayer player) {
        var recipes = player.server.getRecipeManager();
        TaczSpray.LOG.info("[selftest] recipes: spray can {}, paint remover {} (expect false, true)",
                recipes.byKey(TaczSpray.id("spray_can")).isPresent(),
                recipes.byKey(TaczSpray.id("paint_remover")).isPresent());
        CHECKS.check("server recipes", !recipes.byKey(TaczSpray.id("spray_can")).isPresent() && recipes.byKey(TaczSpray.id("paint_remover")).isPresent(), "spray can off, remover on");
        // the world's mode (selftest.sh WORLD_MODE= sets the world's file first; none: the file is written now)
        Mode expected = Mode.parse(System.getProperty("taczspray.selftest.mode", "spray")).orElse(Mode.SPRAY);
        Path modeFile = player.server.getWorldPath(LevelResource.ROOT).resolve(TaczSpray.MOD_ID).resolve(ModeFile.NAME);
        CHECKS.check("world mode", WorldMode.current() == expected && Files.isRegularFile(modeFile),
                WorldMode.current() + ", " + modeFile + " there " + Files.isRegularFile(modeFile));
        boolean caseRecipe = recipes.byKey(TaczSpray.id("spray_case")).isPresent();
        CHECKS.check("spray can case recipe by mode", caseRecipe == (expected == Mode.SPRAY),
                "case recipe " + caseRecipe + " in " + expected.key() + " mode");
        TaczSpray.LOG.info("[selftest] custom finishes loaded: {}", FinishTables.custom().keySet());
        FinishOffer.Plain plain = FinishTables.plain();
        int kept = 0;
        double worst = 0;
        for (int i = 0; i < 500; i++) {
            Finish f = FinishTables.current().roll("tacz:ak47", plain.pool(), player.getRandom()::nextDouble)
                    .orElseThrow();
            kept += f.look().equals(KEPT) ? 1 : 0;
            worst = Math.max(worst, f.wear());
        }
        TaczSpray.LOG.info("[selftest] 500 plain cans: {} gave {} (expect 0); most worn {} (expect under 0.15)", kept,
                KEPT, worst);
        CHECKS.check("plain cans by the owner settings", kept == 0 && worst < 0.15, "kept " + kept + ", most worn " + worst);
        GameType mode = player.gameMode.getGameModeForPlayer();
        player.setGameMode(GameType.SURVIVAL);
        TaczSpray.LOG.info("[selftest] custom finish can: {}", sprayWith(player, CanLabel.ofLook(CUSTOM), "tacz:ak47"));
        player.setGameMode(mode);
        ItemStack gun = player.getOffhandItem().copy();
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        player.getInventory().setItem(0, gun);
        player.getInventory().selected = 0;
    }

    private static String sprayWith(ServerPlayer player, CanLabel label, String gunId) {
        ItemStack can = new ItemStack(ModItems.SPRAY_CAN.get());
        label.writeTo(can);
        return sprayWith(player, can, gunId);
    }

    /** One spray with this can on a fresh gun: what the gun got, and whether the can was used up. */
    private static String sprayWith(ServerPlayer player, ItemStack can, String gunId) {
        player.setItemInHand(InteractionHand.MAIN_HAND, can);
        player.setItemInHand(InteractionHand.OFF_HAND, gun(gunId));
        can.getItem().finishUsingItem(can, player.level(), player);
        Finish f = FinishTag.of(player.getOffhandItem());
        return (f == null ? "nothing" : f.look() + " (" + f.id() + ")") + ", can " + (can.isEmpty() ? "used up" : "kept");
    }

    private static void setUp(ServerPlayer player) {
        legacy(player);
        // the test world is reused: clear the guns earlier runs left, and see in the dark
        player.serverLevel().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(32))
                .forEach(ItemEntity::discard);
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 20 * 60, 0, false, false));
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        String gunId = System.getProperty("taczspray.selftest.gun", "tacz:ak47");
        player.getInventory().setItem(0, new ItemStack(ModItems.SPRAY_CAN.get(), 2));
        player.getInventory().selected = 0;
        player.setItemInHand(InteractionHand.OFF_HAND, gun(gunId));
        Vec3 look = player.getLookAngle().multiply(1, 0, 1).normalize();
        for (int i = 0; i < 2; i++) {
            ItemStack lying = gun(gunId);
            FinishTables.current().roll(gunId, player.getRandom()::nextDouble).ifPresent(f -> FinishTag.write(f, lying));
            double side = i == 0 ? 0.5 : -0.5;
            drop(player, lying, look.scale(1.2).add(look.z * side, 0, -look.x * side));
        }
        TaczSpray.LOG.info("[selftest] set up with {} finishes loaded", FinishTables.current().size());
    }

    /**
     * The test world is a fresh copy of the 1.20.1 one, upgraded as it opens: before anything here touches the
     * inventory, what came over from 1.20.1 must still read, from {@code custom_data}; writing it again moves it into
     * the component.
     */
    private static void legacy(ServerPlayer player) {
        int oldGuns = 0;
        int gunsRead = 0;
        int labelled = 0;
        int labelsRead = 0;
        int labelsLeftOld = 0;
        ItemStack someCan = ItemStack.EMPTY;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            if (data != null && data.contains(ItemData.FINISH.legacyKey())) {
                oldGuns++;
                gunsRead += FinishTag.of(stack) != null ? 1 : 0;
            }
            if (ItemData.CAN.present(stack)) {
                labelled++;
                labelsRead += CanLabel.of(stack).isPresent() ? 1 : 0;
                labelsLeftOld += data != null && data.contains(ItemData.CAN.legacyKey()) ? 1 : 0;
                someCan = stack;
            }
        }
        // the cans sat in the inventory for a few ticks already: their labels have moved into the component
        TaczSpray.LOG.info("[selftest] from the 1.20.1 world: painted guns {}, read {} (expect 1, 1); labelled cans {}, "
                + "read {}, label still in custom_data {} (expect 3, 3, 0)", oldGuns, gunsRead, labelled, labelsRead,
                labelsLeftOld);
        CHECKS.check("the 1.20.1 world's guns and cans read", oldGuns == 1 && gunsRead == 1 && labelled == 3
                && labelsRead == 3 && labelsLeftOld == 0, oldGuns + ", " + gunsRead + "; " + labelled + ", " + labelsRead
                + ", " + labelsLeftOld);
        if (!someCan.isEmpty()) {
            CompoundTag handedOut = ItemData.CAN.get(someCan);
            String before = String.valueOf(ItemData.CAN.get(someCan));
            handedOut.putString("look", "changed_by_a_caller");
            boolean alone = before.equals(String.valueOf(ItemData.CAN.get(someCan)));
            TaczSpray.LOG.info("[selftest] changing a label handed out leaves the can alone: {} (expect true)", alone);
            CHECKS.check("a label handed out is a copy", alone, alone);
        }
        ItemStack gun = player.getOffhandItem().copy();
        Finish f = FinishTag.of(gun);
        if (f != null && !gun.has(ItemData.FINISH.type().get())) {
            FinishTag.write(f, gun);
            CustomData after = gun.get(DataComponents.CUSTOM_DATA);
            TaczSpray.LOG.info("[selftest] old finish written again: in the component {}, left in custom_data {} "
                    + "(expect true, false)", f.equals(FinishTag.of(gun)) && gun.has(ItemData.FINISH.type().get()),
                    after != null && after.contains(ItemData.FINISH.legacyKey()));
            CHECKS.check("an old finish written again moves into the component",
                    f.equals(FinishTag.of(gun)) && gun.has(ItemData.FINISH.type().get())
                            && !(after != null && after.contains(ItemData.FINISH.legacyKey())), f);
        } else {
            TaczSpray.LOG.info("[selftest] old finish written again: no old finish in the off hand ({})", f);
        }
    }

    /** How worn the gun is that wear is turned off for: more than the finish it has can start at. */
    private static final double WORN = 0.62;
    private WearSwitch wearSwitch;
    /** {@link WearBar#drawn} and {@link Meter#frames} as what is now looked at came up ({@link #watch}). */
    private int bars;
    private long framesBefore;
    /** How many more ticks {@link #noFrameYet} waits. */
    private int patience;
    /** {@link SwapLog#written} before the gun was handed back. */
    private long changes;

    /**
     * A finish of the script's own that starts above 0, on a gun the installed TaCZ has: that it is drawn at its least
     * wear is then not the same as at none.
     */
    private static io.github.ryukadev.taczspray.FinishTable.Entry startsWorn() {
        return FinishTables.current().entries().stream()
                .filter(e -> e.wearMin() > 0 && e.wearMin() < WORN && DevGuns.exists(e.gun())).findFirst().orElse(null);
    }

    private static void holdWornGun(Minecraft mc, int wearNo) {
        mc.setScreen(null);
        mc.player.getInventory().selected = 0;
        onServer(mc, player -> {
            var e = startsWorn();
            ItemStack gun = gun(e == null ? "tacz:ak47" : e.gun());
            if (e != null) {
                FinishTag.write(new Finish(e.id(), e.look(), e.grade(), Finish.band(WORN, Finish.defaultBandUppers()),
                        WORN, 7, wearNo), gun);
            }
            player.getInventory().setItem(0, gun);
            player.getInventory().selected = 0;
        });
    }

    /** What the client draws and tells of that gun, and what it and the server have stored on it. */
    private static void worn(Minecraft mc, boolean shown) {
        String when = shown ? "wear shown" : "wear not shown";
        ItemStack held = mc.player.getMainHandItem();
        Finish on = FinishTag.of(held);
        var e = startsWorn();
        CHECKS.check(when + ": a gun with a finish that starts above 0 is held", e != null && on != null, on);
        if (e == null || on == null) {
            return;
        }
        Finish drawn = FinishTextures.finishOf(held, io.github.ryukadev.taczspray.client.Holder.own(mc.player.getUUID()));
        CHECKS.check(when + ": the wear it is drawn at", drawn != null && drawn.wear() == (shown ? WORN : e.wearMin()),
                drawn);
        String wear = FinishText.wear(WORN);
        String band = FinishText.band(on.band()).getString();
        java.util.List<String> lines = held.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player,
                TooltipFlag.NORMAL).stream().map(Component::getString).toList();
        CHECKS.check(when + ": in the tooltip", lines.contains(band + " " + wear) == shown
                && lines.stream().anyMatch(l -> l.contains(wear)) == shown, lines.stream().limit(4).toList());
        CHECKS.check(when + ": in the chat line", RevealScreen.resultLine(on).getString().contains(wear) == shown,
                RevealScreen.resultLine(on).getString());
        String line = RevealScreen.summary(on).getString();
        CHECKS.check(when + ": in the case screen's line", line.contains(band) == shown && line.contains(wear) == shown,
                line);
        CHECKS.check(when + ": in the reveal's text", RevealScreen.worn(on).equals(shown ? band + " " + wear : ""),
                RevealScreen.worn(on));
        CHECKS.check(when + ": the wear the client has stored", on.wear() == WORN, on.wear());
        onServer(mc, player -> {
            Finish stored = FinishTag.of(player.getMainHandItem());
            CHECKS.check(when + ": the wear the server has stored", stored != null && stored.wear() == WORN, stored);
        });
    }

    /** A tooltip or screen came up, or shows another thing: what is drawn from here on is its. */
    private void watch() {
        bars = WearBar.drawn();
        framesBefore = Meter.RENDER.frames();
        patience = 100;
    }

    /**
     * Stays on this step while no frame was drawn since {@link #watch}, up to a point: after a stall several ticks come
     * between two frames.
     */
    private boolean noFrameYet() {
        if (Meter.RENDER.frames() > framesBefore || patience-- <= 0) {
            return false;
        }
        ticks--;
        return true;
    }

    /** Whether a wear bar was drawn since {@link #watch}; {@code open}: what it is about is still there. */
    private void wearBar(String where, boolean expected, boolean open) {
        int drawn = WearBar.drawn() - bars;
        long frames = Meter.RENDER.frames() - framesBefore;
        CHECKS.check((expected ? "wear shown" : "wear not shown") + ": the wear bar in " + where,
                open && frames > 0 && drawn > 0 == expected,
                "drawn " + drawn + " times in " + frames + " frames, open " + open);
    }

    private static int rounds(ItemStack gun) {
        IGun of = IGun.getIGunOrNull(gun);
        return of == null ? -1 : of.getCurrentAmmoCount(gun);
    }

    /** Stays on this step until the client has been told, or it was not in time. */
    private void awaitWearSwitch(Minecraft mc) {
        WearSwitch.State state = wearSwitch.tick(mc);
        if (state == WearSwitch.State.WAITING) {
            ticks--;
            return;
        }
        CHECKS.check("the wear setting taken up by /reload", state == WearSwitch.State.DONE, ClientCatalog.wear());
    }

    private static void onServer(Minecraft mc, Consumer<ServerPlayer> work) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            TaczSpray.LOG.error("[selftest] needs a singleplayer world");
            return;
        }
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                work.accept(player);
            }
        });
    }

    /** A screen with nothing on it but this item's tooltip. */
    private static void showTooltip(Minecraft mc, ItemStack stack) {
        mc.setScreen(new Screen(Component.empty()) {
            @Override
            public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                renderBackground(g, mouseX, mouseY, partialTick);
                g.renderTooltip(font, stack, 4, 20);
            }
        });
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, "taczspray-selftest-" + name + ".png", mc.getMainRenderTarget(), c -> {});
    }

    private static ItemStack gun(String gunId) {
        return DevGuns.make(gunId);
    }

    private static void drop(ServerPlayer player, ItemStack stack, Vec3 offset) {
        ItemEntity item = new ItemEntity(player.level(), player.getX() + offset.x, player.getY() + 0.2,
                player.getZ() + offset.z, stack, 0, 0, 0);
        item.setNeverPickUp();
        item.setUnlimitedLifetime();
        player.level().addFreshEntity(item);
    }
}
