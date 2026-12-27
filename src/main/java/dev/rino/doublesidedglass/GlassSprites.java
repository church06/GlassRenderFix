package dev.rino.doublesidedglass;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.serialization.MapCodec;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.DyeColor;

/** Stitch from the selected pack. No Minecraft images are packaged or written to disk. */
final class GlassSprites implements SpriteSource {
    static final MapCodec<GlassSprites> CODEC = MapCodec.unit(new GlassSprites());
    static final List<Identifier> BLOCKS = blocks();
    private static final Logger LOG = Logger.getLogger("double_sided_glass");

    private static List<Identifier> blocks() {
        var blocks = new ArrayList<Identifier>();
        blocks.add(Identifier.withDefaultNamespace("glass"));
        blocks.add(Identifier.withDefaultNamespace("tinted_glass"));
        for (DyeColor color : DyeColor.values()) {
            blocks.add(Identifier.withDefaultNamespace(color.getName() + "_stained_glass"));
        }
        return List.copyOf(blocks);
    }

    static Identifier variant(Identifier id, int mask) {
        return Identifier.fromNamespaceAndPath("double_sided_glass", "block/" + id.getPath() + "/" + mask);
    }

    static boolean supports(ResourceManager manager, Identifier id) {
        if (FabricLoader.getInstance().isModLoaded("continuity")) return false;
        var base = id.withPrefix("textures/block/");
        // Don't cut an animated texture, an existing connected texture, or only the albedo of a PBR set.
        // Vanilla glass.png.mcmeta sets the mean mipmap strategy, not an animation.
        if (manager.getResource(base.withSuffix(".png.mcmeta"))
                .filter(r -> !r.sourcePackId().equals("vanilla")).isPresent()) return false;
        for (String suffix : List.of("_s.png", "_n.png")) {
            if (manager.getResource(base.withSuffix(suffix)).isPresent()) return false;
        }
        return manager.getResource(base.withSuffix(".png")).isPresent();
    }

    static boolean supportedSize(int w, int h) {
        return w == h && w >= 8 && w <= 32;
    }

    @Override
    public void run(ResourceManager manager, Output output) {
        for (Identifier id : BLOCKS) {
            if (!supports(manager, id)) continue;
            Identifier png = id.withPrefix("textures/block/").withSuffix(".png");
            var resource = manager.getResource(png).orElseThrow();
            try (var stream = resource.open(); var image = NativeImage.read(stream)) {
                var texture = resource.metadata().getSection(TextureMetadataSection.TYPE);
                int n = image.getWidth();
                if (!supportedSize(n, image.getHeight())) continue;
                // Share immutable source pixels between worker tasks; each result owns its NativeImage.
                int[] pixels = image.getPixels();
                for (int mask : Connections.VARIANTS) {
                    Identifier name = variant(id, mask);
                    output.add(name, loader -> build(name, n, pixels, mask, texture));
                }
            } catch (IOException | IllegalArgumentException e) {
                LOG.log(Level.WARNING, "Skipping connected glass sprite " + png, e);
            }
        }
    }

    private static SpriteContents build(Identifier name, int size, int[] pixels, int mask, Optional<TextureMetadataSection> texture) {
        NativeImage image = new NativeImage(size, size, false);
        int middle = (size - 1) / 2;
        int fill = pixels[middle * size + middle];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean join = (Connections.rim(x, y, size) & mask) != 0;
                image.setPixel(x, y, join ? fill : pixels[y * size + x]);
            }
        }
        return new SpriteContents(name, new FrameSize(size, size), image, Optional.empty(), List.of(), texture);
    }

    @Override
    public MapCodec<? extends SpriteSource> codec() {
        return CODEC;
    }
}
