package dev.rino.doublesidedglass;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

record GlassSettings(boolean enabled, Style style) {
    enum Style {
        AUTO, GRID, CONNECTED;
        Style next() { return values()[(ordinal() + 1) % values().length]; }
        static Style parse(String value) {
            for (Style s : values()) if (s.name().equalsIgnoreCase(value.trim())) return s;
            return AUTO;
        }
    }
    static final GlassSettings DEFAULT = new GlassSettings(true, Style.AUTO);

    GlassSettings toggle() {
        return new GlassSettings(!enabled, style);
    }

    GlassSettings switchStyle() {
        return new GlassSettings(enabled, style.next());
    }

    static GlassSettings read(Path path) throws IOException {
        if (Files.notExists(path)) return DEFAULT;
        Properties p = new Properties();
        try (var in = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            // Properties treats a leading UTF-8 BOM as part of the first key.
            in.mark(1);
            if (in.read() != '\uFEFF') in.reset();
            p.load(in);
        }
        return new GlassSettings(!"false".equalsIgnoreCase(p.getProperty("enabled", "true").trim()),
                Style.parse(p.getProperty("style", "auto")));
    }

    void write(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Path pending = Files.createTempFile(path.getParent(), "double_sided_glass", ".tmp");
        try {
            Files.writeString(pending, "enabled=" + enabled + "\nstyle=" + style.name().toLowerCase(java.util.Locale.ROOT) + "\n");
            Files.move(pending, path, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }
}
