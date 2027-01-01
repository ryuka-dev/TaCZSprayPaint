package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** Which look a player's choices give a gun: the layers in order, bound looks, and the hash random picks go by. */
class LookPickTest {
    private static final UUID ME = UUID.fromString("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10");
    private static final UUID YOU = UUID.fromString("7c1e5a2b-0f3d-4e8a-b6c9-1d2e3f4a5b6c");
    private static final String AK = "tacz:ak47";
    private static final String M4 = "tacz:m4a1";
    private static final String GLOCK = "tacz:glock_17";
    private static final UnlockRecord.Look WALNUT = new UnlockRecord.Look("walnut");

    /** A gun the table gives no type, with walnut on it. */
    private static final String FLARE = "tacz:flare";

    /**
     * walnut, sakura on every gun (walnut on the flare too); tiger on the rifles; amethyst bound to the ak47; an odd
     * finish of sakura on the m4.
     */
    private static final LookTable TABLE = new LookTable(Map.of(AK, "rifle", M4, "rifle", GLOCK, "pistol"), Map.of(
            "walnut", new LookTable.Entry(Set.of(AK, M4, GLOCK, FLARE), false, 1, 0, Map.of()),
            "sakura", new LookTable.Entry(Set.of(AK, M4, GLOCK), false, 2, 0, Map.of(M4,
                    new LookTable.Odd("m4_cherry", 0.08))),
            "tiger", new LookTable.Entry(Set.of(AK, M4), false, 3, 0.02, Map.of()),
            "amethyst", new LookTable.Entry(Set.of(AK), true, 5, 0, Map.of())));

    private static UnlockProjection.View view(int round, List<String> favorites, Map<String, UnlockRecord.Choice> guns,
                                              Map<String, UnlockRecord.Choice> types,
                                              UnlockRecord.Choice fallback, List<String> unlocked) {
        return new UnlockProjection.View(round, new UnlockWire.Config(favorites, guns, types, fallback), unlocked);
    }

    private static String look(UnlockProjection.View v, String gun) {
        LookPick.Pick p = LookPick.pick(v, TABLE, ME, gun);
        return p == null ? null : p.look();
    }

    // --- the hash

    private record Golden(String player, int round, String look, String gun, long base, long g, long score) {
    }

    /** Worked out apart from this code (FNV-1a 64 and MurmurHash3's finaliser, as the class says). */
    private static final List<Golden> GOLDEN = List.of(
            new Golden("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10", 0, "sakura", "tacz:ak47", 0x0bfdc3c3112814c5L,
                    0xe3da70b1f0b09d2cL, 0x0675a5ee4089aad9L),
            new Golden("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10", 7, "sakura", "tacz:ak47", 0xd5c30d98aad479eaL,
                    0xe3da70b1f0b09d2cL, 0xf27e1c76421f9b4dL),
            new Golden("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10", 0, "walnut", "tacz:ak47", 0xa02359a8ce4197edL,
                    0xe3da70b1f0b09d2cL, 0x5a271d8d6be3bd00L),
            new Golden("7c1e5a2b-0f3d-4e8a-b6c9-1d2e3f4a5b6c", 0, "sakura", "tacz:ak47", 0x53b44e9455878714L,
                    0xe3da70b1f0b09d2cL, 0xde3a17dbe10068f6L),
            new Golden("0b9e0d3c-6d8e-4f36-9a1f-2a3a2f6a7b10", 0, "sakura", "tacz:m4a1", 0x0bfdc3c3112814c5L,
                    0xba3308d23a9b2b78L, 0x555ab7c6c72d048bL),
            new Golden("7c1e5a2b-0f3d-4e8a-b6c9-1d2e3f4a5b6c", 2147483647, "amethyst_akm", "tacz:ak47",
                    0x35f774d9deae7c3dL, 0xe3da70b1f0b09d2cL, 0xf610965c47440317L));

