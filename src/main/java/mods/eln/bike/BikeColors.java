package mods.eln.bike;

import mods.eln.vehicle.PaintPick;
import mods.eln.vehicle.RiddenVehicle;
import net.minecraft.world.phys.Vec3;

/**
 * The bike's paint (Baughn 2026-10-28: "dyeable, preferably per frame element"): four groups, each a vanilla dye colour
 * or its default (the frame's and fork's EA blue, the trunk's slate, the saddle's leather). Right-click a part with a
 * dye to paint its group (BikeModel.Group has the parts). Saved on the entity and, picked up, on its item.
 */
public final class BikeColors {
    private BikeColors() {
    }

    public static final int FRAME = 0, FORK = 1, TRUNK = 2, SADDLE = 3, GROUPS = 4;

    /** The tint for group g of a bike of this type (its own defaults: the terrain bike is orange with a dark fork). */
    public static int tint(BikeType type, int g, int stored) {
        return stored == RiddenVehicle.DEFAULT_COLOR ? type.defaultColor(g) : stored;
    }

    /**
     * Which group a look ray (eye, unit direction, in the world) meets first on a bike at pos facing yaw (degrees), or
     * -1: the ray in the bike's frame (side, up, forward: yaw-rotated, so the boxes turn with the bike) against a box per
     * part, nearest hit wins. Not the entity's bounding box: that is 0.8 square and says nothing about which part
     * (AdventurAgent: side-on clicks on the frame missed, a saddle click painted the trunk).
     */
    public static int pick(Vec3 eye, Vec3 dir, Vec3 pos, float yaw) {
        return PaintPick.first(PaintPick.inFrame(eye.subtract(pos), yaw), PaintPick.inFrame(dir, yaw), BOXES);
    }

    /** Margin round each drawn part (blocks): a little generous, but the saddle and trunk meet halfway between them. */
    static final double MARGIN = 0.03;

    /**
     * PaintPick's boxes, {group, side, up, forward from, side, up, forward to}, in blocks, from BikeGeometry (the boxes
     * BikeModel draws), so they follow the model: forward = -z / 16, up = (24 - y) / 16, side = x / 16; the saddle (with its post),
     * the trunk and lid, the fork, and the frame as three boxes.
     */
    static final java.util.List<double[]> BOXES = boxes();

    static double[] fromModel(int group, float[] b, double margin) {
        double half = Math.max(Math.abs(b[0]), Math.abs(b[3])) / 16 + margin;
        return new double[]{group, -half, (24 - b[4]) / 16 - margin, -b[5] / 16 - margin, half, (24 - b[1]) / 16 + margin, -b[2] / 16 + margin};
    }

    static java.util.List<double[]> boxes() {
        double[] saddle = fromModel(SADDLE, BikeGeometry.saddle(), MARGIN), trunk = fromModel(TRUNK, BikeGeometry.trunk(), MARGIN);
        // between them, the line halfway: the saddle's back and the trunk's front stop there
        double mid = (-BikeGeometry.saddle()[5] / 16 + -BikeGeometry.trunk()[2] / 16) / 2;
        saddle[3] = Math.max(saddle[3], mid);
        trunk[6] = Math.min(trunk[6], mid);
        saddle[2] -= 0.08;   // (and its post, below)
        java.util.List<double[]> out = new java.util.ArrayList<>(java.util.List.of(saddle, trunk, fromModel(FORK, BikeGeometry.fork(), MARGIN)));
        for (float[] f : BikeGeometry.frame()) out.add(fromModel(FRAME, f, MARGIN));
        return out;
    }
}
