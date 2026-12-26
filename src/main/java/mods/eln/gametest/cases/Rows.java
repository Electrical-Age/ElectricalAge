package mods.eln.gametest.cases;

import mods.eln.gametest.TestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * A case's rows: what was looked at, what was got and what is wanted, added as the case runs and checked in its measure.
 * The text got must be the one wanted, exactly; one "..." in the one wanted stands for any text: "Pipe: ..." says how it
 * begins, "... waypoint" how it ends, "Pipe: ... waypoint" both.
 */
final class Rows {
    private record Row(String what, String got, String want) {
    }

    private final List<Row> rows = new ArrayList<>();

    void add(String what, Object got, Object want) {
        rows.add(new Row(what, String.valueOf(got), String.valueOf(want)));
    }

    /** One check a row, and one that there are any. */
    void check(TestContext c, String id) {
        c.check(id + ": ran", !rows.isEmpty(), "");
        for (Row r : rows) c.check(id + ": " + r.what, matches(r.got, r.want), r.got + " / " + r.want);
    }

    private static boolean matches(String got, String want) {
        int any = want.indexOf("...");
        if (any < 0) return got.equals(want);
        String begin = want.substring(0, any), end = want.substring(any + 3);
        return got.length() >= begin.length() + end.length() && got.startsWith(begin) && got.endsWith(end);
    }
}