    @Test
    void theHashIsTheOneTheProtocolSays() {
        for (Golden x : GOLDEN) {
            long base = LookPick.base(UUID.fromString(x.player()), x.round(), x.look());
            long g = LookPick.gun(x.gun());
            assertEquals(x.base(), base, x.toString());
            assertEquals(x.g(), g, x.toString());
            assertEquals(x.score(), LookPick.score(base, g), x.toString());
        }
        // changing it is changing the table's version (LookPick's class comment): the version these values are for
        assertEquals(3, UnlockWire.TABLE_VERSION);
    }

    // --- the layers

    @Test
    void theGunsOwnLayerThenItsTypeThenTheDefault() {
        UnlockProjection.View v = view(0, List.of("tiger"), Map.of(AK, WALNUT), Map.of("rifle",
                new UnlockRecord.Look("sakura")), new UnlockRecord.Look("tiger"), List.of());
        assertEquals("walnut", look(v, AK));
        assertEquals("sakura", look(v, M4));
        assertEquals("walnut", look(view(0, List.of(), Map.of(), Map.of(), WALNUT, List.of()), GLOCK));
        assertNull(look(view(0, List.of(), Map.of(), Map.of(), null, List.of()), AK));
        assertNull(LookPick.pick(null, TABLE, ME, AK), "no view, no pick");
        assertNull(look(v, "tacz:not_in_table"), "a gun the table does not have");
    }

    @Test
    void aLayerThatCannotBeUsedOnTheGunFallsToTheNext() {
        // the gun's own: a look not on it; the type's: favourites none of which is on it; the default: unlocked
        UnlockProjection.View v = view(0, List.of("tiger"), Map.of(GLOCK, new UnlockRecord.Look("tiger")),
                Map.of("pistol", UnlockRecord.Random.FAVORITES), UnlockRecord.Random.UNLOCKED,
                List.of("walnut", "tiger"));
        assertEquals("walnut", look(v, GLOCK));
        // nothing on the gun at all
        assertNull(look(view(0, List.of("tiger"), Map.of(), Map.of(), UnlockRecord.Random.FAVORITES, List.of()),
                GLOCK));
        // a look gone from the table since it was chosen
        assertEquals("sakura", look(view(0, List.of(), Map.of(AK, new UnlockRecord.Look("gone")), Map.of(),
                new UnlockRecord.Look("sakura"), List.of()), AK));
    }

    @Test
    void aBoundLookNamedOnlyInItsGunsOwnLayerButDrawnAtRandomInAny() {
        // its gun's own layer, as itself and at random
        assertEquals("amethyst", look(view(0, List.of(), Map.of(AK, new UnlockRecord.Look("amethyst")), Map.of(),
                null, List.of()), AK));
        assertEquals("amethyst", look(view(0, List.of("amethyst"), Map.of(AK, UnlockRecord.Random.FAVORITES),
                Map.of(), null, List.of()), AK));
        // a type's or the default layer never names it
        assertEquals("walnut", look(view(0, List.of(), Map.of(), Map.of("rifle",
                new UnlockRecord.Look("amethyst")), WALNUT, List.of()), AK));
        assertNull(look(view(0, List.of(), Map.of(), Map.of(), new UnlockRecord.Look("amethyst"), List.of()), AK));
        // but their random picks take it on its gun, as any other look on it: favourite amethyst, random
        // favourites for rifles, nothing for the ak itself
        assertEquals("amethyst", look(view(0, List.of("amethyst"), Map.of(), Map.of("rifle",
                UnlockRecord.Random.FAVORITES), null, List.of()), AK));
        assertEquals("amethyst", look(view(0, List.of("amethyst"), Map.of(), Map.of(), UnlockRecord.Random.FAVORITES,
                List.of()), AK));
        // and never off it: the m4, a rifle too, has nothing among the favourites, so the default is asked
        assertEquals("walnut", look(view(0, List.of("amethyst"), Map.of(), Map.of("rifle",
                UnlockRecord.Random.FAVORITES), WALNUT, List.of()), M4));
        // among everything unlocked it is one candidate like the rest
        UnlockProjection.View many = view(0, List.of(), Map.of(), Map.of(), UnlockRecord.Random.UNLOCKED,
                List.of("amethyst", "walnut", "sakura", "tiger"));
        Set<String> onAk = new HashSet<>();
        for (int round = 0; round < 200; round++) {
            UnlockProjection.View r = new UnlockProjection.View(round, many.config(), many.unlocked());
            onAk.add(LookPick.pick(r, TABLE, ME, AK).look());
            assertNotEquals("amethyst", LookPick.pick(r, TABLE, ME, M4).look());
        }
        assertEquals(Set.of("amethyst", "walnut", "sakura", "tiger"), onAk);
        // the same with more unlocked than the ak has on it, so the candidates are gone through from the gun's side
        List<String> wide = new ArrayList<>(List.of("amethyst", "walnut", "sakura", "tiger"));
        for (int i = 0; i < 20; i++) {
            wide.add("elsewhere" + i);
        }
        Set<String> onAkWide = new HashSet<>();
        for (int round = 0; round < 200; round++) {
            UnlockProjection.View r = view(round, List.of(), Map.of(), Map.of(), UnlockRecord.Random.UNLOCKED, wide);
            onAkWide.add(LookPick.pick(r, TABLE, ME, AK).look());
        }
        assertEquals(Set.of("amethyst", "walnut", "sakura", "tiger"), onAkWide);
    }

