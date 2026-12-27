package dev.rino.doublesidedglass;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.fabricmc.fabric.api.client.rendering.v1.SpriteSourceRegistry;
import net.minecraft.world.level.block.Block;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DoubleSidedGlass implements ClientModInitializer {
    private static final String ID = "double_sided_glass";
    private static final Logger LOGGER = LoggerFactory.getLogger(ID);
    private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve(ID + ".properties");
    // A section worker must see a complete snapshot, including while switching styles.
    static volatile RenderMode mode = RenderMode.GRID;
    private final ShaderProbe shaders = new ShaderProbe();
    private final boolean continuity = FabricLoader.getInstance().isModLoaded("continuity");
    private GlassSettings settings = GlassSettings.DEFAULT;
    private int checkIn;

    @Override
    public void onInitializeClient() {
        try {
            settings = GlassSettings.read(CONFIG);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.warn("Unable to read {}, using defaults", CONFIG, e);
        }
        mode = RenderMode.select(settings, RenderMode.GRID, continuity);
        SpriteSourceRegistry.register(Identifier.fromNamespaceAndPath(ID, "connected"), GlassSprites.CODEC);
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ID, "controls"));
        var toggle = key("toggle", InputConstants.KEY_BACKSLASH, category);
        var style = key("style", InputConstants.KEY_LBRACKET, category);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            GlassSettings next = settings;
            while (toggle.consumeClick()) next = next.toggle();
            while (style.consumeClick()) next = next.switchStyle();
            if (client.player == null || client.level == null) {
                checkIn = 0;
                return;
            }
            if (!next.equals(settings)) change(client, next);
            else if (settings.enabled() && settings.style() == GlassSettings.Style.AUTO && !continuity && --checkIn <= 0) {
                updateMode(client);
            }
        });
        PreparableModelLoadingPlugin.<Map<Block, Boolean>>register(
                (shared, executor) -> CompletableFuture.supplyAsync(() -> targets(shared.resourceManager()), executor),
                (targets, context) -> context.modifyBlockModelAfterBake().register((model, ctx) -> {
                    Boolean supported = targets.get(ctx.state().getBlock());
                    return supported == null ? model : GlassModel.wrap(model,
                            BuiltInRegistries.BLOCK.getKey(ctx.state().getBlock()), supported, ctx.baker());
                }));
    }

    private static KeyMapping key(String suffix, int key, KeyMapping.Category category) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key." + ID + "." + suffix,
                InputConstants.Type.KEYBOARD, key, category));
    }

    private void updateMode(Minecraft client) {
        checkIn = 10;
        var auto = settings.enabled() && settings.style() == GlassSettings.Style.AUTO && !continuity
                ? shaders.inspect(client.level.dimension()) : RenderMode.GRID;
        var next = RenderMode.select(settings, auto, continuity);
        if (next != mode) {
            mode = next;
            // Same entry point as F3+A in 26.3. Do not reload textures, models or shaders.
            client.levelExtractor.allChanged();
        }
    }

    private void change(Minecraft client, GlassSettings next) {
        settings = next;
        boolean saved = true;
        try {
            next.write(CONFIG);
        } catch (IOException e) {
            saved = false;
            LOGGER.warn("Unable to save {}", CONFIG, e);
        }
        updateMode(client);
        var message = Component.translatable("message." + ID + (next.enabled() ? ".on" : ".off"));
        message.append(Component.translatable("message." + ID + "." + next.style().name().toLowerCase(java.util.Locale.ROOT)));
        if (next.enabled() && continuity && next.style() != GlassSettings.Style.GRID) {
            message.append(Component.translatable("message." + ID + ".continuity"));
        }
        if (!saved) message.append(Component.translatable("message." + ID + ".unsaved"));
        client.player.sendOverlayMessage(message);
    }

    static Map<Block, Boolean> targets(ResourceManager manager) {
        Map<Block, Boolean> result = new HashMap<>();
        for (Identifier id : GlassSprites.BLOCKS) {
            BuiltInRegistries.BLOCK.getOptional(id).ifPresent(block -> result.put(block, GlassSprites.supports(manager, id)));
        }
        return Map.copyOf(result);
    }
}
