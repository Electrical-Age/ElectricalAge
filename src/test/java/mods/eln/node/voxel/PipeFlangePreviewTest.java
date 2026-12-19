package mods.eln.node.voxel;

import org.erisia.cad.Face;
import org.erisia.cad.obj.ObjReader;
import org.erisia.cad.preview.Raster;
import org.erisia.cad.tex.Sheet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Multi-block before/after previews of proportional VoxelGeometry pipe flanges and bend rings:
 * - pipe-flanges-pipes.png: pipe-to-pipe joints and bends across 0.5, 1.0, 1.5, 2.0, and 6.0 XL (before vs after)
 * - pipe-flanges-devices.png: pipes meeting FlorentineFlask, InlinePump, Boiler, SteamCracker, and HeatExchanger
 */
public class PipeFlangePreviewTest {
    static List<Face> voxelFaces(List<VoxelPart> parts, boolean legacy) {
        return VoxelPreviewTest.faces(legacy ? LegacyVoxelGeometry.of(parts) : VoxelGeometry.of(parts));
    }

    static List<Face> pipeRack(boolean legacy) {
        List<Face> out = new ArrayList<>();
        PipeSpec[] specs = {
            new PipeSpec(0.5, false, false),
            PipeSpec.IRON,
            PipeSpec.ALLOY,
            new PipeSpec(2.0, true, false),
            PipeSpec.LARGE_ALLOY
        };
        int[] ys = {2, 6, 10, 14, 4};
        int[] zs = {4, 4, 4, 4, 12};
        for (int i = 0; i < specs.length; i++) {
            // two adjacent blocks meeting at x = 16
            out.addAll(voxelFaces(List.of(new PipePart(specs[i], new int[]{4, ys[i], zs[i], 16, ys[i], zs[i]})), legacy));
            out.addAll(TankPortPreviewTest.translate(
                voxelFaces(List.of(new PipePart(specs[i], new int[]{0, ys[i], zs[i], 12, ys[i], zs[i]})), legacy), 16, 0, 0));
        }
        return out;
    }

    static List<Face> pipeBends(boolean legacy) {
        List<Face> out = new ArrayList<>();
        PipeSpec thin = new PipeSpec(0.5, false, false);
        // 0.5-bore and 1.0-bore bends meeting across a block face
        out.addAll(voxelFaces(List.of(
            new PipePart(thin, new int[]{0, 4, 4, 8, 4, 4, 8, 12, 4, 16, 12, 4}),
            new PipePart(PipeSpec.IRON, new int[]{0, 4, 12, 8, 4, 12, 8, 12, 12, 16, 12, 12})
        ), legacy));
        out.addAll(TankPortPreviewTest.translate(voxelFaces(List.of(
            new PipePart(thin, new int[]{0, 12, 4, 10, 12, 4}),
            new PipePart(PipeSpec.IRON, new int[]{0, 12, 12, 10, 12, 12})
        ), legacy), 16, 0, 0));
        return out;
    }

    static Raster deviceScene(Path root, String model, List<Face> pipes, double[] fit, double yaw, double pitch) throws Exception {
        Path dir = root.resolve(model);
        var obj = ObjReader.read(dir.resolve(model + ".obj"), true);
        int[] size = new int[2];
        int[] tex = Sheet.readPng(dir.resolve("tex.png"), size);
        List<Face> scene = new ArrayList<>(obj.faces());
        scene.addAll(pipes);
        return TankPortPreviewTest.render(scene, tex, size, fit, yaw, pitch);
    }

