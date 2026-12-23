package io.github.ryukadev.taczspray.region;

import com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The shell (receiver, handguard, stock, grip) of a gun nobody wrote one for, told from the names of its bones: the
 * whole gun less every bone named as a part the shell leaves bare (barrel, magazine, sights, bolt, trigger and the
 * like) with what is under it. It is the guess the default guns' shells were first drafted from, before they were
 * looked over by eye; a gun whose bones are named otherwise has no guess, and is painted whole.
 */
public final class ShellGuess {
    /**
     * Raised whenever the guess or its words for cartridges change: part of the cache key of every region of another
     * pack's gun, the whole gun's too, and of no default gun's.
     */
    public static final int VERSION = 1;
    /**
     * A rear sight as gun packs name it without the word: {@code rear}, numbered or in one of its states. Not
     * {@code rear} anywhere in a name: {@code rear_part} and {@code rear_steel} are the receiver and stock of guns that
     * break open.
     */
    private static final String REAR_SIGHT = "^rear\\d*(_(base|extd|folded|illuminated).*)?$";
    /**
     * Cartridges, as gun packs name them besides the names {@link BoneRules#HIDDEN} has: a belt's links, a loaded
     * round, those seen in a magazine or a cylinder, a case. Never painted ({@link PackRegions}), nor of the shell.
     * {@code bullet} anywhere in a name is no sign of one: {@code mag_and_bullet} and {@code magazine_bullet} hold the
     * whole magazine.
     */
    static final String CARTRIDGES = "ammo|cartridge|casing|^case\\d*$|^rounds?\\d*$"
            + "|^round_(shell|head|group|inspect)|^mag_bullet_?\\d+$|^cylinder_bullets?$";
    /** Bones not of the shell, by a part of their name. */
    static final Pattern NOT_SHELL = Pattern.compile("barrel|muzzle|mag|sight|scope|rail|bolt|trigger|safety|selector"
            + "|pull|charg|hammer|eject|bullet|mount|laser|flash|bipod|spring|screw|chamber|cylinder|drum|belt|rocket"
            + "|grenade|suppress|silencer|foresight|iron|front_post|" + CARTRIDGES + "|" + REAR_SIGHT, Pattern.CASE_INSENSITIVE);
    /**
     * A bone with this share of the gun under it or more is the gun, whatever it is called (a shotgun's whole model
     * under {@code mag7}): it is not taken out, and the bones under it are looked at.
     */
    static final double THE_GUN = 0.6;
    /** A shell of less than this share of the gun is no guess: the names mean something else here. */
    static final double LEAST = 0.1;

    private ShellGuess() {
    }

    /** What was made out of a gun's names: the shell, and how much of the gun it is (of what the whole gun paints). */
    public record Guess(GunSpec.Region shell, double share) {
    }

    /**
     * @param faces {@link ModelFaces#load} of the geometry
     * @return null when nothing could be told: no bone is named as a part, or next to nothing would be left
     */
    @Nullable
    public static Guess guess(JsonObject geometry, List<Face> faces) {
        GunSpec.Region whole = new GunSpec.Region(GunSpec.roots(geometry), List.of());
        Named parts = named(NOT_SHELL, geometry, faces, whole, Set.of());
        if (parts == null || parts.bones().isEmpty() || !(parts.left() >= LEAST)) {
            return null;
        }
        return new Guess(new GunSpec.Region(whole.include(), parts.bones()), parts.left());
    }

    /** Bones found by their names, and what share of the surface is left without them and all under them. */
    record Named(List<String> bones, double left) {
    }

    /**
     * The bones a region paints whose names have the pattern in them, each the first of its branch: what is under one
     * is not looked at. Not among them one that has no face under it, nor one with {@link #THE_GUN} of the region's
     * surface or more.
     *
     * @param within a region whose bones the model has
     * @param kept   bones not to be found, whatever they are called
     * @return null when no bone of the region has a face
     */
    @Nullable
    static Named named(Pattern names, JsonObject geometry, List<Face> faces, GunSpec.Region within, Set<String> kept) {
        Set<String> seen = GunSpec.paintedBones(geometry, within);
        Map<String, Double> own = new HashMap<>();
        double all = 0;
        for (Face f : faces) {
            if (seen.contains(f.bone())) {
                double area = f.la() * f.lb();
                own.merge(f.bone(), area, Double::sum);
                all += area;
            }
        }
        if (!(all > 0) || !Double.isFinite(all)) {
            return null;
        }
        Map<String, List<String>> children = new HashMap<>();
        for (JsonObject b : ModelFaces.bones(geometry)) {
            String parent = ModelFaces.parent(b);
            if (parent != null) {
                children.computeIfAbsent(parent, k -> new ArrayList<>()).add(ModelFaces.name(b));
            }
        }
        Map<String, Double> under = under(within.include(), children, own);
        Set<String> out = new TreeSet<>();
        double left = all;
        List<String> stack = new ArrayList<>(within.include());
        Set<String> been = new HashSet<>(within.exclude());
        while (!stack.isEmpty()) {
            String bone = stack.remove(stack.size() - 1);
            if (!been.add(bone)) {
                continue;
            }
            double area = under.getOrDefault(bone, 0.0);
            if (names.matcher(bone).find() && area > 0 && area < THE_GUN * all && !kept.contains(bone)) {
                out.add(bone);
                left -= area;
            } else {
                stack.addAll(children.getOrDefault(bone, List.of()));
            }
        }
        return new Named(List.copyOf(out), left / all);
    }

    /** The area of each bone's faces and of all under it (a bone that is its own ancestor was refused by then). */
    private static Map<String, Double> under(List<String> roots, Map<String, List<String>> children,
                                             Map<String, Double> own) {
        List<String> order = new ArrayList<>();
        Set<String> been = new HashSet<>();
        List<String> stack = new ArrayList<>(roots);
        while (!stack.isEmpty()) {
            String bone = stack.remove(stack.size() - 1);
            if (been.add(bone)) {
                order.add(bone);
                stack.addAll(children.getOrDefault(bone, List.of()));
            }
        }
        Map<String, Double> out = new HashMap<>();
        for (int i = order.size() - 1; i >= 0; i--) {
            String bone = order.get(i);
            double sum = own.getOrDefault(bone, 0.0);
            for (String child : children.getOrDefault(bone, List.of())) {
                sum += out.getOrDefault(child, 0.0);
            }
            out.put(bone, sum);
        }
        return out;
    }
}