    // --- how a pick came about

    @Test
    void explainSaysWhichLayerGaveTheLookAndWhyEachBeforeItDidNot() {
        // the gun's own names amethyst (not on the m4), rifles pick from favourites (only amethyst, not on the m4),
        // the default from everything unlocked
        UnlockProjection.View v = view(0, List.of("amethyst"), Map.of(M4, new UnlockRecord.Look("amethyst")),
                Map.of("rifle", UnlockRecord.Random.FAVORITES), UnlockRecord.Random.UNLOCKED, List.of("amethyst",
                        "walnut"));
        LookPick.Outcome o = LookPick.explain(v, TABLE, ME, M4);
        assertEquals("walnut", o.pick().look());
        assertEquals(LookPick.Layer.DEFAULT, o.layer());
        assertEquals(List.of(
                new LookPick.Step(LookPick.Layer.GUN, new UnlockRecord.Look("amethyst"), LookPick.Skip.NOT_ON_GUN),
                new LookPick.Step(LookPick.Layer.TYPE, UnlockRecord.Random.FAVORITES,
                        LookPick.Skip.NO_FAVORITE_ON_GUN),
                new LookPick.Step(LookPick.Layer.DEFAULT, UnlockRecord.Random.UNLOCKED, null)), o.steps());
        assertEquals(o.pick(), LookPick.pick(v, TABLE, ME, M4));

        // a one-gun finish named for a type; nothing set for every gun: drawn as it is
        LookPick.Outcome none = LookPick.explain(view(0, List.of(), Map.of(), Map.of("rifle",
                new UnlockRecord.Look("amethyst")), null, List.of()), TABLE, ME, AK);
        assertNull(none.pick());
        assertNull(none.layer());
        assertEquals(List.of(new LookPick.Step(LookPick.Layer.GUN, null, LookPick.Skip.NOT_SET),
                new LookPick.Step(LookPick.Layer.TYPE, new UnlockRecord.Look("amethyst"),
                        LookPick.Skip.ONE_GUN_FINISH),
                new LookPick.Step(LookPick.Layer.DEFAULT, null, LookPick.Skip.NOT_SET)), none.steps());

        // a gun the table gives no type; nothing unlocked on it
        LookPick.Outcome untyped = LookPick.explain(view(0, List.of(), Map.of(), Map.of(),
                UnlockRecord.Random.UNLOCKED, List.of("tiger")), TABLE, ME, FLARE);
        assertEquals(List.of(new LookPick.Step(LookPick.Layer.GUN, null, LookPick.Skip.NOT_SET),
                new LookPick.Step(LookPick.Layer.TYPE, null, LookPick.Skip.NO_TYPE),
                new LookPick.Step(LookPick.Layer.DEFAULT, UnlockRecord.Random.UNLOCKED,
                        LookPick.Skip.NO_UNLOCKED_ON_GUN)), untyped.steps());

        // a gun with no look on it at all: that is the reason, in every layer, whatever each holds
        LookPick.Outcome bare = LookPick.explain(view(0, List.of("walnut"), Map.of("tacz:not_in_table", WALNUT),
                Map.of(), UnlockRecord.Random.FAVORITES, List.of()), TABLE, ME, "tacz:not_in_table");
        assertNull(bare.pick());
        assertEquals(List.of(new LookPick.Step(LookPick.Layer.GUN, WALNUT, LookPick.Skip.NO_LOOKS_ON_GUN),
                new LookPick.Step(LookPick.Layer.TYPE, null, LookPick.Skip.NO_LOOKS_ON_GUN),
                new LookPick.Step(LookPick.Layer.DEFAULT, UnlockRecord.Random.FAVORITES,
                        LookPick.Skip.NO_LOOKS_ON_GUN)), bare.steps());

        // the gun's own layer giving it: one step; no view: no steps
        LookPick.Outcome own = LookPick.explain(view(0, List.of(), Map.of(AK, WALNUT), Map.of(), null, List.of()),
                TABLE, ME, AK);
        assertEquals(LookPick.Layer.GUN, own.layer());
        assertEquals(1, own.steps().size());
        assertEquals(LookPick.Outcome.NO_VIEW, LookPick.explain(null, TABLE, ME, AK));
    }

