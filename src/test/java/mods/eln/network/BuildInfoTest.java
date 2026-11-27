package mods.eln.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The build commit is baked into the jar and versions the network channel (a mismatched pack is refused at login). */
class BuildInfoTest {
    @Test
    void commitIsBakedIn() {
        // built outside a git checkout (a source copy) there is no commit to bake in: "unknown"
        org.junit.jupiter.api.Assumptions.assumeFalse("unknown".equals(BuildInfo.COMMIT), "not built from a git checkout");
        assertTrue(BuildInfo.COMMIT.matches("[0-9a-f]{7,40}(-dirty)?"), BuildInfo.COMMIT);
        assertEquals("1+" + BuildInfo.COMMIT, BuildInfo.channelVersion("1"));
    }
}
