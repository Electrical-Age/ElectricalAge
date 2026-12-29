package mods.eln.bugreport;

import org.apache.logging.log4j.Level;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ErrorLogTest {
    @Test
    void onlyEasOwnTrouble() {
        assertTrue(ErrorLog.wanted(Level.WARN, "eln", null));
        assertTrue(ErrorLog.wanted(Level.ERROR, "eln.api", null));
        assertFalse(ErrorLog.wanted(Level.INFO, "eln", null));
        assertFalse(ErrorLog.wanted(Level.ERROR, "eln.computer", new RuntimeException()), "players' programs write there");
        assertFalse(ErrorLog.wanted(Level.ERROR, "net.minecraft.server.MinecraftServer", null));
        Exception ours = new IllegalStateException();   // (thrown in mods.eln)
        assertTrue(ErrorLog.wanted(Level.ERROR, "net.minecraft.server.MinecraftServer", new RuntimeException(ours)));
        ours.setStackTrace(new StackTraceElement[0]);
        assertFalse(ErrorLog.wanted(Level.ERROR, "other", ours));
    }
}
