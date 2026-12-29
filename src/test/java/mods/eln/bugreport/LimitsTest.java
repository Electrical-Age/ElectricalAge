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
        assertEquals("w", l.offered(a));
        assertEquals("", l.offered(b));
        assertFalse(l.has("v", a, 1), "one a player");
        for (int i = 0; i < Limits.MAX_PENDING; i++) l.offer("p" + i, UUID.randomUUID(), "x", 1);
        assertFalse(l.has("w", a, 1), "the oldest goes");
    }

    @Test
    void uploadsAreLimitedPerPlayerAndPerServer() {
        assertEquals(0, l.upload(a, 0));
        l.uploaded(a, 5, true);
        assertEquals(Limits.UPLOAD_EVERY - 1, l.upload(a, 6));
        assertEquals(0, l.upload(b, 6));
        l.uploaded(b, 6, false);
        assertEquals(0, l.upload(b, 7), "a failed one may be tried again");
        assertEquals(0, l.upload(UUID.randomUUID(), 7));
        assertTrue(l.upload(UUID.randomUUID(), 7) > 0, "two at once");
        l.uploaded(b, 8, false);
        assertEquals(Limits.HOUR - 2, l.upload(b, 8), "failed ones count for the hour");
        assertEquals(0, l.upload(UUID.randomUUID(), 8));
        l.uploaded(b, 8, true);
        l.uploaded(b, 8, true);
        assertEquals(Limits.HOUR - 9, l.upload(UUID.randomUUID(), 9), "the server's hour is used up");
    }

    @Test
    void onePlayerCantUseUpTheServersShare() {
        int n = 0;
        for (long t = 0; t < Limits.DAY; t += Limits.COLLECT_EVERY)
            if (l.upload(a, t) == 0) {
                l.uploaded(a, t, n++ % 2 == 0);
            }
        assertEquals(Limits.UPLOADS_A_PLAYER_A_DAY, n);
        assertEquals(0, l.upload(b, Limits.DAY - 1));
    }

    @Test
    void aDayHasItsLimitToo() {
        long t = 0;
        for (int i = 0; i < Limits.UPLOADS_A_DAY; i++, t += Limits.HOUR / 2) {
            UUID who = UUID.randomUUID();
            assertEquals(0, l.upload(who, t));
            l.uploaded(who, t, true);
        }
        assertEquals(Limits.DAY - t, l.upload(b, t));
    }
}
