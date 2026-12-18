package mods.eln.node.voxel;

import mods.eln.oil.TankRender;
import org.erisia.cad.Face;
import org.erisia.cad.Flat;
import org.erisia.cad.obj.ObjReader;
import org.erisia.cad.preview.Raster;
import org.erisia.cad.tex.Sheet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Multi-block previews of tanks coupled to pipes and flange-stub sensors: draws the tank OBJ parts using TankRender's
 * PortPiece layout and the model's .txt part origins, next to VoxelGeometry's pipe and sensor in the adjacent block.
 * -PcadPreviews=DIR writes tank-ports-after-*.png and tank-ports-entry-*.png.
 */
public class TankPortPreviewTest {
    static Path cadRoot() {
        return Path.of(System.getProperty("eln.resources", "src/main/resources")).toAbsolutePath()
            .getParent().getParent().getParent().resolve("build/generated/cad/assets/eln/model");
    }

    /** Parse each part's originX/Y/Z from a generated model .txt (returned in pixel coordinates 0..16). */
    static Map<String, double[]> readOrigins(Path txt) throws Exception {
        Map<String, double[]> out = new HashMap<>();
        String part = null;
        for (String raw : Files.readAllLines(txt)) {
            String line = raw.trim();
            if (line.startsWith("o ")) {
                part = line.substring(2).trim();
            } else if (part != null && line.startsWith("f origin")) {
                String[] w = line.split("\\s+");
                if (w.length < 3) continue;
                double[] o = out.computeIfAbsent(part, k -> new double[]{8, 8, 8});
                double px = (Double.parseDouble(w[2]) + 0.5) * 16.0;
                if (w[1].equals("originX")) o[0] = px;
                else if (w[1].equals("originY")) o[1] = px;
                else if (w[1].equals("originZ")) o[2] = px;
            }
        }
        return out;
    }

    static List<Face> objParts(List<Face> all, String... names) {
        List<Face> out = new ArrayList<>();
        for (Face f : all) {
            String mat = String.valueOf(f.material());
            int slash = mat.indexOf('/');
            String part = slash < 0 ? mat : mat.substring(0, slash);
            for (String n : names) if (part.equals(n)) { out.add(f); break; }
        }
        return out;
    }

    static List<Face> xform(List<Face> faces, Consumer<double[]> fn) {
        List<Face> out = new ArrayList<>(faces.size());
        for (Face f : faces) {
            double[] p = f.xyz.clone();
            double[] q = new double[3];
            for (int i = 0; i < f.n; i++) {
                q[0] = p[3 * i]; q[1] = p[3 * i + 1]; q[2] = p[3 * i + 2];
                fn.accept(q);
                p[3 * i] = q[0]; p[3 * i + 1] = q[1]; p[3 * i + 2] = q[2];
            }
            out.add(Flat.face(p, f.uv, f.argb(), f.material(), ""));
        }
        return out;
    }

    static List<Face> translate(List<Face> faces, double dx, double dy, double dz) {
        return xform(faces, p -> { p[0] += dx; p[1] += dy; p[2] += dz; });
    }

    static List<Face> rotY(List<Face> faces, double deg) {
        double c = Math.cos(Math.toRadians(deg)), s = Math.sin(Math.toRadians(deg));
        return xform(faces, p -> {
            double x = p[0] - 8, z = p[2] - 8;
            p[0] = 8 + c * x + s * z;
            p[2] = 8 - s * x + c * z;
        });
    }

    static List<Face> eastPort(List<Face> tank, Map<String, double[]> origins, TankRender r, boolean high, PipeSpec spec) {
        List<Face> out = new ArrayList<>();
        for (TankRender.PortPiece piece : r.sidePieces(5, high ? 12f : 4f, (float) (spec.drawn() / 2.0), spec.alloy())) {
            double[] o = origins.get(piece.part());
            double c = Math.cos(Math.toRadians(piece.turnDeg())), s = Math.sin(Math.toRadians(piece.turnDeg()));
            out.addAll(rotY(xform(objParts(tank, piece.part()), p -> {
                double lx = (p[0] - o[0]) * piece.lenPx() + (piece.startPx() - piece.pivotPx());
                double ly = (p[1] - o[1]) * piece.rPx();
                double lz = (p[2] - o[2]) * piece.rPx();
                p[0] = piece.pivotPx() + c * lx + s * lz;
                p[1] = piece.yPx() + ly;
                p[2] = 8.0 - s * lx + c * lz;
            }), 180));
        }
        return out;
    }

