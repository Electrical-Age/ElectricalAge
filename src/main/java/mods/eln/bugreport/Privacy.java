package mods.eln.bugreport;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CollectionTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * What keeps players' own text out of a bug report. Saved data: a text goes in only under a key known to hold none of
 * it (KEPT) or if it names something registered; any other, today's or a later device's, is replaced by a code (a
 * channel, a name, the energy meter's password). The same text gets the same code, so a transmitter still matches its
 * receiver. The codes are keyed with a secret that is thrown away with this object, so they can't be guessed back.
 * Items keep what they are and their own mod's data on them (EA's, or a mod's the report is about), not names, book
 * pages or contents. Stasis's F7 report is cleaned with it too.
 */
public final class Privacy {
    /** Keys whose texts EA writes itself: nothing a player can type. */
    private static final Set<String> KEPT = Set.of("tag", "mode", "tier", "burnt", "sp", "species", "kind", "legacyCore", "FluidName");
    private static final Pattern KEPT_ENDINGS = Pattern.compile(".*(trip|lastTrip)");
    /** Number arrays that could hold a player's id. */
    private static final Pattern PERSON = Pattern.compile("(?i).*(owner|uuid|player|placer|who|author|profile|thrower).*");
    private static final Pattern UUID_TEXT = Pattern.compile("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b");
    private static final Pattern IP = Pattern.compile("(?<![\\w.])(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d{1,5})?(?![\\w-]|\\.\\w)");   // (not a version: 26.3.0.119-beta)
    private static final Pattern IP6_SHORT = Pattern.compile("(?i)(?<![\\w:])(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6}::(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?|::[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})(?![\\w:])");
    private static final Pattern IP6 = Pattern.compile("(?i)(?<![\\w:])(?:[0-9a-f]{1,4}:){3,7}(?::?[0-9a-f]{1,4}){1,4}(?![\\w:])");

    /** Three coordinates: 1, 2, 3 or x=1, y=2, z=3 or X : 1 Y : 2 Z : 3 (decimals too). */
    private static final Pattern PLACE;

    static {
        String n = "(-?\\d{1,8})(?:\\.\\d+)?";
        PLACE = Pattern.compile("(?i)(?<![\\w.,-])(?:" + n + ", ?" + n + ", ?" + n + "|x ?[=:] ?" + n + ",? y ?[=:] ?" + n + ",? z ?[=:] ?" + n + ")(?![\\w,]|\\.\\d)");
    }

    /** Saved arrays longer than this (radar pictures, loggers' histories) say nothing about a fault. */
    private static final int MAX_ARRAY = 4096;

    /** Is this block near what the report is about? Free text loses other places (somebody else's machines). */
    public interface Near {
        boolean test(int x, int y, int z);
    }

    private final Near near;
    private final Mac mac;
    private final Predicate<String> registered;
    /** Starts of the item components that are kept ("eln:"), cleaned like other saved data. */
    private final List<String> components;
    /** Texts replaced so far, and their codes. */
    private final Map<String, String> codes = new HashMap<>();
    /** Those to look for inside other text, by their first word, longest first: a report can hold thousands. */
    private final Map<String, List<Text>> inside = new HashMap<>();

    /** A text as a readout shows it (no colour codes), where its first word starts, and its code. */
    private record Text(String shown, int word, String code) {
    }

    /** Those without a word in them ("!!!"). */
    private final List<Text> signs = new ArrayList<>();
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]+");
    private static final Pattern COLOUR = Pattern.compile("\u00a7.");

    /** registered: is this the id of an item, block or fluid? mods: whose data on items is kept, besides EA's. */
    public Privacy(Predicate<String> registered, Near near, String... mods) {
        components = java.util.stream.Stream.concat(java.util.stream.Stream.of("eln"), java.util.Arrays.stream(mods)).map(m -> m + ":").toList();
        this.near = near;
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

    /** Is this the id of an item, block or fluid? */
    public static boolean registered(String id) {
        Identifier i = Identifier.tryParse(id);
        return i != null && (BuiltInRegistries.ITEM.containsKey(i) || BuiltInRegistries.BLOCK.containsKey(i) || BuiltInRegistries.FLUID.containsKey(i));
    }

    /** The code that stands for a text. */
    public String code(String text) {
        String c = codes.get(text);
        if (c != null) return c;
        c = "~" + HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)), 0, 5);
        codes.put(text, c);
        String shown = COLOUR.matcher(text).replaceAll("").strip();
        codes.putIfAbsent(shown, c);
        Matcher w = WORD.matcher(shown);
        if (shown.length() >= 3) {
            List<Text> l = w.find() ? inside.computeIfAbsent(w.group(), x -> new ArrayList<>()) : signs;
            int i = 0;
            while (i < l.size() && l.get(i).shown.length() >= shown.length()) i++;
            l.add(i, new Text(shown, l == signs ? 0 : w.start(), c));
        }
        return c;
    }

    /** The same without looking for the text from now on (an address or id: its pattern finds it everywhere). */
    private String brief(String text) {
        String c = codes.get(text);
        return c != null ? c : "~" + HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)), 0, 5);
    }

    /** Players' names: replaced wherever scrub finds them. */
    public void names(Collection<String> names) {
        for (String n : names) if (n.length() >= 3) code(n);
    }

    /** A cleaned copy of a saved tag. */
    public CompoundTag clean(CompoundTag tag) {
        if (isItem(tag)) return item(tag);
        CompoundTag out = new CompoundTag();
        for (String key : tag.keySet()) {
            if (key.equals("host") && tag.get(key) instanceof CompoundTag state && registered.test(state.getStringOr("id", ""))) {
                CompoundTag kept = new CompoundTag();   // (a block state: its properties are the game's own words)
                kept.putString("id", state.getStringOr("id", ""));
                kept.put("properties", state.getCompoundOrEmpty("properties").copy());
                out.put(key, kept);
                continue;
            }
            if (key.startsWith("rxCoord")) continue;   // (an antenna's other end)
            if (tag.contains("targetKind") && key.matches("target[XYZ]")) continue;   // (a teleporter's other end)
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
        if (PERSON.matcher(key).matches() && (t instanceof LongTag || !(t instanceof NumericTag))) return null;
        if (t instanceof IntArrayTag a && isUuid(a.getAsIntArray())) return null;
        return t instanceof CollectionTag c && c.size() > MAX_ARRAY ? null : t.copy();
    }

    /** Four numbers with a random UUID's version and variant bits. */
    private static boolean isUuid(int[] a) {
        return a.length == 4 && (a[1] >>> 12 & 15) == 4 && a[2] >>> 30 == 2;
    }

    private String text(String key, String s) {
        if (key.equals("expression")) return s.replaceAll("#[^\\n]*", "#");   // (a program, without its comments)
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
            if (components.stream().anyMatch(key::startsWith) || key.equals("minecraft:damage") || key.equals("minecraft:custom_data")) {
                Tag c = clean(key, all.get(key));
                if (c instanceof CompoundTag data) data.remove("place");   // (a robot pendant's last sight of its robot)
                if (c != null) kept.put(key, c);
            } else if (key.equals("minecraft:custom_name")) nameTexts(all.get(key));
        if (!kept.isEmpty()) out.put("components", kept);
        return out;
    }

    /** An item's given name isn't in the report, and readouts lose it too. */
    private void nameTexts(Tag t) {
        if (t instanceof StringTag s) names(List.of(s.value()));
        else if (t instanceof CompoundTag c) nameTexts(c.get("text"));
    }

    /** Free text (a log line, a device's readout) without what was replaced elsewhere, addresses, ids and far places. */
    public String scrub(String s) {
        s = COLOUR.matcher(s).replaceAll("");
        String whole = whole(s);
        if (whole != null) return whole;
        int label = s.indexOf(": ");   // (a readout: "Channel: ab", "Channel 1: ab = ON")
        if (label > 0) {
            int end = s.indexOf(" = ", label);
            if (end < 0) end = s.length();
            whole = whole(s.substring(label + 2, end));
            if (whole != null) s = s.substring(0, label + 2) + whole + s.substring(end);
        }
        s = replaceAll(s, UUID_TEXT);
        s = replaceAll(s, IP);
        s = replaceAll(s, IP6);
        s = replaceAll(s, IP6_SHORT);
        s = PLACE.matcher(s).replaceAll(m -> {
            int g = m.group(1) != null ? 1 : 4;
            return near.test(Integer.parseInt(m.group(g)), Integer.parseInt(m.group(g + 1)), Integer.parseInt(m.group(g + 2)))
                ? Matcher.quoteReplacement(m.group()) : "(elsewhere)";
        });
        return withoutTexts(s);
    }

    /** Only the texts replaced so far and ids, for text that has lost its addresses already: versions (26.3.0.119) stay. */
    public String known(String s) {
        s = COLOUR.matcher(s).replaceAll("");
        String whole = whole(s);
        return whole != null ? whole : withoutTexts(replaceAll(s, UUID_TEXT));
    }

    /** The code for a text that is private as it stands, however short; else null. */
    private String whole(String s) {
        return codes.get(s.strip());
    }

    /** Replace the private texts in s, where they stand as words of their own. */
    private String withoutTexts(String s) {
        StringBuilder out = null;
        int done = 0;
        Matcher w = WORD.matcher(s);
        while (w.find()) {
            if (w.start() < done) continue;
            for (Text t : inside.getOrDefault(w.group(), List.of())) {
                int from = w.start() - t.word, to = from + t.shown.length();
                if (from < done || !s.startsWith(t.shown, from) || to < s.length() && wordy(s.charAt(to)) && wordy(s.charAt(to - 1))) continue;
                if (out == null) out = new StringBuilder();
                out.append(s, done, from).append(t.code);
                done = to;
                break;
            }
        }
        s = out == null ? s : out.append(s, done, s.length()).toString();
        for (Text t : signs) s = s.replace(t.shown, t.code);
        return s;
    }

    private static boolean wordy(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private String replaceAll(String s, Pattern p) {
        return p.matcher(s).replaceAll(m -> Matcher.quoteReplacement(brief(m.group())));
    }

    /** The same for every text value in a JSON tree; keys stay. */
    public JsonElement scrub(JsonElement e) {
        return each(e, this::scrub);
    }

    /** A JSON tree with f done to every text value; keys stay. */
    public static JsonElement each(JsonElement e, UnaryOperator<String> f) {
        if (e instanceof JsonObject o) {
            JsonObject out = new JsonObject();
            for (var x : o.entrySet()) out.add(x.getKey(), each(x.getValue(), f));
            return out;
        }
        if (e instanceof JsonArray a) {
            JsonArray out = new JsonArray();
            for (JsonElement x : a) out.add(each(x, f));
            return out;
        }
        return e instanceof JsonPrimitive p && p.isString() ? new JsonPrimitive(f.apply(p.getAsString())) : e;
    }
}
