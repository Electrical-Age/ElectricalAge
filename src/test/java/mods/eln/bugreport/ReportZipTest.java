package mods.eln.bugreport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ReportZipTest {
    static byte[] noise(int n) {
        byte[] b = new byte[n];
        new Random(n).nextBytes(b);
        return b;
    }

    @Test
    void theRecordedStepsGoFirstAndTheReportStays() throws IOException {
        StringBuilder spikes = new StringBuilder();
        for (int i = 0; i < 20; i++) spikes.append("# at ").append(i).append('\n').append(java.util.HexFormat.of().formatHex(noise(2000 + i))).append("\n# end\n");
        Map<String, byte[]> f = new LinkedHashMap<>();
        f.put("report.json", noise(100));
        f.put("nodes.nbt", noise(5000));
        f.put(ReportZip.SPIKES, spikes.toString().getBytes(StandardCharsets.UTF_8));
        var some = ReportZip.read(ReportZip.pack(f, 30_000));
        String left = new String(some.get(ReportZip.SPIKES), StandardCharsets.UTF_8);
        assertTrue(left.startsWith("# at 0\n") && left.endsWith("# end\n") && left.length() < spikes.length(), "the newest whole records stay");
        assertArrayEquals(f.get("nodes.nbt"), some.get("nodes.nbt"));
        assertTrue(some.containsKey(ReportZip.CUT));
        assertEquals(java.util.Set.of("report.json", ReportZip.CUT), ReportZip.read(ReportZip.pack(f, 1500)).keySet());
        assertThrows(IOException.class, () -> ReportZip.pack(f, 50));
    }

    @Test
    void theFolderKeepsTheNewestAndLeavesOtherFilesAlone(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("notes.zip"), "mine");
        for (int i = 10; i < 40; i++) ReportZip.keep(dir, "eln-20260101-0000" + i + "-abc.zip", new byte[10]);
        try (var s = Files.list(dir)) {
            assertEquals(ReportZip.KEEP + 1, s.count());
        }
        assertTrue(Files.exists(dir.resolve("notes.zip")) && Files.exists(dir.resolve("eln-20260101-000039-abc.zip")));
        assertFalse(Files.exists(dir.resolve("eln-20260101-000010-abc.zip")));
    }

    @Test
    void aHostileZipIsRefused() throws IOException {
        for (String name : new String[]{"../x", "/etc/x", "a/../b", "a\\b", "C:x", "a" + "/a".repeat(5000)}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ZipOutputStream z = new ZipOutputStream(out)) {
                z.putNextEntry(new ZipEntry(name));
                z.write(1);
            }
            assertThrows(IOException.class, () -> ReportZip.read(out.toByteArray()), name);
        }
        ByteArrayOutputStream bomb = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bomb)) {
            z.putNextEntry(new ZipEntry("a"));
            z.write(new byte[100_001]);
        }
        assertThrows(IOException.class, () -> ReportZip.read(bomb.toByteArray(), 100_000));
        assertEquals(100_001, ReportZip.read(bomb.toByteArray(), 100_001).get("a").length);
    }
}
