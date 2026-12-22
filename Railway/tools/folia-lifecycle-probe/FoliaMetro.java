package org.cubexmc.railwayprobe;

import org.cubexmc.metro.Metro;

/**
 * Build-only Folia lifecycle probe main class.
 *
 * The release candidate aborts on Folia (PLAN RW-R01). This subclass overrides only the
 * protected gate so the real {@link Metro} lifecycle can be exercised by the companion
 * probe plugin. It is packaged into a patched copy of the candidate jar under
 * {@code Railway/build/} and never into the release artifact.
 */
public final class FoliaMetro extends Metro {
    @Override
    protected String foliaUnsupportedReason() {
        return null;
    }
}