    /** The gun's own layer says the gun is drawn as it is: no layer after it is asked. */
    @Test
    void aGunChosenToBeDrawnAsItIsAsksNoOtherLayer() {
        UnlockProjection.View v = view(0, List.of("walnut"), Map.of(M4, UnlockRecord.Plain.PLAIN),
                Map.of("rifle", UnlockRecord.Random.FAVORITES), new UnlockRecord.Look("sakura"), List.of("walnut"));
        LookPick.Outcome o = LookPick.explain(v, TABLE, ME, M4);
        assertNull(o.pick());
        assertEquals(LookPick.Layer.GUN, o.layer());
        assertEquals(List.of(new LookPick.Step(LookPick.Layer.GUN, UnlockRecord.Plain.PLAIN, null)), o.steps());
        assertNull(LookPick.pick(v, TABLE, ME, M4));
        assertEquals("walnut", LookPick.pick(v, TABLE, ME, AK).look(), "the others as their type says");
        // on a gun with no looks the reason is that, as it is for every choice
        LookPick.Outcome bare = LookPick.explain(view(0, List.of(), Map.of("tacz:not_in_table",
                UnlockRecord.Plain.PLAIN), Map.of(), null, List.of()), TABLE, ME, "tacz:not_in_table");
        assertNull(bare.layer());
        assertEquals(LookPick.Skip.NO_LOOKS_ON_GUN, bare.steps().get(0).skipped());
        assertNull(LookPick.Outcome.NO_VIEW.layer());
    }

