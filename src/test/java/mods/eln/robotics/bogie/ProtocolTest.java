package mods.eln.robotics.bogie;

import mods.eln.bus.Packet;
import mods.eln.robotics.bogie.Protocol.Command;
import mods.eln.robotics.bogie.Protocol.Op;
import mods.eln.robotics.bogie.Protocol.Result;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The robots' bus protocol: arguments, answers in parts, and requests sent again. */
class ProtocolTest {
    @Test
    void commandsReadBack() {
        for (Command c : List.of(new Command.Describe(), new Command.Stop(), new Command.Move(Direction.WEST, 300), new Command.MoveRel(Protocol.Way.DOWN, 1),
            new Command.Turn(-1), new Command.Turn(1), new Command.Turn(2), new Command.Goto("grove-nw")))
            assertEquals(c, Protocol.read(Protocol.op(c), Protocol.args(c)));
    }

    /** Any bytes at all: read, or refused; never an exception. */
    @Property
    void anyBytes(@ForAll @Size(max = 63) byte[] args) {
        for (Op op : Op.values()) {
            Command c = Protocol.read(op, args);
            if (c != null) assertArrayEquals(args, Protocol.args(c));
        }
    }

    @Test
    void numbersAreTheirOwn() {
        var ids = new HashSet<Integer>();
        for (Op o : Op.values()) {
            assertTrue(ids.add(o.id) && o.id < 0x40, "room for ACK and DONE");
            assertSame(o, Op.byId(o.id));
        }
        for (Result r : Result.values()) assertSame(r, Result.byId(r.id));
    }

    @Property
    void contentsInParts(@ForAll @Size(max = 700) byte[] bytes) {
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        var frames = Protocol.contents(Op.DESCRIBE, 200, bytes);
        for (int i = 0; i < frames.size(); i++) {
            byte[] d = frames.get(i).data();
            assertTrue(d.length <= Packet.MAX_DATA);
            assertEquals(List.of(200, 0, i, frames.size()), List.of(d[0] & 0xFF, (int) d[1], d[2] & 0xFF, d[3] & 0xFF));
            got.write(d, 4, d.length - 4);
        }
        assertArrayEquals(bytes, got.toByteArray());
    }

    @Test
    void sentAgainAnsweredAgain() {
        Retries r = new Retries();
        byte[] args = {0, 0, 4}, other = {0, 0, 5};
        assertNull(r.seen(0, 17, 9, 2, args));
        var e = r.begin(17, 9, 2, args);
        assertEquals(List.of(), r.seen(1, 17, 9, 2, args), "running, nothing said yet: still not done twice");
        var ack = Protocol.ack(Op.MOVE_REL, 9, Result.OK);
        e.answered(ack);
        assertEquals(List.of(ack), r.seen(5000, 17, 9, 2, args), "a long move is kept while it runs");
        assertNull(r.seen(5000, 18, 9, 2, args), "another sender's");
        assertNull(r.seen(5000, 17, 9, 2, other), "the same seq come round for something else");
        var done = Protocol.done(Op.MOVE_REL, 9, Result.BLOCKED);
        e.answered(done);
        e.over(5000);
        assertEquals(List.of(ack, done), r.seen(5000 + Retries.KEEP, 17, 9, 2, args));
        assertNull(r.seen(5001 + Retries.KEEP, 17, 9, 2, args), "long over: a new request");
    }

    @Test
    void onlySoManyKept() {
        Retries r = new Retries();
        for (int i = 0; i < 3 * Retries.MAX; i++) r.begin(17 + i / 200, i % 200, 2, new byte[]{1});
        assertNull(r.seen(0, 17, 1, 2, new byte[]{1}));
        assertNotNull(r.seen(0, 17, 3 * Retries.MAX - 1, 2, new byte[]{1}));
    }
}
