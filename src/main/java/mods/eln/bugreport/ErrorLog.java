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
    static final int MAX_LINES = 100, MAX_CHARS = 8_000;
    static final ErrorLog INSTANCE = new ErrorLog();
    private final ArrayDeque<String> kept = new ArrayDeque<>();
    private String last = "";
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
            keep(Instant.ofEpochMilli(e.getTimeMillis()) + " " + text);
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
        if (repeats > 0) keep("  (the last one " + repeats + " times more)");
        repeats = 0;
    }

    private void keep(String s) {
        kept.addLast(s);
        while (kept.size() > MAX_LINES) kept.removeFirst();
    }

    List<String> lines() {
        synchronized (kept) {
            flushRepeats();
            return List.copyOf(kept);
        }
    }
}