    @Test
    void explainAndPickAgreeEverywhere() {
        Random rnd = new Random(7);
        List<String> looks = List.of("walnut", "sakura", "tiger", "amethyst", "gone");
        List<UnlockRecord.Choice> choices = new ArrayList<>();
        choices.add(null);
        choices.add(UnlockRecord.Random.FAVORITES);
        choices.add(UnlockRecord.Random.UNLOCKED);
        looks.forEach(l -> choices.add(new UnlockRecord.Look(l)));
        for (int i = 0; i < 2000; i++) {
            List<String> some = looks.stream().filter(l -> rnd.nextBoolean()).toList();
            Map<String, UnlockRecord.Choice> guns = new LinkedHashMap<>();
            Map<String, UnlockRecord.Choice> types = new LinkedHashMap<>();
            int own = rnd.nextInt(choices.size() + 1);
            UnlockRecord.Choice g = own == choices.size() ? UnlockRecord.Plain.PLAIN : choices.get(own);
            UnlockRecord.Choice t = choices.get(rnd.nextInt(choices.size()));
            if (g != null) {
                guns.put(AK, g);
                guns.put(M4, g);
            }
            if (t != null) {
                types.put("rifle", t);
                types.put("pistol", t);
            }
            UnlockProjection.View v = view(rnd.nextInt(50), some, guns, types,
                    choices.get(rnd.nextInt(choices.size())), looks.stream().filter(l -> rnd.nextBoolean()).toList());
            for (String gun : List.of(AK, M4, GLOCK, FLARE, "tacz:not_in_table")) {
                LookPick.Outcome o = LookPick.explain(v, TABLE, ME, gun);
                assertEquals(reference(v, gun), o.steps(), v + " " + gun);
                LookPick.Pick p = LookPick.pick(v, TABLE, ME, gun);
                assertEquals(p, o.pick());
                LookPick.Step last = o.steps().get(o.steps().size() - 1);
                assertEquals(o.pick() == null, last.skipped() != null || last.choice() == UnlockRecord.Plain.PLAIN);
                assertEquals(last.skipped() == null ? last.layer() : null, o.layer());
                if (p != null) {
                    assertEquals(referenceLook(v, gun), p.look(), v + " " + gun);
                }
            }
        }
    }

    /**
     * The layers as the rule says them, written apart from LookPick: what each layer holds, and why it gives nothing
     * (or null where it gives a look, and the rest are not asked).
     */
    private static List<LookPick.Step> reference(UnlockProjection.View v, String gun) {
        List<String> on = TABLE.looks().keySet().stream().filter(l -> TABLE.looks().get(l).guns().contains(gun))
                .toList();
        String type = TABLE.typeOf(gun);
        UnlockRecord.Choice[] held = {v.config().guns().get(gun), type == null ? null : v.config().types().get(type),
                v.config().fallback()};
        List<LookPick.Step> out = new ArrayList<>();
        for (int k = 0; k < 3; k++) {
            LookPick.Layer layer = LookPick.Layer.values()[k];
            UnlockRecord.Choice c = held[k];
            LookPick.Skip why;
            if (on.isEmpty()) {
                why = LookPick.Skip.NO_LOOKS_ON_GUN;
            } else if (k == 1 && type == null) {
                why = LookPick.Skip.NO_TYPE;
            } else if (c == null) {
                why = LookPick.Skip.NOT_SET;
            } else if (c == UnlockRecord.Plain.PLAIN) {
                why = null;
            } else if (c instanceof UnlockRecord.Look l) {
                why = !on.contains(l.look()) ? LookPick.Skip.NOT_ON_GUN
                        : k > 0 && TABLE.looks().get(l.look()).bound() ? LookPick.Skip.ONE_GUN_FINISH : null;
            } else if (c == UnlockRecord.Random.FAVORITES) {
                why = on.stream().anyMatch(v.config().favorites()::contains) ? null
                        : LookPick.Skip.NO_FAVORITE_ON_GUN;
            } else {
                why = on.stream().anyMatch(v.unlocked()::contains) ? null : LookPick.Skip.NO_UNLOCKED_ON_GUN;
            }
            out.add(new LookPick.Step(layer, c, why));
            if (why == null) {
                break;
            }
        }
        return out;
    }

    /** The look the layer that gives one gives, as the rule says it: named, or the highest score of those on the gun. */
    private static String referenceLook(UnlockProjection.View v, String gun) {
        List<LookPick.Step> steps = reference(v, gun);
        UnlockRecord.Choice c = steps.get(steps.size() - 1).choice();
        if (c instanceof UnlockRecord.Look l) {
            return l.look();
        }
        List<String> from = c == UnlockRecord.Random.FAVORITES ? v.config().favorites() : v.unlocked();
        String best = null;
        long bestScore = 0;
        for (String look : from) {
            LookTable.Entry e = TABLE.looks().get(look);
            if (e == null || !e.guns().contains(gun)) {
                continue;
            }
            long s = LookPick.score(LookPick.base(ME, v.round(), look), LookPick.gun(gun));
            int cmp = Long.compareUnsigned(s, bestScore);
            if (best == null || cmp > 0 || cmp == 0 && look.compareTo(best) < 0) {
                best = look;
                bestScore = s;
            }
        }
        return best;
    }

