package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;
import io.github.ryukadev.taczspray.client.SkinTexels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a gun of another gun pack comes to be painted: as an override says, as its bones tell, whole, or not. */
class PackRegionsTest {
    /** A gun whose bones say what they are: the body and stock are its shell. */
    private static final String NAMED = PackGuns.model("root - 0", "body root 20", "stock root 10", "barrel root 12",
            "front_sight barrel 2", "magazine root 6", "bullet_in_mag magazine 3", "lefthand_pos root 0");
    /** One whose bones say nothing. */
    private static final String UNNAMED = PackGuns.model("group root2 0", "root2 - 0", "group2 group 20",
            "bone3 group 12");
    private final List<String> said = new ArrayList<>();

    private static OverrideFile.Gun override(String entry) {
        OverrideFile.Gun gun = OverrideFile.read(("{\"pack:m4\": " + entry + "}").getBytes(StandardCharsets.UTF_8),
                "mine.json", why -> {
                    throw new AssertionError(why);
                }).get("pack:m4");
        assertNotNull(gun);
        return gun;
    }

    private PackRegions.Chosen choose(String model, String entry, GunSpec.Cover cover) {
        said.clear();
        JsonObject g = PackGuns.read(PackGuns.gun("m4", model), "m4").files().geometry();
        return PackRegions.choose(g, entry == null ? null : override(entry), cover, said::add, RegionWork.unpaused());
    }

    private static List<String> painted(String model, PackRegions.Chosen c) {
        JsonObject g = PackGuns.read(PackGuns.gun("m4", model), "m4").files().geometry();
        return new ArrayList<>(new TreeSet<>(GunSpec.paintedBones(g, c.region())));
    }

    @Test
    void theShellIsToldFromTheBonesNames() {
        PackRegions.Chosen c = choose(NAMED, null, GunSpec.Cover.SHELL);
        assertEquals(PackRegions.By.GUESS, c.by());
        assertEquals(List.of("barrel", "magazine"), c.region().exclude(), "not what is under them besides");
        assertEquals(List.of("body", "root", "stock"), painted(NAMED, c));
        c = choose(NAMED, null, GunSpec.Cover.FULL);
        assertEquals(PackRegions.By.WHOLE, c.by());
        assertEquals(List.of("barrel", "body", "front_sight", "magazine", "root", "stock"), painted(NAMED, c),
                "all but what TaCZ shows by animation");
        assertEquals(List.of(), said);
    }

    /** The receiver and stock of a gun that breaks open are its rear part; a rear sight is not. */
    @Test
    void theRearOfAGunIsOfItsShellAndARearSightIsNot() {
        String model = PackGuns.model("root - 0", "front_part root 9", "rear_part root 14",
                "rear_steel root 5", "rear root 1", "rear2 root 1", "REAR_base2 root 1", "rear_folded root 1",
                "rear3_extd root 1", "rear_sight_2 root 1", "barrel root 6");
        PackRegions.Chosen c = choose(model, null, GunSpec.Cover.SHELL);
        assertEquals(PackRegions.By.GUESS, c.by());
        assertEquals(List.of("front_part", "rear_part", "rear_steel", "root"), painted(model, c));
    }

    @Test
    void aGunWhoseBonesSayNothingIsPaintedWhole() {
        PackRegions.Chosen c = choose(UNNAMED, null, GunSpec.Cover.SHELL);
        assertEquals(PackRegions.By.WHOLE, c.by());
        assertEquals(List.of("bone3", "group", "group2", "root2"), painted(UNNAMED, c));
        // next to nothing left of it: the names mean something else
        String odd = PackGuns.model("root - 1", "mag_a root 20", "rail_b root 20", "bolt_c root 20");
        assertEquals(PackRegions.By.WHOLE, choose(odd, null, GunSpec.Cover.SHELL).by());
    }

    /** A shotgun called mag7, all of it under a bone of that name. */
    @Test
    void theBoneThatHoldsTheGunIsTheGunWhateverItIsCalled() {
        String mag7 = PackGuns.model("root - 0", "mag7 root 0", "body mag7 20", "barrel mag7 9", "magazine mag7 5");
        PackRegions.Chosen c = choose(mag7, null, GunSpec.Cover.SHELL);
        assertEquals(PackRegions.By.GUESS, c.by());
        assertEquals(List.of("body", "mag7", "root"), painted(mag7, c));
    }

