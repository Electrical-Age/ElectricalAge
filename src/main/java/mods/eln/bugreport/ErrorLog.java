package mods.eln.bugreport;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;

/**
 * EA's latest warnings and errors, for bug reports: what its own loggers write, and any error thrown through its code.
 * Kept in memory as they are logged, so a report never reads the server's log file, which holds other things (chat).
 */
final class ErrorLog extends AbstractAppender {
    static final int MAX_LINES = 100, MAX_CHARS = 8_000, MAX_ALIKE = 10;
    static final ErrorLog INSTANCE = new ErrorLog();
    /** A line, and what it starts with: many alike may not push out the rest. */
    private record Line(String start, String text) {
    }

    private final ArrayDeque<Line> kept = new ArrayDeque<>();
    private String last = "", lastStart = "";
    private int repeats;

    private ErrorLog() {
        super("eln-bugreport", null, null, true, Property.EMPTY_ARRAY);
    }

    static void install() {
        if (!(LogManager.getRootLogger() instanceof Logger root)) return;
        INSTANCE.start();
        root.addAppender(INSTANCE);
    }

    @Override
    public void append(LogEvent e) {
        if (!wanted(e.getLevel(), e.getLoggerName(), e.getThrown())) return;
        StringWriter s = new StringWriter();
        s.append(e.getLevel().name()).append(" [").append(e.getLoggerName()).append("] ").append(e.getMessage().getFormattedMessage());
        if (e.getThrown() != null) {
            s.append('\n');
            e.getThrown().printStackTrace(new PrintWriter(s));
        }
        String text = s.toString();
        if (text.length() > MAX_CHARS) text = text.substring(0, MAX_CHARS) + " ...";
        synchronized (kept) {
            if (text.equals(last)) {
                repeats++;
                return;
            }
            flushRepeats();
            last = text;
            lastStart = text.substring(0, Math.min(40, text.length()));
            keep(lastStart, Instant.ofEpochMilli(e.getTimeMillis()) + " " + text);
        }
    }

    /** EA's own loggers but the computers' (players' programs write there), or an exception through EA's code. */
    static boolean wanted(Level level, String logger, Throwable thrown) {
        if (!level.isMoreSpecificThan(Level.WARN)) return false;
        if (logger != null && logger.startsWith("eln.computer")) return false;
        if (logger != null && (logger.equals("eln") || logger.startsWith("eln.") || logger.startsWith("mods.eln"))) return true;
        for (Throwable t = thrown; t != null; t = t.getCause() == t ? null : t.getCause())
            for (StackTraceElement x : t.getStackTrace()) if (x.getClassName().startsWith("mods.eln.")) return true;
        return false;
    }

    private void flushRepeats() {
        if (repeats > 0) keep(lastStart, "  (the last one " + repeats + " times more)");
        repeats = 0;
    }

    private void keep(String start, String text) {
        if (kept.stream().filter(l -> l.start.equals(start)).count() >= MAX_ALIKE)
            kept.remove(kept.stream().filter(l -> l.start.equals(start)).findFirst().orElseThrow());
        kept.addLast(new Line(start, text));
        while (kept.size() > MAX_LINES) kept.removeFirst();
    }

    List<String> lines() {
        synchronized (kept) {
            flushRepeats();
            return kept.stream().map(Line::text).toList();
        }
    }

    /** A server stopped: its trouble is not the next world's. */
    void clear() {
        synchronized (kept) {
            kept.clear();
            last = "";
            repeats = 0;
        }
    }
}
