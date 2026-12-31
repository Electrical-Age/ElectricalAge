package mods.eln.bugreport;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** A report's zip: written within the service's size limit, kept in a bounded folder, and read back with limits. */
public final class ReportZip {
    private ReportZip() {
    }

    /** The upload service takes no more (its limit is 8 MB). */
    public static final int MAX_ZIP = 7_500_000;
    /** The folder keeps this many reports, and this much. */
    static final int KEEP = 20;
    static final long KEEP_BYTES = 64L << 20;
    static final int MAX_ENTRIES = 2_000;
    static final int MAX_UNPACKED = 256 << 20;

    static final String SPIKES = "fluid/spikes.txt", CUT = "cut.txt";
    /** What goes first when a report is too large: the recorded steps (their older half at a time), then these. */
    private static final List<String> CUT_ORDER = List.of("electrical.falstad.txt", "devices.json", "electrical.txt", "thermal.txt", "nodes.nbt", "electrical.json");

    static byte[] pack(Map<String, byte[]> files, int limit) throws IOException {
        Map<String, byte[]> left = new LinkedHashMap<>(files);
        List<String> cut = new ArrayList<>();
        while (true) {
            byte[] zip = zip(left);
            if (zip.length <= limit) return zip;
            byte[] spikes = left.get(SPIKES);
            if (spikes != null) {
                byte[] half = olderHalfOff(spikes);
                if (half.length == 0) left.remove(SPIKES);
                else left.put(SPIKES, half);
                cut.add(SPIKES + ": " + half.length + " of " + spikes.length + " bytes left");
            } else {
                String next = CUT_ORDER.stream().filter(left::containsKey).findFirst().orElse(null);
                if (next == null) next = left.keySet().stream().filter(f -> !f.equals("report.json") && !f.equals(CUT))
                    .max(java.util.Comparator.comparingInt(f -> left.get(f).length)).orElse(null);
                if (next == null) throw new IOException("the report stays over " + limit + " bytes");
                left.remove(next);
                cut.add(next + ": left out");
            }
            left.put(CUT, String.join("\n", cut).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Records run newest first, each ending in "# end": the first half of the text, to its last whole record. */
    static byte[] olderHalfOff(byte[] spikes) {
        String s = new String(spikes, StandardCharsets.UTF_8);
        int end = s.lastIndexOf("# end\n", s.length() / 2);
        return end < 0 ? new byte[0] : s.substring(0, end + 6).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] zip(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (var e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    /** Write a report into its folder, whose oldest reports go when it holds too many. */
    static Path keep(Path dir, String name, byte[] zip) throws IOException {
        Files.createDirectories(dir);
        Path file = dir.resolve(name);
        Files.write(file, zip);
        List<Path> all;
        try (Stream<Path> s = Files.list(dir)) {
            all = s.filter(p -> p.getFileName().toString().matches("eln-\\d{8}-\\d{6}-[0-9a-f]+\\.zip"))
                .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed()).toList();
        }
        long bytes = 0;
        for (int i = 0; i < all.size(); i++) {
            bytes += Files.size(all.get(i));
            if (i > 0 && (i >= KEEP || bytes > KEEP_BYTES)) Files.deleteIfExists(all.get(i));
        }
        return file;
    }

    /** A report's files. It may come from anybody: names, counts and sizes are checked, and nothing is written. */
    public static Map<String, byte[]> read(byte[] zip) throws IOException {
        return read(zip, MAX_UNPACKED);
    }

    static Map<String, byte[]> read(byte[] zip, int maxUnpacked) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        int total = 0;
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                String name = e.getName();
                if (out.size() >= MAX_ENTRIES) throw new IOException("too many files");
                if (name.length() > 100 || !name.matches("[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*(/[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)*)*")) throw new IOException("a file name that isn't a report's");
                byte[] data = z.readNBytes(maxUnpacked - total + 1);
                total += data.length;
                if (total > maxUnpacked) throw new IOException("too large unpacked");
                if (out.put(name, data) != null) throw new IOException("a file twice");
            }
        }
        return out;
    }
}
