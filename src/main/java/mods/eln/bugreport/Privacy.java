package mods.eln.bugreport;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * What keeps players' own text out of a bug report. Saved data: a text goes in only under a key known to hold none of
 * it (KEPT) or if it names something registered; any other, today's or a later device's, is replaced by a code (a
 * channel, a name, the energy meter's password). The same text gets the same code, so a transmitter still matches its
 * receiver. The codes are keyed with a secret that is thrown away with this object, so they can't be guessed back.
 * Items keep what they are and EA's own data on them, not names, book pages or contents.
 */
final class Privacy {
    /** Keys whose texts EA writes itself, or that a player's program needs to be understood (expression). */
    private static final Set<String> KEPT = Set.of("tag", "mode", "expression", "tier", "burnt", "sp", "kind", "legacyCore", "FluidName");
    private static final Pattern KEPT_ENDINGS = Pattern.compile(".*(trip|lastTrip|unitName)");
    /** Number arrays that could hold a player's id. */
    private static final Pattern PERSON = Pattern.compile("(?i).*(owner|uuid|player|placer|who|author|profile|thrower).*");
    private static final Pattern UUID_TEXT = Pattern.compile("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b");
    private static final Pattern IP = Pattern.compile("(?<![\\w.])(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d{1,5})?(?![\\w.])");
    private static final Pattern IP6 = Pattern.compile("(?i)(?<![\\w:])(?:[0-9a-f]{1,4}:){3,7}(?::?[0-9a-f]{1,4}){1,4}(?![\\w:])");

    private final Mac mac;
    private final Predicate<String> registered;
    /** Texts replaced so far, and their codes. */
    private final Map<String, String> codes = new HashMap<>();

    /** registered: is this the id of an item, block or fluid? */
    Privacy(Predicate<String> registered) {
        this.registered = registered;
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        try {
            mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The code that stands for a text. */
    String code(String text) {
        return codes.computeIfAbsent(text, t -> "~" + HexFormat.of().formatHex(mac.doFinal(t.getBytes(StandardCharsets.UTF_8)), 0, 5));
    }

    /** Players' names: replaced wherever scrub finds them. */
    void names(Collection<String> names) {
        for (String n : names) if (n.length() >= 3) code(n);
    }

    /** A cleaned copy of a saved tag. */
    CompoundTag clean(CompoundTag tag) {
        if (isItem(tag)) return item(tag);
        CompoundTag out = new CompoundTag();
        for (String key : tag.keySet()) {
            Tag t = clean(key, tag.get(key));
            if (t != null) out.put(key, t);
        }
        return out;
    }

    private Tag clean(String key, Tag t) {
        if (t instanceof CompoundTag c) return clean(c);
        if (t instanceof StringTag s) return StringTag.valueOf(text(key, s.value()));
        if (t instanceof ListTag l) {
            ListTag out = new ListTag();
            for (Tag x : l) {
                Tag y = clean(key, x);
                if (y != null) out.add(y);
            }
            return out;
        }
        if (t instanceof NumericTag) return t.copy();
        return PERSON.matcher(key).matches() ? null : t.copy();   // (number arrays)
    }

    private String text(String key, String s) {
        if (s.isEmpty() || KEPT.contains(key) || KEPT_ENDINGS.matcher(key).matches() || s.indexOf(':') > 0 && registered.test(s)) return s;
        return code(s);
    }

    private boolean isItem(CompoundTag t) {
        return t.contains("count") && registered.test(t.getStringOr("id", ""));
    }

    private CompoundTag item(CompoundTag t) {
        CompoundTag out = new CompoundTag();
        out.putString("id", t.getStringOr("id", ""));
        for (String key : t.keySet()) if (t.get(key) instanceof NumericTag n) out.put(key, n.copy());   // (count, a list's slot)
        CompoundTag kept = new CompoundTag(), all = t.getCompoundOrEmpty("components");
        for (String key : all.keySet())
            if (key.startsWith("eln:") || key.equals("minecraft:damage") || key.equals("minecraft:custom_data")) {
                Tag c = clean(key, all.get(key));
                if (c != null) kept.put(key, c);
            }
        if (!kept.isEmpty()) out.put("components", kept);
        return out;
    }

    /** Free text (a log line, a device's readout) without what was replaced elsewhere, addresses and ids. */
    String scrub(String s) {
        s = replaceAll(s, UUID_TEXT);
        s = replaceAll(s, IP);
        s = replaceAll(s, IP6);
        for (String secret : codes.keySet().stream().sorted(Comparator.comparingInt(String::length).reversed()).toList()) {
            if (secret.length() < 3 || !s.contains(secret)) continue;
            s = Pattern.compile("(?<![\\p{L}\\p{N}_])" + Pattern.quote(secret) + "(?![\\p{L}\\p{N}_])").matcher(s)
                .replaceAll(Matcher.quoteReplacement(codes.get(secret)));
        }
        return s;
    }

    private String replaceAll(String s, Pattern p) {
        return p.matcher(s).replaceAll(m -> Matcher.quoteReplacement(code(m.group())));
    }

    /** The same for every text value in a JSON tree; keys stay. */
    JsonElement scrub(JsonElement e) {
        if (e instanceof JsonObject o) {
            JsonObject out = new JsonObject();
            for (var x : o.entrySet()) out.add(x.getKey(), scrub(x.getValue()));
            return out;
        }
        if (e instanceof JsonArray a) {
            JsonArray out = new JsonArray();
            for (JsonElement x : a) out.add(scrub(x));
            return out;
        }
        return e instanceof JsonPrimitive p && p.isString() ? new JsonPrimitive(scrub(p.getAsString())) : e;
    }
}
