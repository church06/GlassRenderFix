package dev.rino.doublesidedglass;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.ShadeMode;
import net.fabricmc.fabric.api.client.renderer.v1.model.FabricBlockStateModel;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.dispatch.SingleVariant;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.SimpleModelWrapper;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Only wraps standard, single-layer cube models. Original faces and non-terrain parts remain intact. */
final class GlassModel implements BlockStateModel, FabricBlockStateModel {
    private static final float INSET = 1f / 512;
    private static final Direction[] SIDES = Direction.values();
    private final BlockStateModel original;
    private final Face[] faces = new Face[6];
    private final Block matchingPane;
    private final TriState ao;
    private final boolean supportsConnections;

    static BlockStateModel wrap(BlockStateModel model, Identifier id, boolean allowConnections, ModelBaker baker) {
        if (model == null || model.getClass() != SingleVariant.class) return model;
        List<BlockStateModelPart> parts = new ArrayList<>(1);
        model.collectParts(RandomSource.create(0), parts);
        if (parts.size() != 1 || !(parts.getFirst() instanceof SimpleModelWrapper part)
                || !part.getQuads(null).isEmpty()) return model;

        TextureAtlasSprite sprite = part.particleMaterial().sprite();
        for (Direction side : SIDES) {
            var quads = part.getQuads(side);
            if (quads.size() != 1 || !standard(quads.getFirst(), side, sprite)) return model;
        }
        var contents = sprite.contents();
        boolean variants = allowConnections && !sprite.isAnimated()
                && contents.name().equals(id.withPrefix("block/"))
                && GlassSprites.supportedSize(contents.width(), contents.height());
        return new GlassModel(model, id, part, variants, baker);
    }

    private static boolean standard(BakedQuad q, Direction side, TextureAtlasSprite sprite) {
        if (q.direction() != side || q.materialInfo().sprite() != sprite) return false;
        for (int i = 0; i < 4; i++) {
            Vector3fc p = q.position(i);
            float u = (UVPair.unpackU(q.packedUV(i)) - sprite.getU0()) / (sprite.getU1() - sprite.getU0());
            float v = (UVPair.unpackV(q.packedUV(i)) - sprite.getV0()) / (sprite.getV1() - sprite.getV0());
            if (Math.abs(u - (i >= 2 ? 1 : 0)) > 0.01f || Math.abs(v - (i == 1 || i == 2 ? 1 : 0)) > 0.01f) return false;
            if (Math.abs(p.x() - .5f) != .5f || Math.abs(p.y() - .5f) != .5f || Math.abs(p.z() - .5f) != .5f
                    || (p.x() - .5f) * side.getStepX() + (p.y() - .5f) * side.getStepY()
                    + (p.z() - .5f) * side.getStepZ() != .5f) return false;
        }
        return true;
    }

    private GlassModel(BlockStateModel original, Identifier id, SimpleModelWrapper part, boolean variants, ModelBaker baker) {
        this.original = original;
        ao = part.useAmbientOcclusion() ? TriState.DEFAULT : TriState.FALSE;
        // Complementary groups only stained panes with their full block of the same color.
        matchingPane = id.getPath().endsWith("_stained_glass")
                ? BuiltInRegistries.BLOCK.getOptional(id.withSuffix("_pane")).orElse(null) : null;
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[256];
        sprites[0] = part.particleMaterial().sprite();
        if (variants) {
            for (int mask : Connections.VARIANTS) {
                var name = GlassSprites.variant(id, mask);
                var sprite = baker.materials().get(new Material(name, true), id::toString).sprite();
                if (!sprite.contents().name().equals(name)) {
                    variants = false;
                    break;
                }
                sprites[mask] = sprite;
            }
        }
        supportsConnections = variants;
        for (Direction side : SIDES) faces[side.ordinal()] = new Face(part.getQuads(side).getFirst(), sprites, variants);
    }

