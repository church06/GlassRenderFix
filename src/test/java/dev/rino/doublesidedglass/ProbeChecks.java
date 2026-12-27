package dev.rino.doublesidedglass;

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
        assert probe.inspect(null) == RenderMode.GRID;
        assert Fixture.attempts == 0;
        // getInstance throws once, then returns null. Neither attempt may publish partial bindings.
        assert probe.inspect(dimension) == RenderMode.GRID;
        assert probe.inspect(dimension) == RenderMode.GRID;
        assert probe.inspect(dimension) == RenderMode.CONNECTED;
        assert Fixture.attempts == 3;
        Fixture.world = null;
        assert probe.inspect(dimension) == RenderMode.GRID;
        Fixture.world = "overworld";
        assert probe.inspect(dimension) == RenderMode.CONNECTED;
        assert Fixture.reads == 1;

        Fixture.reloading = true;
        var next = new Object();
        assert probe.inspect(next) == RenderMode.GRID;
        Fixture.reloading = false;
        assert probe.inspect(next) == RenderMode.CONNECTED;
        assert Fixture.reads == 3;

        // Only real class or method lookup failures disable future attempts.
        int[] calls = {0};
        var missingClass = new ShaderProbe(name -> {
            calls[0]++;
            throw new ClassNotFoundException(name);
        });
        assert missingClass.inspect(dimension) == RenderMode.GRID;
        assert missingClass.inspect(dimension) == RenderMode.GRID;
        assert calls[0] == 1;
        var missingMethod = new ShaderProbe(name -> {
            calls[0]++;
            return Object.class;
        });
        assert missingMethod.inspect(dimension) == RenderMode.GRID;
        int afterFirst = calls[0];
        assert afterFirst > 1;
        assert missingMethod.inspect(dimension) == RenderMode.GRID;
        assert calls[0] == afterFirst;
    }

    public static final class Fixture {
        public static final Fixture Water = new Fixture();
        static int attempts, reads;
        static boolean reloading;
        static String world = "overworld";

        public static Fixture getInstance() {
            return switch (++attempts) {
                case 1 -> throw new IllegalStateException("API not initialized");
                case 2 -> null;
                default -> Water;
            };
        }

        public static Optional<Fixture> getCurrentPack() { return Optional.of(Water); }
        public static String getCurrentDimension() { return world; }
        public boolean isShaderPackInUse() { return true; }
        public Fixture getProgramSet(String id) { return this; }
        public Optional<Fixture> get(Fixture id) { return Optional.of(id); }
        public Optional<String> getFragmentSource() {
            reads++;
            if (reloading) throw new IllegalStateException("Shader pack reloading");
            return Optional.of("DoConnectedGlass(colorP, color)");
        }
    }
}
