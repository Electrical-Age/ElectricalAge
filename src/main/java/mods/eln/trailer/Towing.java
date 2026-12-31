package mods.eln.trailer;

import mods.eln.bike.BikePhysics;
import net.minecraft.util.Mth;

/**
 * A trailer behind the quad bike, apart from Minecraft (unit-tested). It has no physics: its place follows from the bike's and one
 * number, its own heading. Ahead its axle rolls towards the hitch. Backwards that rule makes every error grow, so there the
 * trailer leads and the bike follows it, which is steady again. Angles in degrees as the game's yaw, places in blocks.
 */
public final class Towing {
    private Towing() {
    }

    /** The bike's tow ball behind its middle, and the trailer's axle behind the ball. */
    public static final double BALL = 22.3 / 16, LENGTH = 54 / 16.0;
    /** The sharpest the two stand to each other: from here the steering waits for the trailer to come round. */
    public static final float MAX_ANGLE = 60;
    /** Top speed with a trailer, b/t (6 b/s). */
    public static volatile double VMAX = 0.3;
    /** What the server lets a driver's client be off by in a tick (degrees), and how far past MAX_ANGLE (the bike's own moves arrive later than the trailer's heading). */
    static final float SLACK = 5, MAX_SEEN = MAX_ANGLE + 20;

    /** The bike's middle and heading, and the trailer's heading. */
    public record Rig(double x, double z, double yaw, double trailer) {
        double ballX() {
            return x - BALL * dirX(yaw);
        }

        double ballZ() {
            return z - BALL * dirZ(yaw);
        }

        /** Where the trailer's axle is: its middle. */
        public double axleX() {
            return ballX() - LENGTH * dirX(trailer);
        }

        public double axleZ() {
            return ballZ() - LENGTH * dirZ(trailer);
        }

        /** The angle at the hitch. */
        public double angle() {
            return Mth.wrapDegrees(yaw - trailer);
        }

        /** The bike has gone here, turned like this: the axle rolls towards the ball. */
        public Rig dragged(double x, double z, double yaw) {
            Rig r = new Rig(x, z, yaw, trailer);
            return new Rig(x, z, yaw, heading(r.ballX() - axleX(), r.ballZ() - axleZ()));
        }

        Rig ahead(double v, double turn) {
            double y = yaw + turn;
            return dragged(x + v * dirX(y), z + v * dirZ(y), y);
        }

        /** The trailer backs up by v, turned like this, and pushes the ball along; the bike's middle follows the ball. */
        Rig back(double v, double turn) {
            double t = trailer + turn, bx = axleX() - v * dirX(t) + LENGTH * dirX(t), bz = axleZ() - v * dirZ(t) + LENGTH * dirZ(t);
            double y = heading(x - bx, z - bz);
            return new Rig(bx + BALL * dirX(y), bz + BALL * dirZ(y), y, t);
        }
    }

    public static double dirX(double yaw) {
        return -Math.sin(Math.toRadians(yaw));
    }

    public static double dirZ(double yaw) {
        return Math.cos(Math.toRadians(yaw));
    }

    static double heading(double dx, double dz) {
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    /**
     * A tick of driving at v (b/t, backwards negative) with the driver looking this way. Ahead the bike turns to their look;
     * backing, the end of the trailer that is nearer to it does.
     */
    public static Rig drive(Rig r, double v, float look) {
        if (v == 0) return r;
        double from = v > 0 ? r.yaw : r.trailer, off = Mth.wrapDegrees(look - from);
        if (v < 0 && Math.abs(off) > 90) off = Mth.wrapDegrees(off + 180);
        double most = BikePhysics.turnRate(v), want = Math.clamp(off, -most, most);
        double limit = Math.max(MAX_ANGLE, Math.abs(r.angle()));
        Rig n = step(r, v, want);
        if (Math.abs(n.angle()) <= limit) return n;
        // the largest part of the turn that keeps the angle (none at all always eases it, or keeps it)
        double lo = 0, hi = 1;
        for (int i = 0; i < 12; i++) {
            double mid = (lo + hi) / 2;
            if (Math.abs(step(r, v, want * mid).angle()) <= limit) lo = mid;
            else hi = mid;
        }
        return step(r, v, want * lo);
    }

    private static Rig step(Rig r, double v, double turn) {
        return v > 0 ? r.ahead(v, turn) : r.back(-v, turn);
    }

    /** The most a trailer's heading can change while its bike moves this far and turns this much (degrees). */
    public static double swing(double moved, double turned) {
        return Math.toDegrees((moved + BALL * Math.toRadians(Math.abs(turned))) / LENGTH);
    }

    /** What the server makes of the heading its driver's client says: at most so much swing from the one it has, and within reach of the bike's. */
    public static double believed(double had, double said, double swing, double bikeYaw) {
        double d = Math.clamp(Mth.wrapDegrees(said - had), -swing - SLACK, swing + SLACK);
        return bikeYaw + Math.clamp(Mth.wrapDegrees(had + d - bikeYaw), -MAX_SEEN, MAX_SEEN);
    }
}
