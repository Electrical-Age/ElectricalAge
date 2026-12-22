package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.node.transparent.ModelHitbox;
import mods.eln.node.transparent.TransparentNodeDescriptor;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Hitboxes from model geometry (Baughn 2026-10-30, todo #159): every full-block machine with a model has a computed
 * outline that isn't empty, and the share of its model drawn outside its block is listed (a render that moves the model
 * further than the block's centre shows there).
 */
public final class HitboxCases {
    private HitboxCases() {
    }

    public static List<TestCase> cases() {
        return List.of(new Survey(), new WallDevices(), new Turned(), new FromSolids());
    }

    static final class Survey implements TestCase {
        public String id() {
            return "hitbox_from_geometry_survey";
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext ctx) {
        }

        public void measure(TestContext ctx) {
            int with = 0, empty = 0;
            List<String> lostIn = new java.util.ArrayList<>(), dropped = new java.util.ArrayList<>();
            for (Map.Entry<Integer, TransparentNodeDescriptor> e : new TreeMap<>(Eln.transparentNodeItem.all()).entrySet()) {
                TransparentNodeDescriptor d = e.getValue();
                List<double[]> t = d.hitboxTriangles();
                if (t.isEmpty()) {
                    StringBuilder why = new StringBuilder();
                    for (Class<?> c = d.getClass(); c != null && c != Object.class; c = c.getSuperclass())
                        for (var f : c.getDeclaredFields()) {
                            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                            try {
                                f.setAccessible(true);
                                Object v = f.get(d);
                                if (v instanceof mods.eln.misc.Obj3D m) {
                                    why.append(" ").append(f.getName()).append("=").append(m.parts().size()).append(" parts (").append(m.filePath).append(":");
                                    for (var p : m.parts()) {
                                        var l = new java.util.ArrayList<double[]>();
                                        p.triangles(l);
                                        why.append(" ").append(p.name()).append(" ").append(l.size());
                                    }
                                    why.append(")");
                                }
                                else if (f.getType() == mods.eln.misc.Obj3D.class) why.append(" ").append(f.getName()).append("=null");
                            } catch (ReflectiveOperationException | RuntimeException x) {
                                why.append(" ").append(f.getName()).append(":").append(x.getClass().getSimpleName());
                            }
                        }
                    ctx.line("hitbox: " + d.name + ": no model parts;" + why);
                    continue;
                }
                StringBuilder held = new StringBuilder();
                for (var p : d.hitboxModelParts()) held.append(' ').append(p.model().filePath).append(':').append(p.name());
                ctx.line("hitbox parts: " + d.name + (d.hasGhostGroup() ? " (multiblock)" : "") + ":" + held);
                int out = 0, n = 0;
                double[] lo = {9, 9, 9}, hi = {-9, -9, -9};
                for (double[] tri : t)
                    for (int v = 0; v < 3; v++) {
                        n++;
                        boolean o = false;
                        for (int a = 0; a < 3; a++) {
                            double c = tri[v * 3 + a];
                            lo[a] = Math.min(lo[a], c);
                            hi[a] = Math.max(hi[a], c);
                            o |= c < -0.02 || c > 1.02;
                        }
                        if (o) out++;
                    }
                ModelHitbox h = d.modelHitbox();
                // every triangle's centre inside the block lies in the outline (within half a cell: the grid's rounding)
                int lost = 0;
                if (h != null) for (double[] tri : t) {
                    double cx = (tri[0] + tri[3] + tri[6]) / 3, cy = (tri[1] + tri[4] + tri[7]) / 3, cz = (tri[2] + tri[5] + tri[8]) / 3;
                    if (cx < 0 || cx > 1 || cy < 0 || cy > 1 || cz < 0 || cz > 1) continue;
                    boolean in = false;
                    double m = 1 / 32.0;
                    for (double[] b : h.boxes())
                        in |= cx >= b[0] - m && cx <= b[3] + m && cy >= b[1] - m && cy <= b[4] + m && cz >= b[2] - m && cz <= b[5] + m;
                    if (!in) {
                        lost++;
                        if (lost == 1) ctx.line(String.format("hitbox: %s leaves out a triangle at %.4f %.4f %.4f", d.name, cx, cy, cz));
                    }
                }
                // (an outline from the solids drops small far pieces on purpose: Outline's islands)
                if (lost > 0) (h.fromSolids() ? dropped : lostIn).add(d.name + " (" + lost + ")");
                double vol = 0;
                int boxes = 0;
                if (h != null) for (double[] b : h.boxes()) {
                    vol += (b[3] - b[0]) * (b[4] - b[1]) * (b[5] - b[2]);
                    boxes++;
                }
                if (h == null) empty++;
                else with++;
                ctx.line(String.format("hitbox: %s: %d triangles, %.0f%% outside, model %.2f..%.2f x %.2f..%.2f y %.2f..%.2f z; %d boxes, %.2f of the block%s",
                    d.name, t.size(), 100.0 * out / n, lo[0], hi[0], lo[1], hi[1], lo[2], hi[2], boxes, vol,
                    h == null ? "" : "; outline " + print(h.shape(mods.eln.misc.Direction.XN)) + ", collision " + print(h.collision(mods.eln.misc.Direction.XN))));
            }
            for (var e : new TreeMap<>(Eln.sixNodeItem.all()).entrySet())
                if (e.getValue().footprintFromModel())
                    ctx.line("footprint: " + e.getValue().name + ": " + java.util.Arrays.toString(e.getValue().footprint()));
            ctx.line("hitbox: " + with + " computed or hand-written, " + empty + " without (multiblocks and models outside their block)");
            ctx.line("hitbox: outlines from the solids that leave out small pieces: " + String.join(", ", dropped));
            ctx.check("hitbox: every drawn triangle in its block lies in the voxel outline", lostIn.isEmpty(), String.join(", ", lostIn));
        }
    }

    /**
     * A shape as a short print to compare runs by (a model change that moves a device's hitbox shows as another print):
     * its boxes, merged, to 1/64 block, hashed; their count; and its envelope's hash and size in cells (the shape with the
     * cavities no one can reach filled, from the sides and above: the floor closes what is open below; what can be bumped
     * into or seen outlined, whatever lies hidden inside).
     */
    static String print(net.minecraft.world.phys.shapes.VoxelShape s) {
        List<String> bs = new java.util.ArrayList<>();
        int n = 64;
        boolean[] full = new boolean[n * n * n];
        for (var b : s.toAabbs()) {
            int[] lo = {cell(b.minX), cell(b.minY), cell(b.minZ)}, hi = {cell(b.maxX), cell(b.maxY), cell(b.maxZ)};
            bs.add(lo[0] + " " + lo[1] + " " + lo[2] + " " + hi[0] + " " + hi[1] + " " + hi[2]);
            for (int x = lo[0]; x < hi[0]; x++) for (int y = lo[1]; y < hi[1]; y++) for (int z = lo[2]; z < hi[2]; z++) full[(x * n + y) * n + z] = true;
        }
        java.util.Collections.sort(bs);
        // (the envelope: flood the empty cells from the grid's faces but the floor; what the flood doesn't reach is inside)
        boolean[] out = new boolean[full.length];
        java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
        for (int x = 0; x < n; x++) for (int y = 0; y < n; y++) for (int z = 0; z < n; z++)
            if ((x == 0 || z == 0 || x == n - 1 || y == n - 1 || z == n - 1) && !full[(x * n + y) * n + z]) {
                out[(x * n + y) * n + z] = true;
                todo.add((x * n + y) * n + z);
            }
        while (!todo.isEmpty()) {
            int i = todo.poll(), x = i / (n * n), y = i / n % n, z = i % n;
            int[][] next = {{x - 1, y, z}, {x + 1, y, z}, {x, y - 1, z}, {x, y + 1, z}, {x, y, z - 1}, {x, y, z + 1}};
            for (int[] q : next) {
                if (q[0] < 0 || q[1] < 0 || q[2] < 0 || q[0] >= n || q[1] >= n || q[2] >= n) continue;
                int j = (q[0] * n + q[1]) * n + q[2];
                if (!full[j] && !out[j]) {
                    out[j] = true;
                    todo.add(j);
                }
            }
        }
        int in = 0;
        for (boolean o : out) if (!o) in++;
        return String.format("%08x/%d env %08x/%d", String.join(",", bs).hashCode(), bs.size(), java.util.Arrays.hashCode(out), in);
    }

    static int cell(double v) {
        return (int) Math.max(0, Math.min(64, Math.round(v * 64)));
    }

    /**
     * Wall and floor devices (todo #140, #159): a device in a plain six-node block is outlined at its model's box on its
     * face, not the 3/16 plate every element had; a cable keeps the plate. A suspended lamp socket's footprint is a column
     * its socket's width (its halo plane left out); the anemometer's leaves out its undrawn ground base.
     */
    static final class WallDevices implements TestCase {
        net.minecraft.core.BlockPos chip;

        public String id() {
            return "hitbox_wall_devices";
        }

        public int width() {
            return 3;
        }

        public int ticks() {
            return 4;
        }

        public void build(TestContext ctx) {
            chip = ctx.at(1, 1, 1);
            ctx.placeSix(Ids.six("NOT Chip"), chip);
        }

        public void measure(TestContext ctx) {
            var lamp = Eln.sixNodeItem.getDescriptor(Ids.six("Suspended Lamp Socket"));
            int[] fp = lamp.footprint();
            ctx.check("suspended lamp socket: a column its socket's width", fp[0] == 2 && fp[1] == 16, java.util.Arrays.toString(fp));
            var wind = (mods.eln.sixnode.electricalwindsensor.ElectricalWindSensorDescriptor) Eln.sixNodeItem.getDescriptor(Ids.six("Electrical Anemometer Sensor"));
            int[] wf = wind.footprint();
            // (its height is its drawn parts', the wall base and the cups: the ground base, never drawn, is left out)
            var m = Eln.obj.getObj("Anemometer");
            double drawn = Math.max(m.getPart("base_wall").boundingBox().max.x, m.getPart("anemometer").boundingBox().max.x);
            double ground = m.getPart("base_ground").boundingBox().max.x;
            ctx.line(String.format("anemometer parts: drawn to %.3f, ground base to %.3f", drawn, ground));
            ctx.check("anemometer: its footprint is its drawn parts' height", wf[1] == (int) Math.ceil(drawn * 16 - 0.01), java.util.Arrays.toString(wf));
            var shape = ctx.level().getBlockState(chip).getShape(ctx.level(), chip);
            var chipDesc = Eln.sixNodeItem.getDescriptor(Ids.six("NOT Chip"));
            int[] b = chipDesc.footprintBox(mods.eln.misc.Direction.YN.getInt());
            var bounds = shape.bounds();
            ctx.line("wall devices: lamp " + java.util.Arrays.toString(fp) + ", anemometer " + java.util.Arrays.toString(wf) + ", chip outline " + bounds
                + " vs its footprint " + java.util.Arrays.toString(b));
            ctx.check("a NOT chip on the floor is outlined at its model's box, not the plate",
                chipDesc.footprintFromModel() && Math.abs(bounds.maxY - b[4] / 16.0) < 1e-9 && Math.abs(bounds.minX - b[0] / 16.0) < 1e-9,
                bounds + " vs " + java.util.Arrays.toString(b));
        }
    }

    /**
     * A legacy machine's outline follows its front (AdventurAgent 1567681129606156308: a battery's looked a quarter turn off;
     * it was parts cancelling each other's inside test, fixed in ModelShape):
     * the Cost Oriented Battery's body is deeper than wide in its model (z 0.68, x 0.51), so facing ZP its outline is
     * wider (x) than deep, and facing XN deeper than wide, as the render turns it.
     */
    static final class Turned implements TestCase {
        net.minecraft.core.BlockPos zp, xn, solar;

        public String id() {
            return "hitbox_legacy_turned_with_front";
        }

        public int width() {
            return 7;
        }

        public int ticks() {
            return 4;
        }

        public void build(TestContext ctx) {
            zp = ctx.at(1, 1, 1);
            xn = ctx.at(3, 1, 1);
            var a = ctx.placeTransparent(Ids.transparent("Cost Oriented Battery"), zp);
            var b = ctx.placeTransparent(Ids.transparent("Cost Oriented Battery"), xn);
            solar = ctx.at(5, 1, 1);
            ctx.placeTransparent(Ids.transparent("Small Solar Panel"), solar);
            a.front = mods.eln.misc.Direction.ZP;
            b.front = mods.eln.misc.Direction.XN;
        }

        /** The width (x) and depth (z) of the outline at half height (its body). */
        static double[] body(net.minecraft.world.phys.shapes.VoxelShape s) {
            double x0 = 1, x1 = 0, z0 = 1, z1 = 0;
            for (var b : s.toAabbs())
                if (b.minY < 0.5 && b.maxY > 0.5) {
                    x0 = Math.min(x0, b.minX);
                    x1 = Math.max(x1, b.maxX);
                    z0 = Math.min(z0, b.minZ);
                    z1 = Math.max(z1, b.maxZ);
                }
            return new double[]{x1 - x0, z1 - z0};
        }

        public void measure(TestContext ctx) {
            var sz = body(ctx.level().getBlockState(zp).getShape(ctx.level(), zp));
            var sx = body(ctx.level().getBlockState(xn).getShape(ctx.level(), xn));
            ctx.line(String.format("battery body: facing ZP %.2f wide x %.2f deep, facing XN %.2f x %.2f", sz[0], sz[1], sx[0], sx[1]));
            ctx.check("battery facing ZP: wider than deep", sz[0] > sz[1], "");
            ctx.check("battery facing XN: deeper than wide", sx[1] > sx[0], "");
            // (the small solar panel keeps its own box: its render turns and tilts it unlike the rest; AdventurAgent)
            double top = ctx.level().getBlockState(solar).getShape(ctx.level(), solar).max(net.minecraft.core.Direction.Axis.Y);
            ctx.check("small solar panel: outlined as flat as its frame, 3/16", Math.abs(top - 3 / 16.0) < 1e-9, "" + top);
        }
    }

    /**
     * Outlines from the solids (Baughn's choice B, settings s1): every single-block device with a cad model loads its
     * NAME.outline (its held parts are the file's); at most 16 boxes; each within its held parts' bounds in the block
     * (+ 0.01 px); its collision covers every outline box. The devices whose voxel outlines grew when the solids were
     * closed are listed with their outline and collision.
     */
    static final class FromSolids implements TestCase {
        static final java.util.Set<String> LISTED = java.util.Set.of("48V Submersible Pump", "48V Electric Heater", "Steam Oven", "Pipe Mixer",
            "230V Plate Machine", "Steam Turbine", "48V Steam Turbine", "230V Steam Turbine");

        public String id() {
            return "hitbox_outline_from_solids";
        }

        public int ticks() {
            return 2;
        }

        public void build(TestContext ctx) {
        }

        static String px(List<double[]> boxes) {
            StringBuilder b = new StringBuilder();
            for (double[] x : boxes) {
                b.append(" [");
                for (int i = 0; i < 6; i++) b.append(i == 0 ? "" : " ").append(String.format(java.util.Locale.ROOT, "%.2f", x[i] * 16).replaceAll("\\.?0+$", ""));
                b.append(']');
            }
            return b.toString();
        }

        public void measure(TestContext ctx) {
            int n = 0;
            List<String> bad = new java.util.ArrayList<>();
            double eps = 0.01 / 16;
            for (Map.Entry<Integer, TransparentNodeDescriptor> e : new TreeMap<>(Eln.transparentNodeItem.all()).entrySet()) {
                TransparentNodeDescriptor d = e.getValue();
                if (d.hasGhostGroup()) continue;
                var parts = d.hitboxModelParts();
                if (parts.isEmpty()) continue;
                ModelHitbox.Outline o = ModelHitbox.outline(parts.get(0).model());
                if (o == null) continue;
                n++;
                ModelHitbox h = d.modelHitbox();
                java.util.Set<String> held = new java.util.TreeSet<>();
                for (var p : parts) held.add(p.model().filePath + ":" + p.name());
                if (h == null || !h.fromSolids()) {
                    bad.add(d.name + ": not loaded (the outline's parts " + new java.util.TreeSet<>(o.parts()) + ", held " + held + ")");
                    continue;
                }
                if (o.boxes().size() > 16) bad.add(d.name + ": " + o.boxes().size() + " boxes");
                double[] lo = {1, 1, 1}, hi = {0, 0, 0};
                for (List<double[]> p : d.hitboxParts())
                    for (double[] t : p)
                        for (int v = 0; v < 9; v++) {
                            lo[v % 3] = Math.min(lo[v % 3], Math.max(0, t[v]));
                            hi[v % 3] = Math.max(hi[v % 3], Math.min(1, t[v]));
                        }
                var collision = h.collision(mods.eln.misc.Direction.XN);
                for (double[] b : o.boxes()) {
                    for (int a = 0; a < 3; a++)
                        if (b[a] < lo[a] - eps || b[a + 3] > hi[a] + eps) bad.add(d.name + ": a box past its model's bounds:" + px(List.of(b)));
                    var box = net.minecraft.world.phys.shapes.Shapes.create(new net.minecraft.world.phys.AABB(b[0], b[1], b[2], b[3], b[4], b[5]));
                    if (net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(box, collision, net.minecraft.world.phys.shapes.BooleanOp.ONLY_FIRST))
                        bad.add(d.name + ": its collision leaves out an outline box:" + px(List.of(b)));
                }
                if (LISTED.contains(d.name))
                    ctx.line("outline from solids: " + d.name + ": " + o.boxes().size() + " boxes" + px(o.boxes()) + "; collision " + h.collisionBoxes().size()
                        + " boxes" + px(h.collisionBoxes()));
            }
            ctx.line("outline from solids: " + n + " devices");
            ctx.check("outline from solids: on every single-block cad device", n >= 64, "" + n);
            ctx.check("outline from solids: loaded, at most 16 boxes, within the model, under its collision", bad.isEmpty(), String.join("; ", bad));
        }
    }
}
