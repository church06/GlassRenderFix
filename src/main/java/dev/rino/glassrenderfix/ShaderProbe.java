package dev.rino.glassrenderfix;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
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
    private ClassLookup classes;
    private IrisAccess iris;
    private long nextWarning;
    private WeakReference<Object> lastPack = new WeakReference<>(null);
    private Object lastDimension;
    private RenderMode result = RenderMode.GRID;

    @FunctionalInterface
    interface ClassLookup {
        Class<?> find(String name) throws ClassNotFoundException;
    }

    ShaderProbe() {
        this(FabricLoader.getInstance().isModLoaded("iris") ? Class::forName : null);
    }

    ShaderProbe(ClassLookup classes) {
        this.classes = classes;
    }

    // Publish the bindings together. Iris may not have an API instance yet during a reload.
    private record IrisAccess(Method getPack, Method getDimension, Method inUse, Object api) {
        static IrisAccess resolve(ClassLookup classes) throws ReflectiveOperationException {
            Class<?> iris = classes.find("net.irisshaders.iris.Iris");
            Class<?> api = classes.find("net.irisshaders.iris.api.v0.IrisApi");
            Method pack = iris.getMethod("getCurrentPack");
            Method dimension = iris.getMethod("getCurrentDimension");
            Method inUse = api.getMethod("isShaderPackInUse");
            Object instance = api.getMethod("getInstance").invoke(null);
            return instance == null ? null : new IrisAccess(pack, dimension, inUse, instance);
        }
    }

    static RenderMode classify(String fragment) {
        if (!CONNECT.matcher(fragment).find()) return RenderMode.GRID;
        return CORNERS.matcher(fragment).find() ? RenderMode.CONNECTED_WITH_CORNERS : RenderMode.CONNECTED;
    }

    RenderMode inspect(Object dimension) {
        if (classes == null || dimension == null) return RenderMode.GRID;
        try {
            if (iris == null) iris = IrisAccess.resolve(classes);
            if (iris == null) return RenderMode.GRID;
            Object pack = ((Optional<?>) iris.getPack.invoke(null)).orElse(null);
            if (pack == null || !(boolean) iris.inUse.invoke(iris.api)) return RenderMode.GRID;
            Object world = iris.getDimension.invoke(null);
            if (world == null) return RenderMode.GRID;
            if (lastPack.get() == pack && lastDimension == dimension) return result;
            Object programs = pack.getClass().getMethod("getProgramSet", world.getClass()).invoke(pack, world);
            Class<?> ids = classes.find("net.irisshaders.iris.shaderpack.loading.ProgramId");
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
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            classes = null;
            LoggerFactory.getLogger("glass_render_fix").warn("Missing Iris API. Shader detection disabled for this session.", e);
            return RenderMode.GRID;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // A failed invocation can be transient. Reacquire the API and retry on the next probe.
            iris = null;
            lastPack.clear();
            long now = System.nanoTime();
            if (nextWarning == 0 || now - nextWarning >= 0) {
                nextWarning = now + TimeUnit.MINUTES.toNanos(1);
                LoggerFactory.getLogger("glass_render_fix").warn("Cannot inspect Iris right now. Retrying on the next check.", e);
            }
            return RenderMode.GRID;
        }
    }
}
