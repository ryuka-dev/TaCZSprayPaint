package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Which bones of a gun's model a finish paints, by name, as the default gun pack names them, and the bones under a
 * bone. A rule takes a bone and everything under it. Names are matched as the generator the shipped regions were
 * made with matched them (a search, case ignored the way Python's {@code re.I} ignores it).
 */
public final class BoneRules {
    /** Python's {@code re.I} on text: Unicode case folding, and {@code $} before a final "\n" only (not "\r"). */
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNIX_LINES;
    /**
     * Never seen as the gun stands, never painted: the hands, positioning points, the longer magazines, cartridges,
     * muzzle flash, shells. TaCZ shows them by animation and attachment.
     */
    public static final Pattern HIDDEN = Pattern.compile("^(lefthand|righthand)$|_pos$|^positioning|mag_extended"
            + "|extended_mag|extend_magazine|additional_magazine|^bullet|muzzle_flash|^shell|^drum|^extdmb", FLAGS);
    /**
     * Those of {@link #HIDDEN} that a finish painted by hand does not paint either: all but the longer magazines. The
     * model written for an editor leaves them out too.
     */
    public static final Pattern NEVER = Pattern.compile("^(lefthand|righthand)$|_pos$|^positioning"
            + "|additional_magazine|^bullet|muzzle_flash|^shell", FLAGS);
    /** Shown only with an attachment: painted all the same, but not seen as the gun stands. */
    public static final Pattern WITH_ATTACHMENT = Pattern.compile("^(attachment_adapter|mount|sight_folded"
            + "|handguard_tactical)$", FLAGS);
    /** Seen, but left as they are: night sights (TaCZ draws them lit) and a loaded rocket. */
    public static final Pattern UNPAINTED = Pattern.compile("illuminated|^rocket", FLAGS);
    /** TaCZ shows this magazine without a longer one fitted, and one of these with one of each level fitted. */
    public static final String MAG_STANDARD = "mag_standard";
    public static final List<String> MAG_LEVELS = List.of("mag_extended_1", "mag_extended_2", "mag_extended_3");

    private BoneRules() {
    }

    /** Whether the rule takes a bone of this name itself (not counting the bones above it). */
    public static boolean matches(Pattern rule, String bone) {
        return rule.matcher(bone).find();
    }

    /**
     * The bones {@code roots} and everything under them.
     *
     * @throws BadModelException when the model has no bone of one of the names
     */
    public static Set<String> subtree(JsonObject geometry, List<String> roots) {
        List<JsonObject> bones = ModelFaces.bones(geometry);
        Map<String, List<String>> children = new HashMap<>();
        Set<String> names = new HashSet<>();
        for (JsonObject b : bones) {
            String name = ModelFaces.name(b);
            names.add(name);
            children.computeIfAbsent(rawParent(b), k -> new ArrayList<>()).add(name);
        }
        Set<String> missing = new TreeSet<>(roots);
        missing.removeAll(names);
        if (!missing.isEmpty()) {
            throw new BadModelException("the model has no bones " + missing);
        }
        Set<String> wanted = new HashSet<>();
        Deque<String> stack = new ArrayDeque<>(roots);
        while (!stack.isEmpty()) {
            String name = stack.pop();
            if (wanted.add(name)) {
                children.getOrDefault(name, List.of()).forEach(stack::push);
            }
        }
        return wanted;
    }

    /** The bones the rule takes and everything under them; none when it takes none. */
    public static Set<String> hidden(JsonObject geometry, Pattern rule) {
        List<String> roots = new ArrayList<>();
        for (JsonObject b : ModelFaces.bones(geometry)) {
            String name = ModelFaces.name(b);
            if (matches(rule, name)) {
                roots.add(name);
            }
        }
        return roots.isEmpty() ? new HashSet<>() : subtree(geometry, roots);
    }

    /** The bone's parent as written ("" kept as it is: the generator's tree has it as a name of its own). */
    private static String rawParent(JsonObject bone) {
        String parent = ModelFaces.parent(bone);
        if (parent != null) {
            return parent;
        }
        return bone.has("parent") && !bone.get("parent").isJsonNull() ? "" : "\0none";
    }
}
