package io.github.ryukadev.taczspray.dev;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.ryukadev.taczspray.Checks;
import io.github.ryukadev.taczspray.Finish;
import io.github.ryukadev.taczspray.FinishTables;
import io.github.ryukadev.taczspray.FinishTag;
import io.github.ryukadev.taczspray.PlayerSettings;
import io.github.ryukadev.taczspray.TaczSpray;
import io.github.ryukadev.taczspray.client.DisplayAdmission;
import io.github.ryukadev.taczspray.client.GunTextures;
import io.github.ryukadev.taczspray.client.HeldGuns;
import io.github.ryukadev.taczspray.client.Holder;
import io.github.ryukadev.taczspray.client.perf.SwapLog;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Development check, off unless the game is started with {@code -Dtaczspray.dev.holderProbe=scene} or {@code =limit}
 * ({@code selftest.sh <version> holders}, {@code holders-limit}): nothing is registered otherwise. For whom each gun
 * is drawn, in a singleplayer world in spray mode, every gun painted.
 *
 * <p>{@code scene}: guns in the player's own hands and on its back (the hotbar's first slot, the second selected the
 * normal way), in a zombie's hands, an armour stand's, a client-only player's (hands and back), one on the ground,
 * one in an item frame, and a gun drawn inside another gun's drawing; seen from behind, from the front and in first
 * person. Whom each gun drawn is really on is found by the probe itself, by looking the very stack drawn up in the
 * scene (inventories, equipment, the item on the ground, in the frame), never from what the mod worked out; every
 * drawing is counted by (that owner and where on it, the way TaCZ was asked to draw it, whether the mod seated it on
 * that same thing and slot, hands, whose choice it took: the owner's or another's, whether it had a finish, within
 * the limit of guns on others, what TaCZ 1.2.0's cached-mesh path was left to do, whose texture it was given), and
 * judged against what each must be. Run with a limit above the guns on others ({@code painted_held_guns}), so that
 * all of them are drawn with their paint. ({@code mesh=KEPT} is also written for a gun TaCZ then turns away from its
 * cached meshes by itself, in its own previews and where it cannot use them: drawn the regular way all the same.)
 *
 * <p>{@code limit}: eight client-only players in a row, each a painted gun in the hand, with the player's limit low
 * (4): no more than the limit and a quarter are drawn with their paint in any frame, those not admitted are never
 * painted, and which ones are does not change from frame to frame while nobody moves, although every few ticks each
 * is handed a new stack of the same gun, as on firing (which is no change of gun for the meter either).
 *
 * <p>Both: no texture of this mod's was given while the cached-mesh path had a gun ({@link GunTextures#meshLeaks}, a
 * guard against regressions). Lines start
 * {@code [holders]}, verdicts {@code [check]}; then the game quits. Not part of the mod's behaviour.
 */
public final class HolderProbe {
    public static final String PROPERTY = "taczspray.dev.holderProbe";
    private static final int SETUP = 60;
    private static final int FAKES = SETUP + 20;
    /** Regions and textures are worked out meanwhile. */
    private static final int FIRST_PHASE = SETUP + 140;
    private static final int SPAN = 100;
    /** Drawings counted in the last this many ticks of a phase. */
    private static final int COUNTED = 60;
    private static final String[] SCENE_PHASES = {"third_back", "third_front", "first"};
    private static final String[] LIMIT_PHASES = {"first"};
    private static final String[] GUNS = {"tacz:ak47", "tacz:m4a1", "tacz:glock_17", "tacz:hk_mp5a5", "tacz:m870",
            "tacz:deagle", "tacz:ai_awp", "tacz:p90", "tacz:scar_l"};
    private static final int LIMIT_PLAYERS = 8;
    /** In place of an entity's number, for a gun on none of the client-only players: their own may be negative. */
    private static final int NOBODY = Integer.MIN_VALUE;
    /** Limit run: every this many ticks each client-only player is handed a new stack of the same gun. */
    private static final int REFIRE = 7;

    private final boolean limit;
    private final String[] phases;
    private final Checks checks = new Checks(TaczSpray.LOG::info);
    private final Map<String, Integer> counts = new TreeMap<>();
    private final ArrayDeque<Draw> draws = new ArrayDeque<>();
    private final List<RemotePlayer> fakes = new ArrayList<>();
    private int ticks = -1;
    private int phase = -1;
    private boolean counting;
    private boolean nesting;
    private int nestedThisFrame;
    private ItemStack nestedGun = ItemStack.EMPTY;
    /** Limit run: the fake players admitted this frame and last, and how often that changed. */
    private Set<Integer> admittedNow = new HashSet<>();
    private Set<Integer> admittedLast;
    /** Whether the frame now ending was counted from its start (the first counted frame began with nothing noted). */
    private boolean admittedWhole;
    private int changes;
    private int mostAdmitted;
    private int paintedBeyond;
    private int refired;

