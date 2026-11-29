package mods.eln.client.render;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import mods.eln.node.voxel.VoxelGeometry;
import mods.eln.node.voxel.VoxelNodeEntity;
import mods.eln.node.voxel.VoxelPart;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.IDynamicBakedModel;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.geometry.IGeometryBakingContext;
import net.neoforged.neoforge.client.model.geometry.IGeometryLoader;
import net.neoforged.neoforge.client.model.geometry.IUnbakedGeometry;
import net.neoforged.neoforge.client.model.pipeline.QuadBakingVertexConsumer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The voxel node's block model (notes/cables/PLAN.md step 8): its parts (from the block entity's model data) baked
 * into the chunk mesh by VoxelGeometry, instead of drawn every frame. 1.21.1: a geometry loader ("loader":
 * "eln:voxel_node" in models/block/voxel_node.json) and a dynamic baked model.
 */
public final class VoxelModel implements IDynamicBakedModel {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("eln", "voxel_node");

    public static final class Loader implements IGeometryLoader<Unbaked> {
        public static final Loader INSTANCE = new Loader();

        @Override
        public Unbaked read(JsonObject json, JsonDeserializationContext ctx) {
            return new Unbaked();
        }
    }

    public static final class Unbaked implements IUnbakedGeometry<Unbaked> {
        @Override
        public BakedModel bake(IGeometryBakingContext context, ModelBaker baker, Function<Material, TextureAtlasSprite> spriteGetter,
                               ModelState modelState, ItemOverrides overrides) {
            // every sprite the geometry uses, resolved now (the mesher runs on worker threads)
            Map<ResourceLocation, TextureAtlasSprite> sprites = new HashMap<>();
            for (ResourceLocation id : VoxelGeometry.PIPE) sprites.put(id, spriteGetter.apply(new Material(TextureAtlas.LOCATION_BLOCKS, id)));
            for (int t = 0; t < mods.eln.node.voxel.CablePart.TIERS.length; t++) {
                ResourceLocation id = VoxelGeometry.cableSprite(t);
                sprites.computeIfAbsent(id, k -> spriteGetter.apply(new Material(TextureAtlas.LOCATION_BLOCKS, k)));
            }
            return new VoxelModel(sprites, sprites.get(VoxelGeometry.PIPE[0]));
        }
    }

    private final Map<ResourceLocation, TextureAtlasSprite> sprites;
    private final TextureAtlasSprite particle;

    VoxelModel(Map<ResourceLocation, TextureAtlasSprite> sprites, TextureAtlasSprite particle) {
        this.sprites = sprites;
        this.particle = particle;
    }

    /** The quads of one parts list by cull face (null key: unculled), kept for the seven getQuads calls of a mesh. */
    private record Baked(List<VoxelPart> parts, float[] lugs, Map<Direction, List<BakedQuad>> culled, List<BakedQuad> unculled) {
    }

    private static final ThreadLocal<Baked> LAST = new ThreadLocal<>();

    private Baked bake(List<VoxelPart> ps, float[] lugs) {
        Baked last = LAST.get();
        if (last != null && last.parts == ps && last.lugs == lugs) return last;
        Map<Direction, List<BakedQuad>> culled = new EnumMap<>(Direction.class);
        List<BakedQuad> unculled = new ArrayList<>();
        for (VoxelGeometry.Quad g : VoxelGeometry.of(ps, lugs)) {
            TextureAtlasSprite sprite = sprites.getOrDefault(g.sprite(), particle);
            QuadBakingVertexConsumer b = new QuadBakingVertexConsumer();
            b.setSprite(sprite);
            b.setTintIndex(-1);
            b.setShade(true);
            b.setHasAmbientOcclusion(true);
            float[] n = normal(g.xyz());
            b.setDirection(Direction.getNearest(n[0], n[1], n[2]));
            int argb = g.argb();
            for (int i = 0; i < 4; i++) {
                b.addVertex(g.xyz()[3 * i], g.xyz()[3 * i + 1], g.xyz()[3 * i + 2])
                    .setColor(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24)
                    .setUv(sprite.getU(g.uv()[2 * i]), sprite.getV(g.uv()[2 * i + 1]))
                    .setNormal(n[0], n[1], n[2]);
            }
            BakedQuad q = b.bakeQuad();
            if (g.face() >= 0) culled.computeIfAbsent(Direction.from3DDataValue(g.face()), k -> new ArrayList<>()).add(q);
            else unculled.add(q);
        }
        Baked r = new Baked(ps, lugs, culled, unculled);
        LAST.set(r);
        return r;
    }

    static float[] normal(float[] p) {
        float ax = p[3] - p[0], ay = p[4] - p[1], az = p[5] - p[2];
        float bx = p[9] - p[0], by = p[10] - p[1], bz = p[11] - p[2];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        return l < 1e-9f ? new float[]{0, 1, 0} : new float[]{nx / l, ny / l, nz / l};
    }

