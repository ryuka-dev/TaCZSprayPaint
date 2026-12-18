package io.github.ryukadev.taczspray.client.region;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.List;

/**
 * How much room the heap has for regions being generated: the heap's limit less what the last collections left in it
 * and a share kept for the game. Only decides when a region is generated, never what: nothing it says is kept.
 */
public class HeapWatch {
    /** What the game keeps for itself: this much at least, or this share of the heap's limit. */
    static final long KEEP_BYTES = 512L << 20;
    static final int KEEP_PERCENT = 25;
    /** Past this share of the heap's limit left after a collection, the least wanted region gives way. */
    static final int PRESSED_PERCENT = 88;

    private final List<MemoryPoolMXBean> pools;
    private final long max;

    public HeapWatch() {
        this(ManagementFactory.getMemoryPoolMXBeans().stream().filter(p -> p.getType() == MemoryType.HEAP).toList(),
                Runtime.getRuntime().maxMemory());
    }

    HeapWatch(List<MemoryPoolMXBean> pools, long max) {
        this.pools = pools;
        this.max = max;
    }

    /** What the heap held after the collections last seen (each pool after its own last), in bytes. */
    public long afterCollection() {
        long total = 0;
        for (MemoryPoolMXBean p : pools) {
            MemoryUsage u = p.getCollectionUsage();
            if (u != null) {
                total += u.getUsed();
            }
        }
        return total;
    }

    /** The bytes regions being generated may take together now. */
    public long room() {
        if (max == Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        long keep = Math.max(KEEP_BYTES, max / 100 * KEEP_PERCENT);
        return Math.max(0, max - afterCollection() - keep);
    }

    /** The heap is near full even after collecting: the least wanted region should give way. */
    public boolean pressed() {
        return max != Long.MAX_VALUE && afterCollection() > max / 100 * PRESSED_PERCENT;
    }
}
