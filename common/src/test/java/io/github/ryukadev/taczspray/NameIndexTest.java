package io.github.ryukadev.taczspray;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NameIndexTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void aNameGoesToWhoeverJoinedUnderItLast() {
        NameIndex i = new NameIndex();
        i.put(A, "Foo", 100);
        i.put(B, "Foo", 200);
        assertEquals(B, i.find("Foo"));
        assertTrue(i.owns("Foo", B));
        assertFalse(i.owns("Foo", A));
        // A renamed: their old name is still B's
        i.put(A, "Bar", 300);
        assertEquals(A, i.find("Bar"));
        assertEquals(B, i.find("Foo"));
        // an older join does not undo a newer one
        i.put(A, "Old", 50);
        assertEquals("Bar", i.get(A).name());
    }

    @Test
    void namesMatchAsWrittenAndATieIsNobody() {
        NameIndex i = new NameIndex();
        i.put(A, "Steve", 100);
        i.put(B, "steve", 100);
        assertEquals(A, i.find("Steve"));
        assertNull(i.find("STEVE"));
        assertNull(i.findIgnoringCase("STEVE"));
        i.put(B, "Other", 200);
        assertEquals(A, i.findIgnoringCase("stevE"));
        NameIndex tie = new NameIndex();
        tie.put(A, "Foo", 5);
        tie.put(B, "Foo", 5);
        assertNull(tie.find("Foo"));
        assertTrue(tie.ambiguous("Foo"));
    }

    @Test
    void readsBackWhatItWritesAndLeavesOutWhatDoesNotRead() {
        NameIndex i = new NameIndex();
        i.put(A, "Foo", 100);
        i.put(B, ".Bedrock", 7);
        i.put(B, "", 9);
        NameIndex back = NameIndex.parse(i.format() + "junk\nnot-a-uuid\tX\t1\n" + A + "\tBad Name\t1\n"
                + A + "\tFoo\t-1\n");
        assertEquals(i.format(), back.format());
        assertEquals(2, back.size());
    }
}
