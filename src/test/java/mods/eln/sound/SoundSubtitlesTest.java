package mods.eln.sound;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every EA sound says what it is with subtitles on (todo #649: a turbine over speed read "Minecart rolls"): each event
 * in assets/eln/sounds.json has a subtitle whose key the generated en_us.json has (rerun runClientData after adding
 * one), and every EA sound named in the code is an event there. Vanilla sounds whose own subtitle would say something
 * else are played as EA events too, under their own subtitles (pipe_burst, burn_out, replicator_*).
 */
public class SoundSubtitlesTest {
    /** The project's root (the tests' working directory isn't it: from the resources path the build passes, as ApiDocSamplesTest). */
    static final Path ROOT = Path.of(System.getProperty("eln.resources", "src/main/resources")).toAbsolutePath().getParent().getParent().getParent();
    static final Path SOUNDS = ROOT.resolve("src/main/resources/assets/eln/sounds.json");
    static final Path LANG = ROOT.resolve("src/generated/resources/assets/eln/lang/en_us.json");
    static final Path SOURCES = ROOT.resolve("src/main/java");

    /** Events left without a subtitle on purpose (none: identical subtitles show as one line, and loops only while heard). */
    static final Set<String> SILENT = Set.of();

    /** An EA name literal ("eln:..."). */
    static final Pattern LITERAL = Pattern.compile("\"eln:([A-Za-z0-9_]+)\"");
    /** The bike's and drill's registry lookups by path. */
    static final Pattern LOOKUP = Pattern.compile("SOUND_EVENT\\.getValue\\(Identifier\\.fromNamespaceAndPath\\(\"eln\", \"([^\"]+)\"\\)");
    /** Descriptors that take their sound as a constructor argument, written over several lines: their arguments. */
    static final Pattern SOUND_DESCRIPTORS = Pattern.compile("new (?:ElectricalAlarm|WindTurbine|WaterTurbine)Descriptor\\((.*?)\\);", Pattern.DOTALL);

    /**
     * The EA sounds a source names: every "eln:..." literal on a line that mentions a sound (event lookups, sound commands,
     * looped sounds and their ternaries, descriptor sound setters, driveSound, Failure's sound(...)), the arguments of
     * the descriptors that take a sound, and the registry lookups by path. Lower case, without "eln:".
     */
    static Set<String> named(String src) {
        Set<String> out = new TreeSet<>();
        for (String line : src.split("\n"))
            if (line.toLowerCase(Locale.ROOT).contains("sound")) {
                Matcher m = LITERAL.matcher(line);
                while (m.find()) out.add(m.group(1).toLowerCase(Locale.ROOT));
            }
        Matcher d = SOUND_DESCRIPTORS.matcher(src);
        while (d.find()) {
            Matcher m = LITERAL.matcher(d.group(1));
            while (m.find()) out.add(m.group(1).toLowerCase(Locale.ROOT));
        }
        Matcher l = LOOKUP.matcher(src);
        while (l.find()) out.add(l.group(1).toLowerCase(Locale.ROOT));
        return out;
    }

    static JsonObject json(Path p) throws IOException {
        assertTrue(Files.isRegularFile(p), "no " + p.toAbsolutePath());
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    void everyEventHasASubtitleInTheLang() throws IOException {
        JsonObject sounds = json(SOUNDS), lang = json(LANG);
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, com.google.gson.JsonElement> e : sounds.entrySet()) {
            var sub = e.getValue().getAsJsonObject().get("subtitle");
            if (SILENT.contains(e.getKey())) {
                if (sub != null) problems.add(e.getKey() + ": has a subtitle but is listed silent");
                continue;
            }
            if (sub == null) problems.add(e.getKey() + ": no subtitle");
            else if (!sub.getAsString().startsWith("subtitles.eln.")) problems.add(e.getKey() + ": subtitle " + sub.getAsString() + " is not EA's");
            else if (!lang.has(sub.getAsString())) problems.add(e.getKey() + ": " + sub.getAsString() + " not in en_us.json");
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    /** Each way the code names a sound is seen (and an item id on a line without one is not). */
    @Test
    void findsEveryForm() {
        assertEquals(Set.of("gas_turbine_roar", "steam_hiss"), named("new LoopedSound(gas ? \"eln:gas_turbine_roar\" : \"eln:steam_hiss\", at) {"));
        assertEquals(Set.of("floppy_insert", "floppy_eject"), named("driveSound(m != null ? \"eln:floppy_insert\" : \"eln:floppy_eject\", 0.6f, 1f);"));
        assertEquals(Set.of("burn_out"), named("sound(w, pos, \"eln:burn_out\", 1.0f, 1.6f);"));
        assertEquals(Set.of("separator"), named("desc.setRunningSound(\"eln:separator\");"));
        assertEquals(Set.of("alarma"), named("desc = new ElectricalAlarmDescriptor(name,\n    obj.getObj(\"alarmmedium\"), 7, \"eln:alarma\", 11, 1f);"));
        assertEquals(Set.of("rotor_tone"), named("BuiltInRegistries.SOUND_EVENT.getValue(Identifier.fromNamespaceAndPath(\"eln\", \"rotor_tone\"));"));
        assertEquals(Set.of(), named("ItemStack s = stack(\"eln:copper_cable\");"));
    }

    @Test
    void everySoundTheCodeNamesIsAnEvent() throws IOException {
        JsonObject sounds = json(SOUNDS);
        Set<String> named = new TreeSet<>(), missing = new TreeSet<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".kt"))::iterator) {
                for (String key : named(Files.readString(f, StandardCharsets.UTF_8))) {
                    named.add(key);
                    if (!sounds.has(key)) missing.add("eln:" + key + " (" + SOURCES.relativize(f) + ")");
                }
            }
        }
        assertTrue(named.size() > 40, "the pattern finds the code's sounds: only " + named);
        assertTrue(missing.isEmpty(), "named in the code but not in sounds.json: " + missing);
    }
}