    static List<Face> topPort(List<Face> tank, Map<String, double[]> origins, TankRender r, PipeSpec spec) {
        List<Face> out = new ArrayList<>();
        for (TankRender.PortPiece piece : r.topPieces((float) (spec.drawn() / 2.0), spec.alloy())) {
            double[] o = origins.get(piece.part());
            out.addAll(xform(objParts(tank, piece.part()), p -> {
                double lx = (p[0] - o[0]) * piece.lenPx();
                double ly = (p[1] - o[1]) * piece.rPx();
                double lz = (p[2] - o[2]) * piece.rPx();
                p[0] = 8.0 + ly;
                p[1] = 16.0 - piece.startPx() - lx;
                p[2] = 8.0 + lz;
            }));
        }
        return out;
    }

    static PipePart pipeOnTank(PipeSpec spec, int tankEnds, int... pts) {
        PipePart p = new PipePart(spec, pts);
        p.tankEnds = tankEnds;
        return p;
    }

    static Raster render(List<Face> faces, int[] tankTex, int[] tankSize, double[] fit, double yaw, double pitch) {
        Raster r = new Raster(400, 0xFF2B2F36);
        r.ambient = 0.65;
        r.direct = 0.5;
        r.headlight = 0.35;
        Raster.Sampler s = (f, u, v) -> {
            String m = String.valueOf(f.material());
            if (m.startsWith("eln:")) return VoxelPreviewTest.SAMPLE.at(f, u, v);
            if (tankTex == null || f.uv == null) return 0xFFB0B0B0;
            int x = Math.max(0, Math.min(tankSize[0] - 1, (int) Math.floor(u * tankSize[0])));
            int y = Math.max(0, Math.min(tankSize[1] - 1, (int) Math.floor((1 - v) * tankSize[1])));
            return tankTex[y * tankSize[0] + x];
        };
        r.draw(faces, s, yaw, pitch, fit);
        return r;
    }

    @Test
    void tankModelsCarryPortOrigins() throws Exception {
        for (String tier : new String[]{"tankiron", "tankalloy"}) {
            Map<String, double[]> origins = readOrigins(cadRoot().resolve(tier).resolve(tier + ".txt"));
            for (String part : new String[]{"pipe_iron", "pipe_alloy", "collar"})
                assertNotNull(origins.get(part), tier + ".txt missing origin for " + part);
        }
    }