    /** Cartridges have more names in other packs than the default guns' have; none is painted, whoever settles it. */
    @Test
    void cartridgesAreNeverPaintedWhateverThePackCallsThem() {
        String model = PackGuns.model("root - 0", "body root 20", "belt root 1", "ammo_1 belt 2", "AMMO2 belt 2",
                "mag_and_bullet root 0", "magazine mag_and_bullet 6", "mag_bullet3 magazine 2", "case root 2",
                "case2 root 2", "casing_top root 2", "cartridge root 2", "carrying_case root 3", "round_shell4 root 2",
                "rounds root 2", "round_guard root 2");
        List<String> whole = List.of("belt", "body", "carrying_case", "mag_and_bullet", "magazine", "root",
                "round_guard");
        assertEquals(whole, painted(model, choose(model, null, GunSpec.Cover.FULL)));
        assertEquals(whole, painted(model, choose(model, "{\"full\": {\"exclude\": []}}", GunSpec.Cover.FULL)));
        assertEquals(List.of("body", "carrying_case", "root", "round_guard"), painted(model, choose(model, null,
                GunSpec.Cover.SHELL)), "the belt is a part's name too");
        PackRegions.Chosen c = choose(model, "{\"shell\": {\"include\": [\"root\"], \"exclude\": [\"body\"]}}",
                GunSpec.Cover.SHELL);
        assertEquals(PackRegions.By.OVERRIDE, c.by());
        assertEquals(List.of("belt", "carrying_case", "mag_and_bullet", "magazine", "root", "round_guard"),
                painted(model, c));
        // a bone that only sounds like one, named by the player's file
        c = choose(model, "{\"shell\": {\"include\": [\"root\", \"casing_top\"]}}", GunSpec.Cover.SHELL);
        assertEquals(List.of("belt", "body", "carrying_case", "casing_top", "mag_and_bullet", "magazine", "root",
                "round_guard"), painted(model, c));
        assertEquals(List.of(), said);
        // and one that is most of the gun is no cartridge
        String gun = PackGuns.model("root - 0", "casing root 20", "barrel root 6");
        assertEquals(List.of("casing", "root"), painted(gun, choose(gun, null, GunSpec.Cover.SHELL)));
        assertEquals(List.of("barrel", "casing", "root"), painted(gun, choose(gun, null, GunSpec.Cover.FULL)));
    }

    @Test
    void whatAnOverrideSaysComesFirst() {
        String entry = "{\"shell\": {\"include\": [\"stock\", \"barrel\"], \"exclude\": [\"front_sight\"]}, "
                + "\"full\": {\"exclude\": [\"magazine\"]}}";
        PackRegions.Chosen c = choose(NAMED, entry, GunSpec.Cover.SHELL);
        assertEquals(PackRegions.By.OVERRIDE, c.by());
        assertEquals(List.of("barrel", "stock"), painted(NAMED, c));
        c = choose(NAMED, entry, GunSpec.Cover.FULL);
        assertEquals(PackRegions.By.OVERRIDE, c.by());
        assertEquals(List.of("barrel", "body", "front_sight", "root", "stock"), painted(NAMED, c));
        // one that says nothing of the shell leaves it to the names
        assertEquals(PackRegions.By.GUESS, choose(NAMED, "{\"full\": {\"exclude\": []}}", GunSpec.Cover.SHELL).by());
        assertEquals(List.of(), said);
    }

    @Test
    void anOverrideThatDoesNotFitTheModelIsSaidAndTheNextStepTaken() {
        PackRegions.Chosen c = choose(NAMED, "{\"shell\": {\"include\": [\"receiver\"]}}", GunSpec.Cover.SHELL);
        assertEquals(PackRegions.By.GUESS, c.by());
        assertEquals(1, said.size());
        assertTrue(said.get(0).contains("receiver") && said.get(0).contains("mine.json"), said.get(0));
        c = choose(UNNAMED, "{\"shell\": {\"include\": [\"group\"], \"exclude\": [\"group\"]}}", GunSpec.Cover.SHELL);
        assertEquals(PackRegions.By.WHOLE, c.by());
        assertEquals(1, said.size());
        c = choose(NAMED, "{\"full\": {\"exclude\": [\"nowhere\"]}}", GunSpec.Cover.FULL);
        assertEquals(PackRegions.By.WHOLE, c.by());
        assertEquals(1, said.size());
        assertTrue(said.get(0).contains("nowhere") && said.get(0).contains("mine.json"), said.get(0));
    }

