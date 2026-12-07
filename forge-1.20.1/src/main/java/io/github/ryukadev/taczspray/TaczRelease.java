package io.github.ryukadev.taczspray;

import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.util.Collection;

/**
 * The installed TaCZ's version, for choosing a finish's texels: the default gun pack's models differ between releases,
 * so a finish can have texels per release family ({@link ReleaseFamily}). The client draws by it; the server checks a
 * painted finish against it ({@link Layouts}).
 */
public final class TaczRelease {
    private static String version;

    private TaczRelease() {
    }

    /** The installed TaCZ's version numbers ("1.1.8" for 1.1.8-hotfix2), or "0" when it cannot be read. */
    public static String version() {
        if (version == null) {
            version = ModList.get().getModContainerById("tacz")
                    .map(c -> ReleaseFamily.numbers(c.getModInfo().getVersion().toString()))
                    .orElse("0");
        }
        return version;
    }

    /** The offered family the installed TaCZ belongs to, or null when it has none. */
    @Nullable
    public static String choose(Collection<String> offered) {
        return ReleaseFamily.choose(offered, version());
    }
}