    @Test
    void writePreviews() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null && !dir.isEmpty(), "pass -PcadPreviews=DIR to write previews");
        Path root = cadRoot();

        for (String tier : new String[]{"tankiron", "tankalloy"}) {
            Path dirTier = root.resolve(tier);
            var obj = ObjReader.read(dirTier.resolve(tier + ".obj"), true);
            Map<String, double[]> origins = readOrigins(dirTier.resolve(tier + ".txt"));
            int[] size = new int[2];
            int[] tex = Sheet.readPng(dirTier.resolve("tex.png"), size);
            boolean alloy = tier.equals("tankalloy");

            TankRender lone = new TankRender(null, null);

            // Scene 1: Lone tank with iron (1.0) low, alloy (1.5) high, iron (1.0) top
            List<Face> s1 = new ArrayList<>();
            s1.addAll(objParts(obj.faces(), "shell", "glass", "level"));
            s1.addAll(eastPort(obj.faces(), origins, lone, false, PipeSpec.IRON));
            s1.addAll(eastPort(obj.faces(), origins, lone, true, PipeSpec.ALLOY));
            s1.addAll(topPort(obj.faces(), origins, lone, PipeSpec.IRON));
            s1.addAll(translate(VoxelPreviewTest.faces(VoxelGeometry.of(List.of(
                pipeOnTank(PipeSpec.IRON, 1, 0, 4, 8, 12, 4, 8),
                pipeOnTank(PipeSpec.ALLOY, 1, 0, 12, 8, 12, 12, 8)
            ))), 16, 0, 0));
            s1.addAll(translate(VoxelPreviewTest.faces(VoxelGeometry.of(List.of(
                pipeOnTank(PipeSpec.IRON, 1, 8, 0, 8, 8, 8, 8)
            ))), 0, 16, 0));

            // Scene 2: Tank with XL (6.0) low and 0.5 high pipes
            PipeSpec thin = new PipeSpec(0.5, alloy, false);
            List<Face> s2 = new ArrayList<>();
            s2.addAll(objParts(obj.faces(), "shell", "glass", "level"));
            s2.addAll(eastPort(obj.faces(), origins, lone, false, PipeSpec.LARGE_ALLOY));
            s2.addAll(eastPort(obj.faces(), origins, lone, true, thin));
            s2.addAll(translate(VoxelPreviewTest.faces(VoxelGeometry.of(List.of(
                pipeOnTank(PipeSpec.LARGE_ALLOY, 1, 0, 4, 8, 12, 4, 8),
                pipeOnTank(thin, 1, 0, 12, 8, 12, 12, 8)
            ))), 16, 0, 0));

            // Scene 3: Tank with flange-stub Pressure Sensor (low) & Fluid Bus Sensor (high)
            PipeSpec stubSpec = new PipeSpec(FlangeStub.SENSOR_SIZE, alloy, false);
            List<Face> s3 = new ArrayList<>();
            s3.addAll(objParts(obj.faces(), "shell", "glass", "level"));
            s3.addAll(eastPort(obj.faces(), origins, lone, false, stubSpec));
            s3.addAll(eastPort(obj.faces(), origins, lone, true, stubSpec));
            int len = FlangeStub.SENSOR_LENGTH;
            PipePart stubLow = pipeOnTank(stubSpec, 1, 0, 4, 8, len, 4, 8);
            PipePart stubHigh = pipeOnTank(stubSpec, 1, 0, 12, 8, len, 12, 8);
            PipeSensorPart pSensor = new PipeSensorPart(4, 4, 8, 1, stubLow.bore(), PipeSensorPart.PRESSURE, 25);
            pSensor.pin = true; pSensor.shown = 0.35;
            PipeSensorPart busSensor = new PipeSensorPart(4, 12, 8, 1, stubHigh.bore(), PipeSensorPart.BUS, 1);
            busSensor.pin = true;
            busSensor.rows[0].shown = 0.2; busSensor.rows[1].shown = 0.7;
            busSensor.rows[2].what = PipeSensorPart.Row.FRACTION; busSensor.rows[2].shown = 0.5;
            s3.addAll(translate(VoxelPreviewTest.faces(VoxelGeometry.of(List.of(stubLow, stubHigh, pSensor, busSensor))), 16, 0, 0));

            // Scene 4: 2x2x2 multi-block tank with iron (1.0) on (1,0,0) east low (straight) and XL (6.0) on (1,0,1) east low (angled corner)
            TankRender boxIron = new TankRender(null, null);
            boxIron.sx = boxIron.sy = boxIron.sz = 2; boxIron.ox = 1; boxIron.oy = 0; boxIron.oz = 0;
            TankRender boxXl = new TankRender(null, null);
            boxXl.sx = boxXl.sy = boxXl.sz = 2; boxXl.ox = 1; boxXl.oy = 0; boxXl.oz = 1;
            List<Face> s4 = new ArrayList<>();
            s4.addAll(xform(objParts(obj.faces(), "shell"), p -> { p[0] *= 2; p[1] *= 2; p[2] *= 2; }));
            s4.addAll(xform(objParts(obj.faces(), "glass", "level"), p -> { p[0] = p[0] + 8 - TankRender.SHELL_R; p[1] *= 2; p[2] += 8; }));
            s4.addAll(translate(eastPort(obj.faces(), origins, boxIron, false, PipeSpec.IRON), 16, 0, 0));
            s4.addAll(translate(eastPort(obj.faces(), origins, boxXl, false, PipeSpec.LARGE_ALLOY), 16, 0, 16));
            s4.addAll(translate(VoxelPreviewTest.faces(VoxelGeometry.of(List.of(
                pipeOnTank(PipeSpec.IRON, 1, 0, 4, 8, 12, 4, 8)
            ))), 32, 0, 0));
            s4.addAll(translate(VoxelPreviewTest.faces(VoxelGeometry.of(List.of(
                pipeOnTank(PipeSpec.LARGE_ALLOY, 1, 0, 4, 8, 12, 4, 8)
            ))), 32, 0, 16));

            double[] fitWide = {0, 0, 0, 28, 22, 16};
            double[] fitStub = {2, 0, 2, 26, 18, 14};
            double[] fitBox = {0, 0, 0, 44, 34, 32};
            Raster.writeRow(Path.of(dir, "tank-ports-after-" + tier + ".png"), List.of(
                render(s1, tex, size, fitWide, 140, -22),
                render(s2, tex, size, fitWide, 140, -22),
                render(s3, tex, size, fitStub, 135, -20),
                render(s3, tex, size, fitStub, 175, -10),
                render(s4, tex, size, fitBox, 135, -22)
            ));
            // Entry-side close-ups: camera on the +X (east) side looking directly at where the pipes & collars meet the shell
            double[] fitEntry = {6, 0, 2, 24, 20, 14};
            double[] fitStubEntry = {8, 0, 2, 24, 18, 14};
            double[] fitBoxEntry = {10, 0, 0, 42, 26, 32};
            Raster.writeRow(Path.of(dir, "tank-ports-entry-" + tier + ".png"), List.of(
                render(s1, tex, size, fitEntry, -55, -20),
                render(s2, tex, size, fitEntry, -55, -20),
                render(s3, tex, size, fitStubEntry, -125, -18),
                render(s4, tex, size, fitBoxEntry, -50, -20)
            ));
        }
    }
}