    @Test
    void aGunWithNothingToPaintIsRefused() {
        for (String model : new String[]{PackGuns.model("root - 0"), PackGuns.model("root - 0", "bullet_a root 9"),
                "{}", "{\"format_version\": \"1.10.0\", \"geometry.model\": {\"bones\": []}}",
                "{\"minecraft:geometry\": [{\"description\": {\"texture_width\": 64}, \"bones\": [{\"name\": "
                        + "\"root\", \"poly_mesh\": {}}]}]}",
                PackGuns.model("root - 9").replace("\"uv\": {", "\"uv\": 3, \"was\": {")}) {
            PackGun g = PackGuns.read(PackGuns.gun("m4", model), "m4");
            for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                assertThrows(BadModelException.class, () -> PackRegions.generate(g, null, cover, said::add,
                        RegionWork.unpaused()), model);
            }
        }
        // one the texture is clear all over
        PackGuns.Pack clear = PackGuns.gun("m4", NAMED).put("pack:textures/gun/uv/m4.png", PackGuns.png(64, 0));
        assertThrows(BadModelException.class, () -> PackRegions.generate(PackGuns.read(clear, "m4"), null,
                GunSpec.Cover.FULL, said::add, RegionWork.unpaused()));
        // and one an override says to leave
        assertThrows(BadModelException.class, () -> PackRegions.generate(PackGuns.read(PackGuns.gun("m4", NAMED), "m4"),
                override("false"), GunSpec.Cover.FULL, said::add, RegionWork.unpaused()));
        assertEquals(List.of(), said, "a refusal is the caller's to say, once for the gun");
    }

    /** The guess (or an override) names bones, and only the texture tells that nothing shows on them. */
    @Test
    void aShellTheTextureIsClearOnGivesWayToTheWholeGun() {
        PackGun g = PackGuns.read(PackGuns.gun("m4", NAMED).put("pack:textures/gun/uv/m4.png",
                PackGuns.png(256, 48, 64, 0xff808080)), "m4");
        byte[] whole = PackRegions.generate(g, null, GunSpec.Cover.FULL, said::add, RegionWork.unpaused()).main();
        for (String entry : new String[]{null, "{\"shell\": {\"include\": [\"stock\"]}}"}) {
            assertArrayEquals(whole, PackRegions.generate(g, entry == null ? null : override(entry),
                    GunSpec.Cover.SHELL, said::add, RegionWork.unpaused()).main(), "the barrel's row alone is there");
        }
        assertEquals(List.of(), said);
    }

    /** One whose colours come from a few pixels, each on parts all over it, has no room for a pattern. */
    @Test
    void aGunOfAFewSwatchesIsLeftUnlessAnOverrideSpeaksForIt() {
        PackGun g = PackGuns.read(PackGuns.gun("m4", NAMED).put("pack:textures/gun/uv/m4.png",
                PackGuns.png(64, 0xff808080)), "m4");
        for (GunSpec.Cover cover : GunSpec.Cover.values()) {
            assertThrows(BadModelException.class, () -> PackRegions.generate(g, null, cover, said::add,
                    RegionWork.unpaused()));
            assertNotNull(PackRegions.generate(g, override("{\"full\": {\"exclude\": []}}"), cover, said::add,
                    RegionWork.unpaused()).main());
        }
        assertEquals(List.of(), said);
    }

    @Test
    void aGunWithBoxUvIsPainted() throws IOException {
        String box = NAMED.replaceAll("\"uv\": \\{\"north\": \\{\"uv\": (\\[[^]]*]).*?\\}\\}", "\"uv\": $1");
        assertTrue(!box.contains("north") && box.contains("\"uv\": [0, 4]"), box);
        RegionGenerator.Bins b = PackRegions.generate(PackGuns.read(PackGuns.gun("m4", box), "m4"), null,
                GunSpec.Cover.SHELL, said::add, RegionWork.unpaused());
        SkinTexels t = SkinTexels.read(new ByteArrayInputStream(b.main()), b.main().length);
        assertEquals(256, t.width);
        assertNotNull(b.layout());
    }

    @Test
    void aFarModelThatDoesNotReadIsDrawnPlainAndTheGunPainted() {
        String display = "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:gun/uv/m4\", \"lod\": {\"model\": "
                + "\"pack:gun/far\", \"texture\": \"pack:gun/uv/m4\"}}";
        PackGuns.Pack p = PackGuns.gun("m4", NAMED).put("pack:display/guns/m4_display.json", display)
                .put("pack:geo_models/gun/far.json", NAMED);
        RegionGenerator.Bins whole = PackRegions.generate(PackGuns.read(p, "m4"), null, GunSpec.Cover.SHELL,
                said::add, RegionWork.unpaused());
        assertNotNull(whole.lod());
        assertNull(whole.mags());
        for (String far : new String[]{"{}", "not json", PackGuns.model("root - 0"),
                PackGuns.model("root - 9").replace("\"uv\": {", "\"uv\": 3, \"was\": {")}) {
            p.put("pack:geo_models/gun/far.json", far);
            RegionGenerator.Bins b = PackRegions.generate(PackGuns.read(p, "m4"), null, GunSpec.Cover.SHELL,
                    said::add, RegionWork.unpaused());
            assertNull(b.lod(), far);
            assertArrayEquals(whole.main(), b.main(), far);
            assertEquals(1, said.size(), far + " " + said);
            assertTrue(said.remove(0).contains("far model"));
        }
    }

    /** A bone's bar, so far from the rest of the gun; or as long. */
    private static String moved(String model, int bone, String x, String length) {
        String was = "\"origin\": [0, " + bone * 6 + ", 0], \"size\": [";
        assertTrue(model.contains(was), was);
        int at = model.indexOf(was);
        int size = at + was.length();
        return model.substring(0, at) + "\"origin\": [" + x + ", " + bone * 6 + ", 0], \"size\": ["
                + (length == null ? model.substring(size) : length + model.substring(model.indexOf(',', size)));
    }

    /**
     * What composes a gun's paint goes through the space it lies in: a gun painted further out than any reader of its
     * region takes is refused, which is kept, and not worked out into what is thrown away each time.
     */
    @Test
    void aGunPaintedFurtherOutThanARegionReachesIsRefused() {
        int body = 1;
        for (String far : new String[]{moved(NAMED, body, "1073741824", null), moved(NAMED, body, "-65600", null),
                moved(NAMED, body, "0", "4000000")}) {
            BadModelException e = assertThrows(BadModelException.class, () -> PackRegions.generate(PackGuns.read(
                    PackGuns.gun("m4", far), "m4"), null, GunSpec.Cover.FULL, said::add, RegionWork.unpaused()));
            assertTrue(e.getMessage().contains("body") && e.getMessage().contains("past " + FaceReach.LIMIT),
                    e.getMessage());
        }
        // a bone that is not painted may be anywhere: many packs have one that marks a place
        String marker = moved(NAMED, 6, "1073741824", null);
        assertNotNull(PackRegions.generate(PackGuns.read(PackGuns.gun("m4", marker), "m4"), null, GunSpec.Cover.FULL,
                said::add, RegionWork.unpaused()));
        assertEquals(List.of(), said);
        // and a far model painted that far out is left plain, not the gun
        String display = "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:gun/uv/m4\", \"lod\": {\"model\": "
                + "\"pack:gun/far\", \"texture\": \"pack:gun/uv/m4\"}}";
        PackGuns.Pack p = PackGuns.gun("m4", NAMED).put("pack:display/guns/m4_display.json", display)
                .put("pack:geo_models/gun/far.json", moved(PackGuns.model("root - 0", "far root 20"), body, "0",
                        "4000000"));
        RegionGenerator.Bins b = PackRegions.generate(PackGuns.read(p, "m4"), null, GunSpec.Cover.FULL, said::add,
                RegionWork.unpaused());
        assertNull(b.lod());
        assertEquals(1, said.size(), said.toString());
        assertTrue(said.get(0).contains("far model") && said.get(0).contains("past"), said.get(0));
    }

    /** Two models of many faces take their product to compare: past the limit the far one is left, not the gun. */
    @Test
    void aFarModelThatTakesTooMuchWorkIsDrawnPlainAndTheGunPainted() {
        StringBuilder cubes = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            cubes.append(i == 0 ? "" : ",").append("{\"origin\": [0, ").append(i)
                    .append(", ").append(i).append("], \"size\": [8, 1, 8], \"uv\": {\"north\": {\"uv\": [0, 0], \"uv_size\": [32, 32]}}}");
        }
        String many = "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"description\": {\"texture_width\": "
                + "64, \"texture_height\": 64}, \"bones\": [{\"name\": \"root\", \"cubes\": [" + cubes + "]}]}]}";
        String display = "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:gun/uv/m4\", \"lod\": {\"model\": "
                + "\"pack:gun/far\", \"texture\": \"pack:gun/uv/m4\"}}";
        PackGun g = PackGuns.read(PackGuns.gun("m4", many).put("pack:display/guns/m4_display.json", display)
                .put("pack:geo_models/gun/far.json", many), "m4");
        RegionWork enough = RegionWork.unpaused();
        RegionGenerator.Bins whole = PackRegions.generate(g, null, GunSpec.Cover.FULL, said::add, enough);
        assertNotNull(whole.lod());
        assertEquals(List.of(), said);
        // what the gun alone takes, and all of it: a limit anywhere between leaves only the far model
        RegionWork near = RegionWork.unpaused();
        PackRegions.generate(PackGuns.read(PackGuns.gun("m4", many), "m4"), null, GunSpec.Cover.FULL, said::add, near);
        long far = enough.done() - near.done();
        assertTrue(far > 0);
        RegionWork read = RegionWork.unpaused();
        BoxUv.perFace(g.files().farGeometry(read), read);
        far -= read.done();
        assertTrue(far > 10_000, far + " to compare and mark it");
        for (long limit : new long[]{enough.done() - far / 2, enough.done() - far / 10, enough.done() - 1}) {
            said.clear();
            RegionWork work = new RegionWork(RegionCheckpoint.NONE, limit);
            RegionGenerator.Bins b = PackRegions.generate(g, null, GunSpec.Cover.FULL, said::add, work);
            assertArrayEquals(whole.main(), b.main());
            assertNull(b.lod());
            assertNull(b.layout().far(), "nor has it a layout");
            assertEquals(1, said.size(), said.toString());
            assertTrue(said.get(0).contains("far model") && said.get(0).contains("work"), said.get(0));
        }
        // what the gun itself takes too much for is the gun's to be refused for
        assertThrows(RegionWork.TooMuch.class, () -> PackRegions.generate(g, null, GunSpec.Cover.FULL, said::add,
                new RegionWork(RegionCheckpoint.NONE, near.done() / 2)));
    }

    /** TaCZ measures a texture across by one number of the model's and down by the other. */
    @Test
    void aTextureOfOtherProportionsThanItsModelSaysIsRefused() {
        PackGuns.Pack p = PackGuns.gun("m4", NAMED);
        for (int[] s : new int[][]{{256, 512}, {512, 256}, {256, 257}}) {
            p.put("pack:textures/gun/uv/m4.png", PackGuns.oblong(s[0], s[1], 0xff808080));
            PackGun g = PackGuns.read(p, "m4");
            for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                BadModelException e = assertThrows(BadModelException.class, () -> PackRegions.generate(g,
                        override("{\"full\": {\"exclude\": []}}"), cover, said::add, RegionWork.unpaused()));
                assertTrue(e.getMessage().contains(s[0] + "x" + s[1]), e.getMessage());
            }
        }
        for (String height : new String[]{"", "\"texture_height\": 0,", "\"texture_height\": -64,"}) {
            String model = NAMED.replaceAll("\"texture_height\": \\d+,?", height).replace(",}", "}")
                    .replace(", }", "}");
            assertThrows(BadModelException.class, () -> PackRegions.generate(PackGuns.read(PackGuns.gun("m4", model),
                    "m4"), null, GunSpec.Cover.FULL, said::add, RegionWork.unpaused()), height);
        }
        assertEquals(List.of(), said);
        // the far model's own texture is its own matter
        String display = "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:gun/uv/m4\", \"lod\": {\"model\": "
                + "\"pack:gun/far\", \"texture\": \"pack:gun/uv/far\"}}";
        PackGun g = PackGuns.read(PackGuns.gun("m4", NAMED).put("pack:display/guns/m4_display.json", display)
                .put("pack:geo_models/gun/far.json", NAMED).put("pack:textures/gun/uv/far.png",
                        PackGuns.oblong(256, 512, 0xff808080)), "m4");
        RegionGenerator.Bins b = PackRegions.generate(g, null, GunSpec.Cover.FULL, said::add, RegionWork.unpaused());
        assertNotNull(b.main());
        assertNull(b.lod());
        assertEquals(1, said.size());
        assertTrue(said.get(0).contains("far model") && said.get(0).contains("proportions"), said.get(0));
    }

    /** A region kept with layout keys of another version has them worked out again, without the region. */
    @Test
    void theLayoutAloneIsTheOneTheRegionHas() {
        String box = NAMED.replaceAll("\"uv\": \\{\"north\": \\{\"uv\": (\\[[^]]*]).*?\\}\\}", "\"uv\": $1");
        String display = "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:gun/uv/m4\", \"lod\": {\"model\": "
                + "\"pack:gun/far\", \"texture\": \"pack:gun/uv/m4\"}}";
        Set<LayoutKey.Keys> all = new HashSet<>();
        for (String near : new String[]{NAMED, box, UNNAMED}) {
            for (String far : new String[]{null, NAMED, box.replace("[0, 4]", "[0, 5]"), "{}"}) {
                PackGuns.Pack p = PackGuns.gun("m4", near);
                if (far != null) {
                    p.put("pack:display/guns/m4_display.json", display).put("pack:geo_models/gun/far.json", far);
                }
                PackGun gun = PackGuns.read(p, "m4");
                RegionGenerator.Bins b = PackRegions.generate(gun, null, GunSpec.Cover.FULL, said::add,
                        RegionWork.unpaused());
                assertEquals(b.layout(), PackRegions.layout(gun, b.lod() != null), near + "\n" + far);
                all.add(b.layout());
            }
        }
        assertEquals(9, all.size(), "a far model that does not read is as none");
    }

    /**
     * The gun packs' way and the default guns' come to the same bytes where both can read a gun and are told the same
     * shell: only what is painted is settled differently, never how.
     */
    @Test
    void aGunBothWaysReadComesOutTheSameEitherWay() {
        OverrideFile.Gun shell = override("{\"shell\": {\"include\": [\"body\"], \"exclude\": [\"bolt\"]}}");
        int refused = 0;
        for (int seed = 1; seed <= 12; seed++) {
            GunInputs in = RegionFixtures.gun(seed);
            PackGun gun = new PackGun(in, "pack:fixture_display", "pack:near.png", "pack:far.png", false);
            for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                RegionGenerator.Bins want;
                try {
                    want = RegionGenerator.generate(in, RegionFixtures.spec(), cover, "1.2.0");
                } catch (BadModelException e) {
                    refused++;
                    continue;
                }
                RegionGenerator.Bins got = PackRegions.generate(gun, shell, cover, said::add, RegionWork.unpaused());
                assertArrayEquals(want.main(), got.main(), seed + " " + cover);
                assertArrayEquals(want.lod(), got.lod(), seed + " " + cover);
                assertEquals(want.layout(), got.layout());
            }
        }
        assertTrue(refused < 12, refused + " made-up guns were refused");
    }

    @Test
    void whatDecidesTheRegionIsInItsKey() {
        Map<String, String> rules = new LinkedHashMap<>();
        rules.put("none", PackRegions.rules(null));
        rules.put("false", PackRegions.rules(override("false")));
        rules.put("shell", PackRegions.rules(override("{\"shell\": {\"include\": [\"a\"]}}")));
        rules.put("other", PackRegions.rules(override("{\"shell\": {\"include\": [\"b\"]}}")));
        assertEquals(rules.size(), new TreeSet<>(rules.values()).size(), rules.toString());
        // a new guess makes the regions of these guns again, the whole gun's too: its cartridges go by the same words
        rules.forEach((of, r) -> assertTrue(r.contains("guess " + ShellGuess.VERSION), of));
        // so do other limits: past them a far model costs only itself, and the region is kept all the same
        rules.forEach((of, r) -> RegionLimits.refusals().forEach(l -> assertTrue(r.contains(l), of + " " + l)));
        // no default gun's rules are written so: theirs are an entry of guns.json
        GunSpec shipped = GunSpec.shipped();
        for (String gun : shipped.guns()) {
            assertTrue(shipped.rules(gun).startsWith("{"), gun);
        }
        rules.values().forEach(r -> assertTrue(r.startsWith("pack"), r));
    }
}
