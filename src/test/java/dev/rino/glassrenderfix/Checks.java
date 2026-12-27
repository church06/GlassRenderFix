package dev.rino.glassrenderfix;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Run with -ea via build.py, without a Minecraft window. */
public final class Checks {
    public static void main(String[] args) throws Exception {
        testMasks();
        testPreferences();
        testMigration();
        testDetection();
        ProbeChecks.run();
        System.out.println("PASS: 256 neighbor masks, shadow samples, preferences, UTF-8 BOM, legacy migration, auto fallback, manual styles, Continuity and Iris recovery");
    }

    private static void testMasks() {
        Set<Integer> unique = new HashSet<>();
        int[] rim = {1, 2, 4, 8, 16, 32, 64, 128};
        for (int neighbors = 0; neighbors < 256; neighbors++) {
            int n = Connections.normalize(neighbors, true);
            int easy = Connections.normalize(neighbors, false);
            unique.add(n);
            assert (n & 85) == (neighbors & 85);
            assert (n & ~neighbors) == 0;
            assert Connections.normalize(n, true) == n;
            assert Connections.normalize(easy, true) == easy;
            for (int i = 1; i < 8; i += 2) {
                int both = rim[i - 1] | rim[(i + 1) % 8];
                boolean adjacent = (neighbors & both) == both;
                assert ((n & rim[i]) != 0) == (adjacent && (neighbors & rim[i]) != 0);
                assert ((easy & rim[i]) != 0) == adjacent;
            }
        }
        assert unique.size() == 47;
        assert unique.remove(0);
        for (int id : Connections.VARIANTS) assert unique.remove(id);
        assert unique.isEmpty();
        for (int size : new int[]{8, 16, 32}) {
            int[] counts = new int[256];
            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) counts[Connections.rim(x, y, size)]++;
            }
            assert counts[0] == (size - 2) * (size - 2);
            for (int i = 0; i < 8; i++) assert counts[rim[i]] == (i % 2 == 0 ? size - 2 : 1);
            assert Connections.rim(0, 0, size) == 128;
            assert Connections.rim(size - 1, 0, size) == 2;
            assert Connections.rim(size - 1, size - 1, size) == 8;
            assert Connections.rim(0, size - 1, size) == 32;
            int shadow = (int)(size * 0.4375 - 1.e-5);
            assert Connections.rim(shadow, shadow, size) == 0;
        }
    }

    private static void testPreferences() throws Exception {
        Path file = Path.of("test-config", "glass_render_fix.properties");
        GlassSettings defaults = GlassSettings.load(file);
        assert Files.notExists(file);
        assert defaults.enabled() && defaults.style() == GlassSettings.Style.AUTO;
        GlassSettings changed = defaults.switchStyle().switchStyle().toggle();
        assert !changed.enabled() && changed.style() == GlassSettings.Style.CONNECTED;
        changed.write(file);
        GlassSettings restored = GlassSettings.load(file);
        assert changed.equals(restored);
        assert RenderMode.select(restored, RenderMode.CONNECTED, false) == RenderMode.OFF;
        assert RenderMode.select(restored.toggle(), RenderMode.GRID, false) == RenderMode.CONNECTED_WITH_CORNERS;
        assert RenderMode.select(restored.toggle(), RenderMode.CONNECTED, true) == RenderMode.GRID;
        assert restored.toggle().switchStyle().equals(defaults);
        Files.writeString(file, "\uFEFFenabled=false\r\nstyle=connected\r\n");
        assert GlassSettings.load(file).equals(changed);
        Files.writeString(file, "\uFEFFstyle=connected\nenabled=false");
        assert GlassSettings.load(file).equals(changed);
        Files.writeString(file, "");
        assert GlassSettings.load(file).equals(defaults);
        Files.writeString(file, "\uFEFF");
        assert GlassSettings.load(file).equals(defaults);
        Files.writeString(file, "enabled=xxx\nstyle=unknown\n");
        assert GlassSettings.load(file).equals(defaults);
    }

    private static void testMigration() throws Exception {
        for (var style : GlassSettings.Style.values()) {
            for (boolean enabled : new boolean[]{true, false}) {
                Path dir = Files.createDirectories(Path.of("upgrade", style + "-" + enabled));
                Path old = dir.resolve("double_sided_glass.properties");
                Path current = dir.resolve("glass_render_fix.properties");
                String original = "\uFEFFenabled=" + enabled + "\r\nstyle=" + style + "\r\n";
                Files.writeString(old, original);
                var expected = new GlassSettings(enabled, style);
                assert GlassSettings.load(current).equals(expected);
                assert Files.isRegularFile(current);
                assert GlassSettings.load(current).equals(expected);
                var changed = expected.toggle().switchStyle();
                changed.write(current);
                assert GlassSettings.load(current).equals(changed);
                assert Files.readString(old).equals(original);
            }
        }
        Path dir = Files.createDirectories(Path.of("upgrade", "bad"));
        Path old = dir.resolve("double_sided_glass.properties");
        Path current = dir.resolve("glass_render_fix.properties");
        Files.writeString(old, "style=\\uZZZZ");
        assert GlassSettings.load(current).equals(GlassSettings.DEFAULT);
        assert Files.notExists(current);
        Files.writeString(old, "enabled=false\nstyle=grid\n");
        assert GlassSettings.load(current).equals(new GlassSettings(false, GlassSettings.Style.GRID));
        assert Files.isRegularFile(current);
    }

    private static void testDetection() {
        assert ShaderProbe.classify("void DoConnectedGlass(inout vec4 colorP, ...);") == RenderMode.GRID;
        assert ShaderProbe.classify("DoConnectedGlass ( colorP, color )") == RenderMode.CONNECTED;
        var special = "DoConnectedGlass(colorP, color); someValue = glassCornerOffsets[ i ];";
        assert ShaderProbe.classify(special) == RenderMode.CONNECTED_WITH_CORNERS;
        var auto = GlassSettings.DEFAULT;
        var grid = auto.switchStyle();
        var connected = grid.switchStyle();
        assert RenderMode.select(auto, RenderMode.OFF, false) == RenderMode.OFF;
        assert RenderMode.select(auto, RenderMode.GRID, false) == RenderMode.CONNECTED_WITH_CORNERS;
        assert RenderMode.select(auto, RenderMode.CONNECTED, false) == RenderMode.CONNECTED;
        assert RenderMode.select(auto, RenderMode.CONNECTED_WITH_CORNERS, false) == RenderMode.CONNECTED_WITH_CORNERS;
        for (RenderMode detected : RenderMode.values()) {
            assert RenderMode.select(grid, detected, false) == RenderMode.GRID;
            assert RenderMode.select(connected, detected, false) == RenderMode.CONNECTED_WITH_CORNERS;
            for (var settings : new GlassSettings[]{auto, grid, connected}) {
                assert RenderMode.select(settings, detected, true) == RenderMode.GRID;
                assert RenderMode.select(settings.toggle(), detected, false) == RenderMode.OFF;
                assert RenderMode.select(settings.toggle(), detected, true) == RenderMode.OFF;
            }
        }
    }
}
