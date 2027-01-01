package mods.eln.bed;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Decks that can be walked on, and what stands on them: those that stand still and level. An entity's move is made among a deck's
 * blocks as well, in the deck's own frame, by the game's own rules (it steps up on a slab there, too); its box is turned with
 * the deck, which for something as wide as it is long is as good. Every entity's move comes by here: with no deck near, that is
 * one look at a short list.
 */
public final class SolidDecks {
    private SolidDecks() {
    }

    /** A deck: the middle of its top, how it is turned, and its plot's place for that middle. */
    record Deck(Level level, Bed bed, double x, double y, double z, double cos, double sin, Vec3 about) {
        boolean near(AABB b, double dx, double dy, double dz) {
            double w = b.getXsize() / 2, r = REACH + w + Math.max(Math.abs(dx), Math.abs(dz)), cx = b.minX + w - x, cz = b.minZ + w - z;
            return cx < r && cx > -r && cz < r && cz > -r && b.minY - y < PlotGrid.HEIGHT + 1.5 + Math.abs(dy) && b.maxY - y > -1.1 - Math.abs(dy);
        }

        /** Into the deck's frame, and back. */
        double inX(double dx, double dz) {
            return dx * cos + dz * sin;
        }

        double inZ(double dx, double dz) {
            return dz * cos - dx * sin;
        }

        Vec3 out(Vec3 v) {
            return new Vec3(v.x * cos - v.z * sin, v.y, v.z * cos + v.x * sin);
        }

        /** This box, as wide and as high, where it is on the plot. */
        AABB in(AABB b) {
            double w = b.getXsize() / 2, l = b.getZsize() / 2, cx = b.minX + w - x, cz = b.minZ + l - z;
            double px = about.x + inX(cx, cz), pz = about.z + inZ(cx, cz), py = about.y + b.minY - y;
            return new AABB(px - w, py, pz - l, px + w, py + b.getYsize(), pz + l);
        }
    }

    /** From a deck's middle to the corners of its headboard. */
    private static final double REACH = 2.7;
    private static volatile Deck[] decks = {};

    /** Where this bed's deck is from now on, or that it isn't solid (or not level); whether it is solid somewhere it wasn't. */
    static synchronized boolean put(Level l, Bed bed, boolean solid) {
        Deck now = null;
        var pose = bed.logicalPose();
        var q = pose.orientation();
        if (solid && Math.abs(q.x()) < 1e-3 && Math.abs(q.z()) < 1e-3) {
            double yaw = 2 * Math.atan2(q.y(), q.w());
            var p = pose.position();
            var a = pose.rotationPoint();
            now = new Deck(l, bed, p.x(), p.y(), p.z(), Math.cos(yaw), -Math.sin(yaw), new Vec3(a.x(), a.y(), a.z()));
        }
        Deck[] had = decks;
        int at = -1;
        for (int i = 0; i < had.length; i++) if (had[i].bed == bed) at = i;
        if (now == null) {
            if (at < 0) return false;
            Deck[] less = new Deck[had.length - 1];
            System.arraycopy(had, 0, less, 0, at);
            System.arraycopy(had, at + 1, less, at, less.length - at);
            decks = less;
            return false;
        }
        if (at < 0) {
            Deck[] more = java.util.Arrays.copyOf(had, had.length + 1);
            more[had.length] = now;
            decks = more;
            return true;
        }
        if (had[at].equals(now)) return false;
        Deck[] same = had.clone();
        same[at] = now;
        decks = same;
        return true;
    }

    static synchronized void forget(Level l) {
        decks = java.util.Arrays.stream(decks).filter(d -> d.level != l).toArray(Deck[]::new);
    }

    private static @Nullable Deck near(Level l, AABB b, Vec3 move, int from) {
        Deck[] ds = decks;
        for (int i = from; i < ds.length; i++) if (ds[i].level == l && ds[i].near(b, move.x, move.y, move.z)) return ds[i];
        return null;
    }

    /** The entity's move, as far as the world (collide) and the decks let it. */
    public static Vec3 collide(Entity e, Vec3 move, UnaryOperator<Vec3> collide) {
        Deck[] ds = decks;
        if (ds.length == 0) return collide.apply(move);
        Level l = e.level();
        AABB box = e.getBoundingBox();
        boolean any = false;
        for (Deck d : ds) any |= d.level == l && d.near(box, move.x, move.y, move.z);
        if (!any) return collide.apply(move);
        // sliding along one thing can lead into the next: round and round until all of them let it be
        Vec3 m = move;
        for (int round = 0; round < ROUNDS; round++) {
            Vec3 to = through(ds, e, l, box, m, collide);
            if (to.distanceToSqr(m) < 1e-14) return to;
            m = to;
        }
        // in a corner between two of them that never ends: straight down (or up) only
        return through(ds, e, l, box, new Vec3(0, move.y, 0), collide);
    }