    @Override
    public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos,
                          BlockState state, RandomSource random, Predicate<Direction> culled) {
        RenderMode mode = DoubleSidedGlass.mode;
        boolean connect = supportsConnections && mode.connected();
        var cursor = connect ? new BlockPos.MutableBlockPos() : null;
        for (Face face : faces) {
            Direction side = face.front.direction();
            if (culled.test(side)) continue;
            emit(emitter, side, face.front);
            if (mode == RenderMode.OFF) continue;
            int mask = connect ? face.neighbors(level, pos, cursor, state.getBlock(), matchingPane, mode.corners()) : 0;
            // The winding changes. The culling group stays on the original side.
            emit(emitter, side, face.back[mask]);
        }
    }

    private void emit(QuadEmitter out, Direction side, BakedQuad quad) {
        out.cullFace(side).fromBakedQuad(quad).ambientOcclusion(ao).shadeMode(ShadeMode.VANILLA).emit();
    }

    @Override public void collectParts(RandomSource random, List<BlockStateModelPart> parts) {
        original.collectParts(random, parts);
    }
    @Override public Material.Baked particleMaterial() { return original.particleMaterial(); }
    @Override public int materialFlags() { return original.materialFlags(); }

    private static final class Face {
        private final BakedQuad front;
        private final BakedQuad[] back;
        private final BlockPos[] offsets = new BlockPos[8];

        Face(BakedQuad front, TextureAtlasSprite[] sprites, boolean variants) {
            this.front = front;
            back = new BakedQuad[variants ? 256 : 1];
            Direction d = front.direction();
            var u = new Vector3f(front.position3()).sub(front.position0());
            var v = new Vector3f(front.position1()).sub(front.position0());
            int[] xs = {0, 1, 1, 1, 0, -1, -1, -1};
            int[] ys = {-1, -1, 0, 1, 1, 1, 0, -1};
            for (int i = 0; i < 8; i++) {
                var p = new Vector3f(u).mul(xs[i]).fma(ys[i], v);
                offsets[i] = new BlockPos((int)p.x(), (int)p.y(), (int)p.z());
            }
            Vector3fc[] p = new Vector3fc[4];
            for (int i = 0; i < 4; i++) {
                p[i] = new Vector3f(front.position(i)).add(-INSET * d.getStepX(), -INSET * d.getStepY(), -INSET * d.getStepZ());
            }
            var m = front.materialInfo();
            for (int i = 0; i < back.length; i++) {
                var s = sprites[i];
                if (s == null) continue;
                var info = i == 0 ? m : new BakedQuad.MaterialInfo(s, m.layer(), m.itemRenderType(), m.itemGlintRenderType(),
                        m.itemGlintSpecialRenderType(), m.tintIndex(), m.shadeDirectionOverride(), m.lightEmission());
                back[i] = new BakedQuad(p[0], p[3], p[2], p[1],
                        UVPair.pack(s.getU0(), s.getV0()), UVPair.pack(s.getU1(), s.getV0()),
                        UVPair.pack(s.getU1(), s.getV1()), UVPair.pack(s.getU0(), s.getV1()), d.getOpposite(), info);
            }
        }

        int neighbors(BlockAndTintGetter level, BlockPos pos, BlockPos.MutableBlockPos cursor,
                      Block block, Block pane, boolean corners) {
            int mask = 0;
            for (int i = 0; i < 8; i += 2) {
                Block neighbor = level.getBlockState(cursor.setWithOffset(pos, offsets[i])).getBlock();
                if (neighbor == block || neighbor == pane) mask |= 1 << i;
            }
            int joined = Connections.normalize(mask, false);
            if (!corners) return joined;
            for (int i = 1; i < 8; i += 2) {
                if ((joined & (1 << i)) == 0) continue;
                Block neighbor = level.getBlockState(cursor.setWithOffset(pos, offsets[i])).getBlock();
                if (neighbor == block || neighbor == pane) mask |= 1 << i;
            }
            return mask;
        }
    }
}
