package dev.rino.glassrenderfix;

/** Immutable per-call snapshot for asynchronous terrain workers. */
enum RenderMode {
    OFF, GRID, CONNECTED, CONNECTED_WITH_CORNERS;

    boolean connected() { return this == CONNECTED || this == CONNECTED_WITH_CORNERS; }
    boolean corners() { return this == CONNECTED_WITH_CORNERS; }

    static RenderMode select(GlassSettings settings, RenderMode detected, boolean continuity) {
        if (!settings.enabled()) return OFF;
        if (continuity) return GRID;
        return switch (settings.style()) {
            // Startup and failed probes both report GRID when no shader connection is known.
            case AUTO -> detected == GRID ? CONNECTED_WITH_CORNERS : detected;
            case GRID -> GRID;
            case CONNECTED -> CONNECTED_WITH_CORNERS;
        };
    }
}
