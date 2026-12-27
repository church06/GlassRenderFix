package dev.rino.doublesidedglass;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.regex.Pattern;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

/**
 * Iris's public API only answers whether a shader pack is active. The optional
 * read-only probe below looks for the actual preprocessed water program, not
 * a file name or an unexpanded #define. No Iris classes in the linkage path.
 */
final class ShaderProbe {
    private static final Pattern CONNECT = Pattern.compile("\\bDoConnectedGlass\\s*\\(\\s*colorP\\s*,");
    private static final Pattern CORNERS = Pattern.compile("\\bglassCornerOffsets\\s*\\[\\s*i\\s*]");
    private boolean available = FabricLoader.getInstance().isModLoaded("iris");
    private WeakReference<Object> lastPack = new WeakReference<>(null);
    private Object lastDimension;
    private RenderMode result = RenderMode.GRID;
    private Method getPack, getDimension, inUse;
    private Object api;

    static RenderMode classify(String fragment) {
        if (!CONNECT.matcher(fragment).find()) return RenderMode.GRID;
        return CORNERS.matcher(fragment).find() ? RenderMode.CONNECTED_WITH_CORNERS : RenderMode.CONNECTED;
    }

    RenderMode inspect(Object dimension) {
        if (!available) return RenderMode.GRID;
        try {
            if (getPack == null) {
                Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
                getPack = iris.getMethod("getCurrentPack");
                getDimension = iris.getMethod("getCurrentDimension");
                Class<?> publicApi = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                api = publicApi.getMethod("getInstance").invoke(null);
                inUse = publicApi.getMethod("isShaderPackInUse");
            }
            Object pack = ((Optional<?>) getPack.invoke(null)).orElse(null);
            if (pack == null || !(boolean) inUse.invoke(api)) return RenderMode.GRID;
            if (lastPack.get() == pack && lastDimension == dimension) return result;
            Object world = getDimension.invoke(null);
            Object programs = pack.getClass().getMethod("getProgramSet", world.getClass()).invoke(pack, world);
            Class<?> ids = Class.forName("net.irisshaders.iris.shaderpack.loading.ProgramId");
            Object water = ids.getField("Water").get(null);
            Optional<?> program = (Optional<?>) programs.getClass().getMethod("get", ids).invoke(programs, water);
            String source = "";
            if (program.isPresent()) {
                Object shader = program.get();
                Optional<?> fragment = (Optional<?>) shader.getClass().getMethod("getFragmentSource").invoke(shader);
                if (fragment.isPresent()) source = (String) fragment.get();
            }
            lastPack = new WeakReference<>(pack);
            lastDimension = dimension;
            result = classify(source);
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            available = false;
            LoggerFactory.getLogger("double_sided_glass").warn("Cannot detect connected glass in Iris. Select a style manually.", e);
            return RenderMode.GRID;
        }
    }
}