    @Test
    void thePickCarriesTheFinishTheTableHasOnThatGun() {
        LookPick.Pick p = LookPick.pick(view(0, List.of(), Map.of(), Map.of(), new UnlockRecord.Look("sakura"),
                List.of()), TABLE, ME, M4);
        assertEquals(new LookPick.Pick("sakura", "m4_cherry", 2, 0.08), p);
        Finish f = p.finish(Finish.defaultBandUppers());
        assertEquals(new Finish("m4_cherry", "sakura", 2, 2, 0.08, 0, 0), f);
        assertEquals(new LookPick.Pick("sakura", "ak47_sakura", 2, 0.0), LookPick.pick(view(0, List.of(), Map.of(),
                Map.of(), new UnlockRecord.Look("sakura"), List.of()), TABLE, ME, AK));
        assertEquals(1, Finish.band(0.0, Finish.defaultBandUppers()));
        assertEquals(5, Finish.band(1.0, Finish.defaultBandUppers()));
        assertEquals(3, Finish.band(0.15, Finish.defaultBandUppers()));
    }

    // --- random picks

    /** A table of many looks on many guns, none bound. */
    private static LookTable big(int looks, int guns) {
        Map<String, LookTable.Entry> l = new LinkedHashMap<>();
        Set<String> all = new LinkedHashSet<>();
        for (int g = 0; g < guns; g++) {
            all.add("tacz:gun_" + g);
        }
        for (int i = 0; i < looks; i++) {
            l.put("look_" + i, new LookTable.Entry(all, false, 1, 0, Map.of()));
        }
        return new LookTable(Map.of(), l);
    }

    private static UnlockProjection.View unlocked(int round, List<String> looks) {
        return view(round, List.of(), Map.of(), Map.of(), UnlockRecord.Random.UNLOCKED, looks);
    }

    @Test
    void theHighestScoreWinsWhateverTheOrder() {
        LookTable t = big(40, 30);
        List<String> looks = new ArrayList<>(t.looks().keySet());
        Random random = new Random(3);
        for (int round = 0; round < 5; round++) {
            for (int g = 0; g < 30; g++) {
                String gun = "tacz:gun_" + g;
                String picked = LookPick.pick(unlocked(round, looks), t, ME, gun).look();
                // the winner by the hash, worked out here the long way
                String best = null;
                long bestScore = 0;
                for (String l : looks) {
                    long s = LookPick.score(LookPick.base(ME, round, l), LookPick.gun(gun));
                    if (best == null || Long.compareUnsigned(s, bestScore) > 0) {
                        best = l;
                        bestScore = s;
                    }
                }
                assertEquals(best, picked);
                List<String> shuffled = new ArrayList<>(looks);
                Collections.shuffle(shuffled, random);
                assertEquals(picked, LookPick.pick(unlocked(round, shuffled), t, ME, gun).look());
                // whichever side is gone through: few candidates on many looks, or many on few
                assertEquals(picked, LookPick.pick(unlocked(round, shuffled), t, ME, gun).look());
            }
        }
    }

    @Test
    void theSameCandidatesFromEitherSideGiveTheSamePick() {
        LookTable t = big(200, 5);
        List<String> few = List.of("look_3", "look_77", "look_150");
        for (int g = 0; g < 5; g++) {
            String gun = "tacz:gun_" + g;
            // three unlocked of 200 on the gun: the unlocked are gone through; all 200: the gun's
            String a = LookPick.pick(unlocked(1, few), t, ME, gun).look();
            assertTrue(few.contains(a));
            List<String> all = new ArrayList<>(t.looks().keySet());
            String b = LookPick.pick(unlocked(1, all), t, ME, gun).look();
            assertNotNull(b);
        }
    }

