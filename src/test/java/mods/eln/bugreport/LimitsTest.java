package mods.eln.bugreport;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LimitsTest {
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID();
    final Limits<String> l = new Limits<>();

    @Test
    void gatheringWaitsPerPlayer() {
        assertEquals(0, l.collect(a, 1000));
        assertEquals(Limits.COLLECT_EVERY - 500, l.collect(a, 1500));
        assertEquals(0, l.collect(b, 1500));
        assertEquals(0, l.collect(a, 1000 + Limits.COLLECT_EVERY));
    }

    @Test
    void aReportIsItsPlayersOnceAndForAWhile() {
        l.offer("t", a, "r", 0);
        assertNull(l.take("t", b, 1), "somebody else's click");
        assertEquals("r", l.take("t", a, 1));
        assertNull(l.take("t", a, 1), "a second click");
        l.offer("u", a, "r", 0);
        assertNull(l.take("u", a, Limits.EXPIRES));
        l.offer("v", a, "1", 0);
        l.offer("w", a, "2", 0);
        assertFalse(l.has("v", a, 1), "one a player");
        for (int i = 0; i < Limits.MAX_PENDING; i++) l.offer("p" + i, UUID.randomUUID(), "x", 1);
        assertFalse(l.has("w", a, 1), "the oldest goes");
    }

    @Test
    void uploadsAreLimitedPerPlayerAndPerServer() {
        assertEquals(0, l.upload(a, 0));
        l.uploaded(a, true);
        assertTrue(l.upload(a, 1) > 0);
        assertEquals(0, l.upload(b, 1));
        l.uploaded(b, false);
        assertEquals(0, l.upload(b, 2), "a failed one may be tried again");
        assertEquals(0, l.upload(UUID.randomUUID(), 2));
        assertTrue(l.upload(UUID.randomUUID(), 2) > 0, "two at once");
        l.uploaded(b, true);
        for (int i = 0; i < 2; i++) {
            assertEquals(0, l.upload(UUID.randomUUID(), 3));
            l.uploaded(b, true);
        }
        assertEquals(Limits.HOUR - 4, l.upload(UUID.randomUUID(), 4), "the hour is used up");
        assertEquals(0, l.upload(UUID.randomUUID(), Limits.HOUR));
    }

    @Test
    void onePlayerCantUseUpTheServersShare() {
        for (int i = 0; i < Limits.UPLOADS_A_PLAYER; i++) {
            assertEquals(0, l.upload(a, i * Limits.UPLOAD_EVERY));
            l.uploaded(a, true);
        }
        assertTrue(l.upload(a, Limits.UPLOADS_A_PLAYER * Limits.UPLOAD_EVERY) > 0);
        assertEquals(0, l.upload(b, Limits.UPLOADS_A_PLAYER * Limits.UPLOAD_EVERY));
    }

    @Test
    void aDayHasItsLimitToo() {
        long t = 0;
        for (int i = 0; i < Limits.UPLOADS_A_DAY; i++, t += Limits.HOUR / 2) {
            UUID who = UUID.randomUUID();
            assertEquals(0, l.upload(who, t));
            l.uploaded(who, true);
        }
        assertEquals(Limits.DAY - t, l.upload(b, t));
    }
}