    @Test
    void writePreviews() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null && !dir.isEmpty(), "pass -PcadPreviews=DIR to write previews");
        Path root = TankPortPreviewTest.cadRoot();

        // Row 1: pipe-to-pipe joints and bends (Before vs After)
        double[] fitRack = {4, 0, 0, 28, 16, 16};
        double[] fitBend = {0, 2, 2, 26, 16, 14};
        Raster.writeRow(Path.of(dir, "pipe-flanges-pipes.png"), List.of(
            TankPortPreviewTest.render(pipeRack(true), null, null, fitRack, 145, -24),
            TankPortPreviewTest.render(pipeRack(false), null, null, fitRack, 145, -24),
            TankPortPreviewTest.render(pipeBends(true), null, null, fitBend, 140, -22),
            TankPortPreviewTest.render(pipeBends(false), null, null, fitBend, 140, -22)
        ));

        // Row 2: pipes meeting real fluid devices (After; compare thin 0.5 sensor stub + 1.0 iron + 1.5 alloy)
        PipeSpec thin = new PipeSpec(0.5, false, false);
        // 1. FlorentineFlask: 0.5 sensor stub on oil outlet (z=16, y=12), 1.0 iron on water outlet (z=0, y=4)
        List<Face> flaskPipes = new ArrayList<>();
        PipePart fStub = new PipePart(thin, new int[]{8, 12, 0, 8, 12, FlangeStub.SENSOR_LENGTH});
        PipeSensorPart fSens = new PipeSensorPart(8, 12, 4, 1, fStub.bore(), PipeSensorPart.TEMPERATURE, 100);
        fSens.pin = true;
        flaskPipes.addAll(TankPortPreviewTest.translate(voxelFaces(List.of(fStub, fSens), false), 0, 0, 16));
        flaskPipes.addAll(TankPortPreviewTest.translate(voxelFaces(List.of(new PipePart(PipeSpec.IRON, new int[]{8, 4, 6, 8, 4, 16})), false), 0, 0, -16));

        // 2. InlinePump: 1.0 iron on z=0, 1.5 alloy on z=16 (both at y=4)
        List<Face> pumpPipes = new ArrayList<>();
        pumpPipes.addAll(TankPortPreviewTest.translate(voxelFaces(List.of(new PipePart(PipeSpec.IRON, new int[]{8, 4, 6, 8, 4, 16})), false), 0, 0, -16));
        pumpPipes.addAll(TankPortPreviewTest.translate(voxelFaces(List.of(new PipePart(PipeSpec.ALLOY, new int[]{8, 4, 0, 8, 4, 10})), false), 0, 0, 16));

        // 3. Boiler: 1.0 iron on feedwater (z=16, y=4), 1.5 alloy on top (y=16)
        List<Face> boilerPipes = new ArrayList<>();
        boilerPipes.addAll(TankPortPreviewTest.translate(voxelFaces(List.of(new PipePart(PipeSpec.IRON, new int[]{8, 4, 0, 8, 4, 10})), false), 0, 0, 16));
        boilerPipes.addAll(TankPortPreviewTest.translate(voxelFaces(List.of(new PipePart(PipeSpec.ALLOY, new int[]{8, 0, 8, 8, 10, 8})), false), 0, 16, 0));

        // 4. SteamCracker: 1.0 iron (z=4) and 1.5 alloy (z=12) on back IN flanges (x=16, y=4)
        List<Face> crackerPipes = new ArrayList<>();
        crackerPipes.addAll(TankPortPreviewTest.translate(voxelFaces(List.of(
            new PipePart(PipeSpec.IRON, new int[]{0, 4, 4, 10, 4, 4}),
            new PipePart(PipeSpec.ALLOY, new int[]{0, 4, 12, 10, 4, 12})
        ), false), 16, 0, 0));

        // 5. HeatExchanger: 1.0 iron on stream B (x=0, y=12, z=8) and 1.5 alloy on stream A (x=0, y=8, z=8)
        List<Face> hxPipes = new ArrayList<>();
        hxPipes.addAll(TankPortPreviewTest.translate(voxelFaces(List.of(
            new PipePart(PipeSpec.IRON, new int[]{6, 12, 8, 16, 12, 8}),
            new PipePart(PipeSpec.ALLOY, new int[]{6, 8, 8, 16, 8, 8})
        ), false), -16, 0, 0));

        Raster.writeRow(Path.of(dir, "pipe-flanges-devices.png"), List.of(
            deviceScene(root, "florentineflask", flaskPipes, new double[]{0, 0, -10, 16, 18, 24}, 145, -20),
            deviceScene(root, "inlinepump200v", pumpPipes, new double[]{0, 0, -10, 16, 16, 26}, 50, -22),
            deviceScene(root, "boiler", boilerPipes, new double[]{0, 0, 0, 16, 26, 26}, 55, -22),
            deviceScene(root, "steamcracker", crackerPipes, new double[]{0, 0, 0, 26, 16, 16}, -45, -22),
            deviceScene(root, "heatexchanger", hxPipes, new double[]{-10, 0, 0, 16, 16, 16}, 135, -22)
        ));
    }
}
