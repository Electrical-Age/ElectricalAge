package mods.eln.gametest.cases;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.misc.Direction;
import mods.eln.sixnode.lampsocket.LampSocketElement;
import mods.eln.sixnode.lampsupply.LampSupplyElement;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;

import java.util.List;

import static mods.eln.gametest.cases.Wp9aCases.orient;

/**
 * A lamp socket refuses natural monster spawns near it only while it is lit (Baughn 2026-10-27: an unlit socket doing it
 * is a bug); spawn eggs, spawners and endermen are let be (nero 2026-12-02: egg and soul-gem mobs vanished under lamps).
 * A socket with a small 50 V bulb on a Lamp Supply channel, powered or not; spawn checks 3 and 11 blocks away.
 */
public final class LampMonsterCases {
    private LampMonsterCases() {
    }

    public static void addTo(List<TestCase> cases) {
        cases.add(new LampMonsterCase(true));
        cases.add(new LampMonsterCase(false));
    }

    static final class LampMonsterCase implements TestCase {
        final boolean powered;
        LampSocketElement lamp;

        LampMonsterCase(boolean powered) {
            this.powered = powered;
        }

        public String id() {
            return "lamp_monsters_" + (powered ? "lit" : "unlit");
        }

        public int width() {
            return 9;
        }

        public int ticks() {
            return 100;
        }

        public void build(TestContext ctx) {
            String ch = "eln lamp monsters " + id() + " " + System.nanoTime();
            if (powered) ctx.source(Wp9aCases.SOURCE, ctx.at(0, 1, 1), 50);
            ctx.placeSix(Wp9aCases.LV_CABLE, ctx.at(1, 1, 1));
            LampSupplyElement supply = (LampSupplyElement) ctx.placeSix(Ids.six("Lamp Supply"), ctx.at(2, 1, 1));
            orient(supply, f -> f, Direction.XN);
            supply.networkUnserialize(ctx.stream(o -> {
                o.writeByte(LampSupplyElement.setPowerName);
                o.writeByte(0);
                o.writeUTF(ch);
            }));
            lamp = (LampSocketElement) ctx.placeSix(LampLightCases.LAMP_ID << 6, ctx.at(6, 1, 1));
            lamp.getInventory().setItem(0, Eln.sharedItem.getDescriptor(LampLightCases.BULB_ID << 6).newItemStack());
            lamp.getInventory().setChanged();
            lamp.networkUnserialize(ctx.stream(o -> {
                o.writeByte(4); // LampSocketElement.setChannel
                o.writeUTF(ch);
            }));
        }

        public void measure(TestContext ctx) {
            Object process = TestContext.field(lamp, "lampProcess");
            int light = TestContext.<Integer>field(process, "light");
            var p = ctx.at(3, 1, 1);
            boolean natural = refused(ctx, EntityTypes.ZOMBIE, EntitySpawnReason.NATURAL, p);
            boolean egg = refused(ctx, EntityTypes.ZOMBIE, EntitySpawnReason.SPAWN_ITEM_USE, p);
            boolean spawner = refused(ctx, EntityTypes.ZOMBIE, EntitySpawnReason.SPAWNER, p);
            boolean enderman = refused(ctx, EntityTypes.ENDERMAN, EntitySpawnReason.NATURAL, p);
            boolean far = refused(ctx, EntityTypes.ZOMBIE, EntitySpawnReason.NATURAL, ctx.at(6, 1, 12));
            String detail = "lamp light " + light + ", refused: natural " + natural + ", egg " + egg + ", spawner "
                + spawner + ", enderman " + enderman + ", natural 11 blocks away " + far;
            ctx.line(detail);
            if (powered) {
                ctx.check("the lamp is lit", light > 0, detail);
                ctx.check("a lit lamp refuses a natural zombie spawn 3 blocks away", natural, detail);
                ctx.check("a lit lamp lets a spawn egg, a spawner and an enderman be", !egg && !spawner && !enderman, detail);
                ctx.check("a lit lamp leaves natural spawns out of range alone", !far, detail);
            } else {
                ctx.check("the lamp is dark", light == 0, detail);
                ctx.check("a dark lamp leaves natural spawns alone", !natural, detail);
            }
        }

        /** Posts the spawn position check a mob of {@code type} at {@code p} would get; is it refused? */
        static boolean refused(TestContext ctx, EntityType<? extends Mob> type, EntitySpawnReason why, BlockPos p) {
            Mob mob = type.create(ctx.level(), why);
            mob.setPos(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            var e = NeoForge.EVENT_BUS.post(new MobSpawnEvent.PositionCheck(mob, ctx.level(), why, null));
            mob.discard();
            return e.getResult() == MobSpawnEvent.PositionCheck.Result.FAIL;
        }
    }
}
