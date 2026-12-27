package dev.rino.glassrenderfix;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

import org.slf4j.LoggerFactory;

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

    /** Import only on first use. The old file remains available to the previous release. */
    static GlassSettings load(Path path) throws IOException {
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return read(path);
        Path legacy = path.resolveSibling("double_sided_glass.properties");
        if (Files.notExists(legacy)) return DEFAULT;

        GlassSettings imported;
        try {
            imported = read(legacy);
        } catch (IOException | IllegalArgumentException e) {
            LoggerFactory.getLogger("glass_render_fix").warn("Unable to import {}, using defaults", legacy, e);
            return DEFAULT;
        }
        try {
            imported.write(path, false);
        } catch (FileAlreadyExistsException e) {
            // Another instance saved its settings while we were reading the legacy file.
            return read(path);
        } catch (IOException e) {
            LoggerFactory.getLogger("glass_render_fix").warn("Cannot save {}. Using {} for this session.", path, legacy, e);
        }
        return imported;
    }

    private static GlassSettings read(Path path) throws IOException {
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
        write(path, true);
    }

    private void write(Path path, boolean replace) throws IOException {
        Files.createDirectories(path.getParent());
        Path pending = Files.createTempFile(path.getParent(), "glass_render_fix", ".tmp");
        try {
            Files.writeString(pending, "enabled=" + enabled + "\nstyle=" + style.name().toLowerCase(java.util.Locale.ROOT) + "\n");
            if (replace) Files.move(pending, path, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(pending, path);
        } finally {
            Files.deleteIfExists(pending);
        }
    }
}
