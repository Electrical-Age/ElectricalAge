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

    /** Where the code names an EA sound by a literal: the event lookups, sound commands, looped sounds, descriptor sound
     *  setters, Failure's sound(w, pos, name, ...), the bike's and drill's registry lookups. */
    static final Pattern NAMED = Pattern.compile(
        "(?:ElnSounds\\.event|SoundCommand|LoopedSound|set\\w*Sound|\\bsound\\(w, pos,)\\(?\\s*\"([^\"]+)\"|SOUND_EVENT\\.getValue\\(Identifier\\.fromNamespaceAndPath\\(\"eln\", \"([^\"]+)\"\\)");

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

    @Test
    void everySoundTheCodeNamesIsAnEvent() throws IOException {
        JsonObject sounds = json(SOUNDS);
        Set<String> named = new TreeSet<>(), missing = new TreeSet<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java") || p.toString().endsWith(".kt"))::iterator) {
                Matcher m = NAMED.matcher(Files.readString(f, StandardCharsets.UTF_8));
                while (m.find()) {
                    String name = m.group(1) != null ? m.group(1) : "eln:" + m.group(2);
                    if (!name.startsWith("eln:")) continue;   // (1.7.10 vanilla names: ElnSounds.LEGACY)
                    String key = name.substring(4).toLowerCase(Locale.ROOT);
                    named.add(key);
                    if (!sounds.has(key)) missing.add(name + " (" + SOURCES.relativize(f) + ")");
                }
            }
        }
        assertTrue(named.size() > 40, "the pattern finds the code's sounds: only " + named);
        assertTrue(missing.isEmpty(), "named in the code but not in sounds.json: " + missing);
    }
}
