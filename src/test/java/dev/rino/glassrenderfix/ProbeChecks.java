package dev.rino.glassrenderfix;

import java.util.Optional;

/** Exercise the reflective path without loading Fabric or requiring Iris in the build. */
final class ProbeChecks {
    static void run() {
        var probe = new ShaderProbe(name -> switch (name) {
            case "net.irisshaders.iris.Iris", "net.irisshaders.iris.api.v0.IrisApi",
                 "net.irisshaders.iris.shaderpack.loading.ProgramId" -> Fixture.class;
            default -> throw new AssertionError(name);
        });
        var dimension = new Object();
        expectFallback(new ShaderProbe(null), dimension); // Iris not installed
        expectFallback(probe, null);
        assert Fixture.attempts == 0;
        // getInstance throws once, then returns null. Neither attempt may publish partial bindings.
        expectFallback(probe, dimension);
        expectFallback(probe, dimension);
        assert probe.inspect(dimension) == RenderMode.CONNECTED;
        assert Fixture.attempts == 3;
        Fixture.world = null;
        expectFallback(probe, dimension);
        Fixture.world = "overworld";
        assert probe.inspect(dimension) == RenderMode.CONNECTED;
        assert Fixture.reads == 1;

        Fixture.reloading = true;
        var next = new Object();
        expectFallback(probe, next);
        Fixture.reloading = false;
        assert probe.inspect(next) == RenderMode.CONNECTED;
        assert Fixture.reads == 3;

        // The initial selection must survive repeated checks with no active connection.
        var other = new Object();
        Fixture.pack = Optional.empty();
        expectFallback(probe, other);
        Fixture.pack = Optional.of(Fixture.Water);
        Fixture.inUse = false;
        expectFallback(probe, other);
        assert Fixture.reads == 3;
        Fixture.inUse = true;
        Fixture.source = "void main() {}";
        for (int i = 0; i < 20; i++) expectFallback(probe, other);
        assert Fixture.reads == 4; // Cached result for this pack and dimension.

        // Only real class or method lookup failures disable future attempts.
        int[] calls = {0};
        var missingClass = new ShaderProbe(name -> {
            calls[0]++;
            throw new ClassNotFoundException(name);
        });
        expectFallback(missingClass, dimension);
        expectFallback(missingClass, dimension);
        assert calls[0] == 1;
        var missingMethod = new ShaderProbe(name -> {
            calls[0]++;
            return Object.class;
        });
        expectFallback(missingMethod, dimension);
        int afterFirst = calls[0];
        assert afterFirst > 1;
        expectFallback(missingMethod, dimension);
        assert calls[0] == afterFirst;
    }

    private static void expectFallback(ShaderProbe probe, Object dimension) {
        var detected = probe.inspect(dimension);
        assert detected == RenderMode.GRID;
        assert RenderMode.select(GlassSettings.DEFAULT, detected, false) == RenderMode.CONNECTED_WITH_CORNERS;
    }

    public static final class Fixture {
        public static final Fixture Water = new Fixture();
        static int attempts, reads;
        static boolean reloading;
        static Optional<Fixture> pack = Optional.of(Water);
        static boolean inUse = true;
        static String source = "DoConnectedGlass(colorP, color)";
        static String world = "overworld";

        public static Fixture getInstance() {
            return switch (++attempts) {
                case 1 -> throw new IllegalStateException("API not initialized");
                case 2 -> null;
                default -> Water;
            };
        }

        public static Optional<Fixture> getCurrentPack() { return pack; }
        public static String getCurrentDimension() { return world; }
        public boolean isShaderPackInUse() { return inUse; }
        public Fixture getProgramSet(String id) { return this; }
        public Optional<Fixture> get(Fixture id) { return Optional.of(id); }
        public Optional<String> getFragmentSource() {
            reads++;
            if (reloading) throw new IllegalStateException("Shader pack reloading");
            return Optional.of(source);
        }
    }
}
