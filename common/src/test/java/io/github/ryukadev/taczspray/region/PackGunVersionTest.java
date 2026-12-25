package io.github.ryukadev.taczspray.region;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The regions of guns the mod has no rules for are kept on players' machines by {@link PackGun#VERSION} and {@link
 * ShellGuess#VERSION} besides the generator's own: whatever changes which guns are painted, what of them, or how their
 * files are read, must raise one of the two, or a player keeps what the mod came to before. {@link RegionVersionTest}
 * holds the generator to its own; this holds the rest to these. {@code pack-guns.json} records, for each three versions
 * together, what a few small guns come to, made up here to go through every step there is, with the words the guess goes
 * by and the least a gun must show.
 *
 * <p>When it fails on purpose: raise {@link ShellGuess#VERSION} if only the guess changed, {@link PackGun#VERSION}
 * otherwise, and add the line it prints. Never edit a released version's line. Until these guns are first painted (1.4)
 * the line is recorded again.
 */
class PackGunVersionTest {
    private static final String DISPLAY = "{\"model\": \"pack:gun/m4_geo\", \"texture\": \"pack:gun/uv/m4\", \"lod\": "
            + "{\"model\": \"pack:gun/far\", \"texture\": \"pack:gun/uv/m4\"}}";

    @Test
    void whatPacksGunsComeToHasNotChangedUnderTheseVersions() throws IOException {
        JsonObject now = outcomes();
        String versions = "generator " + RegionGenerator.VERSION + ", pack gun " + PackGun.VERSION + ", guess "
                + ShellGuess.VERSION;
        JsonObject recorded;
        try (InputStream in = PackGunVersionTest.class.getResourceAsStream("/pack-guns.json")) {
            assertNotNull(in, "pack-guns.json");
            recorded = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        String line = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(now);
        JsonElement was = recorded.get(versions);
        if (was == null) {
            fail("pack-guns.json has no line for \"" + versions + "\": add\n" + line);
        }
        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, JsonElement> e : now.entrySet()) {
            if (!e.getValue().equals(was.getAsJsonObject().get(e.getKey()))) {
                changed.add(e.getKey());
            }
        }
        if (!changed.isEmpty() || now.size() != was.getAsJsonObject().size()) {
            fail("what guns of other gun packs come to has changed (" + changed + ") under " + versions
                    + ": raise ShellGuess.VERSION or PackGun.VERSION, and record\n" + line);
        }
    }

    @Test
    void theMadeUpGunsGoThroughEveryStep() {
        String all = outcomes().toString();
        for (PackRegions.By by : PackRegions.By.values()) {
            assertTrue(all.contains(by + " "), by + " in " + all);
        }
        assertTrue(all.contains("refused") && all.contains(" far ") && all.contains(" no far"), all);
        assertEquals(all, outcomes().toString(), "made twice, differently");
    }

    private static JsonObject outcomes() {
        String named = PackGuns.model("root - 0", "body root 20", "rear_part root 10", "barrel root 12",
                "front_sight barrel 2", "magazine root 6", "ammo_1 magazine 3", "bullet_a magazine 3");
        String unnamed = PackGuns.model("group root2 0", "root2 - 0", "group2 group 20", "bone3 group 12");
        Map<String, PackGuns.Pack> guns = new LinkedHashMap<>();
        guns.put("named, with a far model", far(PackGuns.gun("m4", named), unnamed));
        guns.put("not named", PackGuns.gun("m4", unnamed));
        guns.put("box UV", far(PackGuns.gun("m4", boxes(4)), boxes(9)));
        guns.put("few swatches", PackGuns.gun("m4", named).put("pack:textures/gun/uv/m4.png",
                PackGuns.png(64, 0xff808080)));
        guns.put("a texture of other proportions", PackGuns.gun("m4", named).put("pack:textures/gun/uv/m4.png",
                PackGuns.oblong(256, 512, 0xff808080)));
        guns.put("a far texture of other proportions", far(PackGuns.gun("m4", named), named.replace(
                "\"texture_height\": 64", "\"texture_height\": 32")));
        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put("", null);
        overrides.put(", with a shell and a far model's fit", "{\"shell\": {\"include\": [\"body\"]}, \"lod\": {\"scale\": "
                + "\"none\", \"facing\": 0.5}}");
        overrides.put(", with a whole", "{\"full\": {\"exclude\": [\"barrel\"]}}");
        JsonObject out = new JsonObject();
        out.addProperty("words", ShellGuess.NOT_SHELL.pattern());
        out.addProperty("least", ShellGuess.THE_GUN + " " + ShellGuess.LEAST + " " + PackRegions.LEAST_TEXELS);
        guns.forEach((name, pack) -> overrides.forEach((of, entry) -> {
            OverrideFile.Gun override = entry == null ? null : OverrideFile.read(("{\"pack:m4\": " + entry + "}")
                    .getBytes(StandardCharsets.UTF_8), "mine.json", why -> fail(why)).get("pack:m4");
            for (GunSpec.Cover cover : GunSpec.Cover.values()) {
                out.addProperty(name + of + ", " + cover.key(), outcome(pack, override, cover));
            }
        }));
        return out;
    }

    private static PackGuns.Pack far(PackGuns.Pack gun, String model) {
        return gun.put("pack:display/guns/m4_display.json", DISPLAY).put("pack:geo_models/gun/far.json", model);
    }

    /** Cubes laid out by one corner of the texture: one as it is, one mirrored, one inflated and turned. */
    private static String boxes(int length) {
        return "{\"format_version\": \"1.12.0\", \"minecraft:geometry\": [{\"description\": {\"texture_width\": 64, "
                + "\"texture_height\": 64}, \"bones\": [{\"name\": \"root\", \"pivot\": [0, 4, 2]},"
                + "{\"name\": \"body\", \"parent\": \"root\", \"pivot\": [0, 4, 0], \"cubes\": [{\"origin\": [-1.5, 3, -6], "
                + "\"size\": [3, 5, " + length + "], \"uv\": [0, 0]}, {\"origin\": [-1, 2, 8], \"size\": [2, 5, 8], \"uv\": "
                + "[24, 0], \"mirror\": true}]}, {\"name\": \"barrel\", \"parent\": \"root\", \"pivot\": [0, 5, -16], "
                + "\"rotation\": [0, 0, 45], \"mirror\": true, \"cubes\": [{\"origin\": [-0.5, 5, -22], \"size\": [1.5, 1, 6], "
                + "\"inflate\": 0.1, \"uv\": [0, 24]}]}]}]}";
    }

    /** How it was settled, and the hashes of what came out; that it is refused, not in what words. */
    private static String outcome(PackGuns.Pack pack, OverrideFile.Gun override, GunSpec.Cover cover) {
        PackGun gun = PackGuns.read(pack, "m4");
        RegionGenerator.Bins b;
        try {
            b = PackRegions.generate(gun, override, cover, said -> { }, RegionWork.unpaused());
        } catch (BadModelException e) {
            return "refused";
        }
        PackRegions.By by = PackRegions.choose(BoxUv.perFace(gun.files().geometry(), RegionWork.unpaused()), override,
                cover, said -> { }, RegionWork.unpaused()).by();
        return by + " " + RegionParityTest.sha256(b.main()) + (b.lod() == null ? " no far"
                : " far " + RegionParityTest.sha256(b.lod()));
    }
}