    private record Draw(String key, int fake) {
    }

    private HolderProbe(boolean limit) {
        this.limit = limit;
        this.phases = limit ? LIMIT_PHASES : SCENE_PHASES;
    }

    public static boolean enabled() {
        return System.getProperty(PROPERTY) != null;
    }

    public static void start() {
        HolderProbe probe = new HolderProbe("limit".equals(System.getProperty(PROPERTY)));
        CleanHud.start();
        MinecraftForge.EVENT_BUS.addListener(probe::tick);
        MinecraftForge.EVENT_BUS.addListener(probe::frame);
        GunTextures.watch(probe.new Watcher());
    }

    /** Whom a drawn stack is really on, found in the scene by identity, and where on it; null entity for none. */
    private record Owner(String kind, @Nullable Entity entity, String slot) {
    }

    /** The very stack looked up in the scene: never what the mod worked out. */
    private Owner owner(ItemStack gun) {
        Minecraft mc = Minecraft.getInstance();
        if (nesting) {
            return new Owner("nested", null, "-");
        }
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof Player p) {
                Inventory inv = p.getInventory();
                for (int i = 0; i < inv.items.size(); i++) {
                    if (inv.items.get(i) == gun) {
                        return new Owner(kind(p), p, i == inv.selected ? "main" : i < 9 ? "hotbar" + i : "inventory");
                    }
                }
                for (int i = 0; i < inv.offhand.size(); i++) {
                    if (inv.offhand.get(i) == gun) {
                        return new Owner(kind(p), p, "off");
                    }
                }
                for (int i = 0; i < inv.armor.size(); i++) {
                    if (inv.armor.get(i) == gun) {
                        return new Owner(kind(p), p, "armor" + i);
                    }
                }
            } else if (e instanceof LivingEntity l) {
                for (EquipmentSlot slot : EquipmentSlot.values()) {
                    if (l.getItemBySlot(slot) == gun) {
                        return new Owner(kind(l), l, slot == EquipmentSlot.MAINHAND ? "main"
                                : slot == EquipmentSlot.OFFHAND ? "off" : "armor" + slot.getIndex());
                    }
                }
            } else if (e instanceof ItemEntity item && item.getItem() == gun) {
                return new Owner("ground", item, "-");
            } else if (e instanceof ItemFrame frame && frame.getItem() == gun) {
                return new Owner("item_frame", frame, "-");
            }
        }
        return new Owner("none", null, "-");
    }

    private final class Watcher implements GunTextures.Watch {
        @Override
        public void entered(ItemStack gun, Holder holder, @Nullable Finish finish, boolean firstPerson) {
            Owner owner = owner(gun);
            LivingEntity on = HeldGuns.seatOn();
            ItemDisplayContext context = firstPerson ? null : HeldGuns.seatContext();
            // where the mod seated it, beside where it really is
            String seat = firstPerson ? "-" : on == null ? "nobody" : on != owner.entity() ? "other:" + kind(on)
                    : HeldGuns.slotName(HeldGuns.seatSlot()).equals(owner.slot()) ? "same"
                    : "slot:" + HeldGuns.slotName(HeldGuns.seatSlot());
            UUID chooser = holder.chooser();
            String chose = chooser == null ? "n" : owner.entity() instanceof Player p && chooser.equals(p.getUUID())
                    ? "owner" : "other";
            String key = "owner=" + (firstPerson ? "first_person" : owner.kind()) + " slot=" + owner.slot() + " ctx="
                    + (context == null ? "-" : context) + " seat=" + seat + " hands=" + holder.hands() + " chooser="
                    + chose;
            int fake = owner.entity() instanceof RemotePlayer && !firstPerson ? owner.entity().getId() : NOBODY;
            draws.push(new Draw(key, fake));
            if (!limit && !nesting && counting && nestedThisFrame == 0 && owner.entity() instanceof RemotePlayer
                    && !firstPerson && !nestedGun.isEmpty()) {
                drawNested();
            }
        }

        @Override
        public void exited(boolean finish, boolean beyondLimit, GunTextures.Mesh mesh, int ours, int own) {
            Draw d = draws.poll();
            if (d == null || !counting) {
                return;
            }
            String key = d.key() + " finish=" + (finish ? "y" : "n") + " limit=" + (beyondLimit ? "out" : "in")
                    + " mesh=" + mesh + " tex=" + (ours > 0 ? "ours" : own > 0 ? "own" : "none");
            counts.merge(key, 1, Integer::sum);
            if (limit && d.fake() != NOBODY && finish) {
                if (!beyondLimit) {
                    admittedNow.add(d.fake());
                } else if (ours > 0) {
                    paintedBeyond++;
                }
            }
        }
    }

    /** Draws a gun inside the drawing of another (as an item inside a gun is), out of sight. */
    private void drawNested() {
        Minecraft mc = Minecraft.getInstance();
        nesting = true;
        nestedThisFrame++;
        try {
            PoseStack pose = new PoseStack();
            pose.scale(0, 0, 0);
            mc.getItemRenderer().renderStatic(nestedGun, ItemDisplayContext.FIXED, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, pose, mc.renderBuffers().bufferSource(), mc.level, 0);
        } finally {
            nesting = false;
        }
    }

    private void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        nestedThisFrame = 0;
        if (limit && counting) {
            if (admittedWhole) {
                mostAdmitted = Math.max(mostAdmitted, admittedNow.size());
                if (admittedLast != null && !admittedLast.equals(admittedNow)) {
                    changes++;
                }
                admittedLast = admittedNow;
            }
            admittedNow = new HashSet<>();
            admittedWhole = true;
        } else {
            admittedNow.clear();
            admittedLast = null;
            admittedWhole = false;
        }
    }

    private void tick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.player == null || mc.level == null) {
            return;
        }
        ticks++;
        if (ticks == SETUP) {
            CleanHud.hide(true);
            Random random = new Random(3);
            nestedGun = painted("tacz:glock_17", random);
            onServer(mc, limit ? this::setUpLimit : this::setUp);
            if (!limit) {
                // the second hotbar slot in the hand, chosen as the player would: the first is then on the back
                mc.player.getInventory().selected = 1;
                mc.getConnection().send(new ServerboundSetCarriedItemPacket(1));
            }
            return;
        }
        if (ticks == FAKES) {
            spawnFakes(mc);
            return;
        }
        int at = ticks - FIRST_PHASE;
        if (at < 0) {
            return;
        }
        int p = at / SPAN;
        int in = at % SPAN;
        if (p < phases.length) {
            if (in == 0) {
                phase = p;
                mc.options.setCameraType(switch (phases[p]) {
                    case "third_back" -> CameraType.THIRD_PERSON_BACK;
                    case "third_front" -> CameraType.THIRD_PERSON_FRONT;
                    default -> CameraType.FIRST_PERSON;
                });
            }
            counting = in >= SPAN - COUNTED;
            if (!counting) {
                admittedLast = null;
            }
            if (limit && in % REFIRE == 0) {
                // as on firing: the server hands back a new stack of the same gun
                for (RemotePlayer fake : fakes) {
                    fake.getInventory().setItem(0, fake.getInventory().getItem(0).copy());
                }
                refired++;
            }
            return;
        }
        if (in == 0 && p == phases.length) {
            counting = false;
            GunTextures.watch(null);
            judge(mc);
            mc.stop();
        }
    }

    private void judge(Minecraft mc) {
        counts.forEach((k, n) -> TaczSpray.LOG.info("[holders] {} x{}", k, n));
        TaczSpray.LOG.info("[holders] frames that began with something left being drawn: {}",
                HeldGuns.leftAtFrameStart());
        // a guard against a change to how textures are given: by how they are given now it cannot count, and it
        // does not look at what TaCZ's meshes really hold
        checks.check("no texture of the mod's given while TaCZ's cached-mesh path has a gun", GunTextures.meshLeaks()
                == 0, GunTextures.meshLeaks() + " times");
        if (limit) {
            int most = PlayerSettings.paintedHeldGuns();
            int reach = DisplayAdmission.reach(most);
            checks.check("guns on others drawn with their paint are within the limit", mostAdmitted <= reach
                    && mostAdmitted >= Math.min(most, LIMIT_PLAYERS), "at most " + mostAdmitted + " in a frame, limit "
                    + most + ", reach " + reach);
            checks.check("which guns on others are painted does not change while nobody moves", changes == 0,
                    changes + " changes");
            checks.check("a gun beyond the limit is never painted", paintedBeyond == 0, paintedBeyond + " drawings");
            checks.check("a new stack of the same gun is no change of gun on others", refired > 0
                    && SwapLog.OTHERS.written() == 0, SwapLog.OTHERS.written() + " recorded over " + refired
                    + " new stacks each");
        } else {
            judgeScene();
        }
        checks.summary();
    }

    private void judgeScene() {
        List<String> wrong = new ArrayList<>();
        Set<String> owners = new HashSet<>();
        Set<String> paintedSeen = new HashSet<>();
        Set<String> paintedWanted = new HashSet<>();
        int beyond = 0;
        for (String k : counts.keySet()) {
            String owner = field(k, "owner");
            String ctx = field(k, "ctx");
            String seat = field(k, "seat");
            String hands = field(k, "hands");
            String chooser = field(k, "chooser");
            boolean firstPerson = "first_person".equals(owner);
            // TaCZ draws nothing of the model in these, and the mod works nobody out for them
            boolean drawsModel = firstPerson || !(ctx.equals("THIRD_PERSON_LEFT_HAND") || ctx.equals("GUI")
                    || ctx.startsWith("FIRST_PERSON"));
            boolean living = switch (owner) {
                case "self", "remote_player", "zombie", "armor_stand" -> true;
                default -> false;
            };
            String mustSeat;
            String mustHands;
            String mustChooser;
            if (firstPerson) {
                mustSeat = "-";
                mustHands = "OWN";
                mustChooser = "owner";
            } else if (!drawsModel || !living) {
                mustSeat = "nobody";
                mustHands = "NONE";
                mustChooser = "n";
            } else {
                mustSeat = "same";
                mustHands = "self".equals(owner) ? "OWN" : "OTHER";
                mustChooser = "self".equals(owner) || "remote_player".equals(owner) ? "owner" : "n";
            }
            if (!mustSeat.equals(seat) || !mustHands.equals(hands) || !mustChooser.equals(chooser)) {
                wrong.add(k + " (must be seat=" + mustSeat + " hands=" + mustHands + " chooser=" + mustChooser + ")");
            }
            if (drawsModel) {
                owners.add(owner);
            }
            if ("out".equals(field(k, "limit"))) {
                beyond++;
            }
            if ("y".equals(field(k, "finish")) && drawsModel && !"nested".equals(owner)) {
                String group = owner + " " + field(k, "slot") + " " + ctx;
                paintedWanted.add(group);
                if ("ours".equals(field(k, "tex"))) {
                    paintedSeen.add(group);
                }
            }
        }
        checks.check("each gun is drawn for whom it is really on", wrong.isEmpty(), wrong.isEmpty() ? counts.size()
                + " kinds of drawing" : String.join("; ", wrong));
        for (String t : new String[]{"self", "first_person", "zombie", "armor_stand", "remote_player", "nested",
                "ground", "item_frame"}) {
            checks.check("drawn: " + t, owners.contains(t), owners);
        }
        checks.check("the player's own back (first hotbar slot) is drawn",
                counts.keySet().stream().anyMatch(k -> "self".equals(field(k, "owner"))
                        && "hotbar0".equals(field(k, "slot"))), "TaCZ skips the selected slot only");
        checks.check("no gun beyond the limit (run with one above the guns on others)", beyond == 0,
                beyond + " kinds of drawing");
        Set<String> missing = new HashSet<>(paintedWanted);
        missing.removeAll(paintedSeen);
        checks.check("every painted gun drawn is drawn with its paint", missing.isEmpty(), missing.isEmpty()
                ? paintedSeen.size() + " places" : "never painted: " + missing);
    }

    private static String field(String key, String name) {
        for (String part : key.split(" ")) {
            if (part.startsWith(name + "=")) {
                return part.substring(name.length() + 1);
            }
        }
        return "";
    }

    private static String kind(LivingEntity on) {
        if (on == Minecraft.getInstance().player) {
            return "self";
        }
        if (on instanceof RemotePlayer) {
            return "remote_player";
        }
        return EntityType.getKey(on.getType()).getPath();
    }

    private static ItemStack painted(String id, Random random) {
        if (!DevGuns.exists(id)) {
            id = "tacz:ak47";
        }
        ItemStack stack = DevGuns.make(id);
        FinishTables.current().roll(id, random::nextDouble).ifPresent(f -> FinishTag.write(f, stack));
        return stack;
    }

    /** Facing south; the others a few blocks ahead, facing the player. */
    private void setUp(ServerPlayer player) {
        Random random = new Random(7);
        ServerLevel level = player.serverLevel();
        level.setDayTime(6000);
        BlockPos at = player.blockPosition();
        player.connection.teleport(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        player.getInventory().clearContent();
        for (int i = 0; i < 9; i++) {
            player.getInventory().setItem(i, painted(GUNS[i], random));
        }
        player.setItemSlot(EquipmentSlot.OFFHAND, painted("tacz:glock_17", random));
        Mob zombie = EntityType.ZOMBIE.create(level);
        place(zombie, at, -1.5, 4);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, painted("tacz:m4a1", random));
        zombie.setItemSlot(EquipmentSlot.OFFHAND, painted("tacz:glock_17", random));
        zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        zombie.setNoAi(true);
        zombie.setPersistenceRequired();
        level.addFreshEntity(zombie);
        ArmorStand stand = EntityType.ARMOR_STAND.create(level);
        place(stand, at, 0, 5.5);
        CompoundTag arms = new CompoundTag();
        stand.addAdditionalSaveData(arms);
        arms.putBoolean("ShowArms", true);
        stand.readAdditionalSaveData(arms);
        stand.setItemSlot(EquipmentSlot.MAINHAND, painted("tacz:ak47", random));
        stand.setItemSlot(EquipmentSlot.OFFHAND, painted("tacz:deagle", random));
        level.addFreshEntity(stand);
        ItemEntity ground = new ItemEntity(level, at.getX() + 2.5, at.getY() + 0.2, at.getZ() + 3.5,
                painted("tacz:p90", random));
        ground.setNeverPickUp();
        ground.setUnlimitedLifetime();
        ground.setDeltaMovement(0, 0, 0);
        level.addFreshEntity(ground);
        BlockPos wall = at.offset(-3, 1, 6);
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        ItemFrame frame = new ItemFrame(level, wall.north(), Direction.NORTH);
        frame.setItem(painted("tacz:m870", random), false);
        level.addFreshEntity(frame);
        TaczSpray.LOG.info("[holders] scene set up at {}", at);
    }

    /** Facing south, nothing in hand; the client-only players come later. */
    private void setUpLimit(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        level.setDayTime(6000);
        BlockPos at = player.blockPosition();
        player.connection.teleport(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        player.getInventory().clearContent();
        TaczSpray.LOG.info("[holders] limit: {} players, limit {}", LIMIT_PLAYERS, PlayerSettings.paintedHeldGuns());
    }

    private static void place(Entity e, BlockPos at, double dx, double dz) {
        e.moveTo(at.getX() + 0.5 + dx, at.getY(), at.getZ() + 0.5 + dz, 180f, 0f);
        e.setYHeadRot(180f);
        if (e instanceof LivingEntity living) {
            living.setYBodyRot(180f);
        }
    }

    /** Players only this client knows, holding guns, ahead of the player. */
    private void spawnFakes(Minecraft mc) {
        Random random = new Random(11);
        BlockPos at = mc.player.blockPosition();
        int n = limit ? LIMIT_PLAYERS : 1;
        for (int k = 0; k < n; k++) {
            RemotePlayer fake = new RemotePlayer(mc.level, new GameProfile(
                    UUID.nameUUIDFromBytes(("holders" + k).getBytes()), "Holders" + k));
            double dx = limit ? -5.25 + 1.5 * k : 3;
            double dz = limit ? 5 + 0.75 * k : 4.5;
            fake.moveTo(at.getX() + 0.5 + dx, at.getY(), at.getZ() + 0.5 + dz, 180f, 0f);
            fake.setYHeadRot(180f);
            fake.setYBodyRot(180f);
            if (limit) {
                fake.getInventory().setItem(0, painted(GUNS[k % GUNS.length], random));
                fake.getInventory().selected = 0;
            } else {
                for (int i = 0; i < 9; i++) {
                    fake.getInventory().setItem(i, painted(GUNS[(i + 3) % 9], random));
                }
                fake.getInventory().selected = 1;
                fake.setItemSlot(EquipmentSlot.OFFHAND, painted("tacz:deagle", random));
            }
            try {
                mc.level.addPlayer(-4242 - k, fake);
                fakes.add(fake);
            } catch (RuntimeException e) {
                checks.check("a client-only player is added", false, e);
            }
        }
        TaczSpray.LOG.info("[holders] {} client-only players added", fakes.size());
    }

    private static void onServer(Minecraft mc, Consumer<ServerPlayer> work) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            TaczSpray.LOG.error("[holders] needs a singleplayer world");
            return;
        }
        UUID uuid = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                work.accept(player);
            }
        });
    }
}