    private static final int ROUNDS = 5;

    /** The move cut short by each deck, then by the world. */
    private static Vec3 through(Deck[] ds, Entity e, Level l, AABB box, Vec3 move, UnaryOperator<Vec3> collide) {
        Vec3 on = move;
        for (Deck d : ds) if (d.level == l && d.near(box, on.x, on.y, on.z)) on = among(e, d, box, on, collide);
        return collide.apply(on);
    }

    /** The move as this deck lets it: the very same if nothing is in the way. */
    private static Vec3 among(Entity e, Deck d, AABB box, Vec3 move, UnaryOperator<Vec3> collide) {
        Vec3 in = new Vec3(d.inX(move.x, move.z), move.y, d.inZ(move.x, move.z)), got;
        e.setBoundingBox(d.in(box));
        try {
            got = collide.apply(in);
            // (the plots are so far out that rounding can leave a hair between a wall and who stands at it: the game takes closing it
            // for a step up, and would keep them hanging at the next seam. A step that gets nobody further than the move without it
            // is none)
            if (got.y > in.y && (got.x != in.x || got.z != in.z)) {
                Vec3 flat = Entity.collideBoundingBox(e, in, d.in(box), e.level(), List.of());
                if (Math.abs(got.horizontalDistanceSqr() - flat.horizontalDistanceSqr()) < 1e-12) got = flat;
            }
        } finally {
            e.setBoundingBox(box);
        }
        if (got.x == in.x && got.z == in.z) return got.y == in.y ? move : new Vec3(move.x, got.y, move.z);
        return d.out(got);
    }

    /** Is any deck's block in this box of the world? */
    public static boolean touches(@Nullable Entity e, Level l, AABB box) {
        for (Deck d : decks) if (d.level == l && d.near(box, 0, 0, 0) && !l.noBlockCollision(e, d.in(box))) return true;
        return false;
    }

    /** How far a client may be off about where a deck stands, blocks: it works that out from the bike as it sees it. */
    private static final double OFF = 0.03;

    /** Does a move from one box to another end in a deck's block that it wasn't in (server: what a client says of itself)? */
    public static boolean entered(Entity e, AABB from, AABB to) {
        Level l = e.level();
        for (Deck d : decks)
            if (d.level == l && d.near(to, 0, 0, 0) && !l.noBlockCollision(e, d.in(to).deflate(OFF)) && l.noBlockCollision(e, d.in(from).deflate(OFF))) return true;
        return false;
    }

    /** Does somebody stand where this block of a plot is to go? */
    public static boolean occupied(Level l, BlockPos pos, VoxelShape shape) {
        if (shape.isEmpty()) return false;
        Bed b = Beds.at(l, pos.getX() >> 4, pos.getZ() >> 4);
        for (Deck d : decks) {
            if (d.bed != b) continue;
            Vec3 middle = new Vec3(d.x, d.y, d.z);
            for (LivingEntity e : l.getEntitiesOfClass(LivingEntity.class, new AABB(middle, middle).inflate(REACH, PlotGrid.HEIGHT + 1, REACH), e -> e.blocksBuilding && !e.isRemoved() && !e.isSpectator())) {
                AABB at = d.in(e.getBoundingBox()).deflate(1e-6);
                for (AABB s : shape.toAabbs()) if (s.move(pos).intersects(at)) return true;
            }
        }
        return false;
    }

    /** The deck has come to stand: who is in it now is put on top of it, if nothing is in the way up (server). */
    static void lift(Bed bed) {
        for (Deck d : decks) {
            if (d.bed != bed) continue;
            Vec3 middle = new Vec3(d.x, d.y, d.z);
            List<Entity> in = d.level.getEntities((Entity) null, new AABB(middle, middle).inflate(REACH, PlotGrid.HEIGHT + 1, REACH),
                e -> !e.noPhysics && !e.isPassenger() && !e.isSpectator() && !(e instanceof BedCarrier) && !(e instanceof BlockAttachedEntity));
            for (Entity e : in) {
                AABB b = e.getBoundingBox();
                if (d.level.noBlockCollision(e, d.in(b).deflate(1e-6))) continue;
                for (int k = 0; k <= 16 * (PlotGrid.HEIGHT + 1); k++) {
                    double y = d.y + k / 16.0;
                    AABB up = b.move(0, y - b.minY, 0);
                    if (y < b.minY || !d.level.noBlockCollision(e, d.in(up).deflate(1e-6)) || !d.level.noCollision(e, up.deflate(1e-6))
                        || !d.level.noBlockCollision(e, b.minmax(up).deflate(1e-6))) continue;
                    if (e instanceof ServerPlayer p) p.teleportTo(e.getX(), y, e.getZ());
                    else e.setPos(e.getX(), y, e.getZ());
                    break;
                }
            }
        }
    }
}