    private static BakedModel hostModel(BlockState host) {
        return Minecraft.getInstance().getBlockRenderer().getBlockModel(host);
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand, ModelData data, @Nullable RenderType renderType) {
        List<BakedQuad> out = new ArrayList<>();
        // the imitated block (a stair a cable runs over: Mimic), with its own model
        BlockState host = data.get(VoxelNodeEntity.HOST);
        List<int[]> carved = data.get(VoxelNodeEntity.CARVED);
        if (host != null) {
            BakedModel hm = hostModel(host);
            if (renderType == null || hm.getRenderTypes(host, rand, ModelData.EMPTY).contains(renderType)) {
                if (carved != null) carved(hm, host, side, rand, carved, out);
                else out.addAll(hm.getQuads(host, side, rand, ModelData.EMPTY, renderType));
            }
        }
        List<VoxelPart> ps = data.get(VoxelNodeEntity.PARTS);
        if (ps == null || ps.isEmpty() || renderType != null && renderType != RenderType.solid()) return out;
        Baked b = bake(ps, data.get(VoxelNodeEntity.LUGS));
        if (side == null) out.addAll(b.unculled);
        else out.addAll(b.culled.getOrDefault(side, List.of()));
        return out;
    }

    /** What the chisel left of a block: its remaining voxels as boxes, each face in the block's own face texture. */
    private void carved(BakedModel hm, BlockState host, @Nullable Direction side, RandomSource rand, List<int[]> boxes, List<BakedQuad> out) {
        BakedQuad[] face = new BakedQuad[6];
        for (Direction d : Direction.values()) {
            var qs = hm.getQuads(host, d, rand, ModelData.EMPTY, null);
            if (qs.isEmpty()) qs = hm.getQuads(host, null, rand, ModelData.EMPTY, null);
            if (!qs.isEmpty()) face[d.get3DDataValue()] = qs.get(0);
        }
        for (int[] b : boxes)
            for (Direction d : Direction.values()) {
                BakedQuad src = face[d.get3DDataValue()];
                if (src == null) continue;
                boolean onFace = switch (d) {
                    case DOWN -> b[1] == 0;
                    case UP -> b[4] == 16;
                    case NORTH -> b[2] == 0;
                    case SOUTH -> b[5] == 16;
                    case WEST -> b[0] == 0;
                    case EAST -> b[3] == 16;
                };
                if ((onFace ? d : null) != side) continue;
                out.add(cubeFace(src, d, b[0] / 16f, b[1] / 16f, b[2] / 16f, b[3] / 16f, b[4] / 16f, b[5] / 16f));
            }
    }

    /** One face of a box, in the source quad's sprite, tint and shading, UVs from the position (as a block element's). */
    static BakedQuad cubeFace(BakedQuad src, Direction d, float x0, float y0, float z0, float x1, float y1, float z1) {
        float[][] v = switch (d) {
            case DOWN -> new float[][]{{x0, y0, z1}, {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}};
            case UP -> new float[][]{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}};
            case NORTH -> new float[][]{{x1, y1, z0}, {x1, y0, z0}, {x0, y0, z0}, {x0, y1, z0}};
            case SOUTH -> new float[][]{{x0, y1, z1}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}};
            case WEST -> new float[][]{{x0, y1, z0}, {x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}};
            case EAST -> new float[][]{{x1, y1, z1}, {x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}};
        };
        TextureAtlasSprite sprite = src.getSprite();
        QuadBakingVertexConsumer b = new QuadBakingVertexConsumer();
        b.setSprite(sprite);
        b.setDirection(d);
        b.setTintIndex(src.getTintIndex());
        b.setShade(src.isShade());
        b.setHasAmbientOcclusion(true);
        for (float[] p : v) {
            float u, w;
            switch (d) {
                case DOWN -> { u = p[0]; w = 1 - p[2]; }
                case UP -> { u = p[0]; w = p[2]; }
                case NORTH -> { u = 1 - p[0]; w = 1 - p[1]; }
                case SOUTH -> { u = p[0]; w = 1 - p[1]; }
                case WEST -> { u = p[2]; w = 1 - p[1]; }
                default -> { u = 1 - p[2]; w = 1 - p[1]; }
            }
            b.addVertex(p[0], p[1], p[2]).setColor(255, 255, 255, 255).setUv(sprite.getU(u), sprite.getV(w))
                .setNormal(d.getStepX(), d.getStepY(), d.getStepZ());
        }
        return b.bakeQuad();
    }

    @Override
    public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource rand, ModelData data) {
        // an imitated block may have translucent faces (stained glass panes)
        BlockState host = data.get(VoxelNodeEntity.HOST);
        if (host == null) return ChunkRenderTypeSet.of(RenderType.solid());
        return ChunkRenderTypeSet.union(ChunkRenderTypeSet.of(RenderType.solid()), hostModel(host).getRenderTypes(host, rand, ModelData.EMPTY));
    }

    @Override
    public TextureAtlasSprite getParticleIcon(ModelData data) {
        BlockState host = data.get(VoxelNodeEntity.HOST);
        return host == null ? particle : hostModel(host).getParticleIcon(ModelData.EMPTY);
    }

    @Override
    public boolean useAmbientOcclusion() {
        return true;
    }

    @Override
    public boolean isGui3d() {
        return false;
    }

    @Override
    public boolean usesBlockLight() {
        return true;
    }

    @Override
    public boolean isCustomRenderer() {
        return false;
    }

    @Override
    public TextureAtlasSprite getParticleIcon() {
        return particle;
    }

    @Override
    public ItemOverrides getOverrides() {
        return ItemOverrides.EMPTY;
    }
}