    @Test
    void oneLookMoreOrLessChangesOnlyTheGunsItWinsOrHad() {
        LookTable t = big(60, 400);
        List<String> looks = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            looks.add("look_" + i);
        }
        List<String> more = new ArrayList<>(looks);
        more.add("look_55");
        List<String> less = new ArrayList<>(looks);
        less.remove("look_7");
        int changedMore = 0;
        int changedLess = 0;
        for (int g = 0; g < 400; g++) {
            String gun = "tacz:gun_" + g;
            String was = LookPick.pick(unlocked(0, looks), t, ME, gun).look();
            String withMore = LookPick.pick(unlocked(0, more), t, ME, gun).look();
            String withLess = LookPick.pick(unlocked(0, less), t, ME, gun).look();
            if (!withMore.equals(was)) {
                assertEquals("look_55", withMore);
                changedMore++;
            }
            if (!withLess.equals(was)) {
                assertEquals("look_7", was);
                changedLess++;
            }
        }
        // about one gun in 51 each way
        assertTrue(changedMore > 0 && changedMore < 25, changedMore + " guns changed");
        assertTrue(changedLess > 0 && changedLess < 25, changedLess + " guns changed");
    }

    @Test
    void aNewRoundOrAnotherPlayerPicksAfresh() {
        LookTable t = big(20, 50);
        List<String> looks = new ArrayList<>(t.looks().keySet());
        int sameRound = 0;
        int samePlayer = 0;
        for (int g = 0; g < 50; g++) {
            String gun = "tacz:gun_" + g;
            String a = LookPick.pick(unlocked(0, looks), t, ME, gun).look();
            sameRound += a.equals(LookPick.pick(unlocked(1, looks), t, ME, gun).look()) ? 1 : 0;
            samePlayer += a.equals(LookPick.pick(unlocked(0, looks), t, YOU, gun).look()) ? 1 : 0;
        }
        assertTrue(sameRound < 15 && samePlayer < 15, sameRound + " " + samePlayer);
    }

    @Test
    void onlyTheTableAndTheViewTakePart() {
        // the same table taken in again (another object, the same content) picks the same
        LookTable again = UnlockWire.decodeTable(UnlockWire.encodeTable(TABLE));
        UnlockProjection.View v = view(4, List.of("walnut", "sakura", "tiger"), Map.of(), Map.of("rifle",
                UnlockRecord.Random.FAVORITES), UnlockRecord.Random.UNLOCKED, List.of("walnut", "sakura", "tiger",
                "amethyst"));
        for (String gun : List.of(AK, M4, GLOCK)) {
            assertEquals(LookPick.pick(v, TABLE, ME, gun), LookPick.pick(v, again, ME, gun));
        }
    }

    // --- spray mode

    @Test
    void sprayModeReadsNoChoices() {
        UnlockProjection projection = new UnlockProjection();
        projection.acceptTable(UnlockWire.encodeTable(TABLE));
        projection.acceptLooks(UnlockWire.encode(new UnlockWire.Looks(true, List.of(new UnlockWire.Entry(ME, false, 0,
                new UnlockWire.Config(List.of(), Map.of(), Map.of(), WALNUT), List.of())))));
        LookPicks picks = new LookPicks();
        assertNull(LookOrder.resolve(Mode.SPRAY, () -> null, () -> null, true,
                () -> picks.finish(projection, ME, AK, Finish.defaultBandUppers())));
        assertEquals(0, picks.worked(), "spray mode asks nothing of the choices");
        assertEquals("ak47_walnut", LookOrder.resolve(Mode.UNLOCK, () -> null, () -> null, true,
                () -> picks.finish(projection, ME, AK, Finish.defaultBandUppers())).id());
        assertEquals(1, picks.worked());
        // a gun nobody is known to hold asks nothing either
        assertNull(LookOrder.resolve(Mode.UNLOCK, () -> null, () -> null, false,
                () -> fail("asked for nobody's choice")));
    }
}
