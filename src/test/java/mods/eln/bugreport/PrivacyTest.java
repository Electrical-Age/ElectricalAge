package mods.eln.bugreport;

import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PrivacyTest {
    static final Set<String> IDS = Set.of("minecraft:written_book", "eln:wrench", "minecraft:water");

    static Privacy privacy() {
        return new Privacy(IDS::contains, (x, y, z) -> Math.abs(x) < 100 && Math.abs(z) < 100);
    }

    @Test
    void anUnknownTextBecomesACodeAndTheSameTextTheSameCode() {
        CompoundTag t = new CompoundTag(), sub = new CompoundTag();
        t.putString("password", "hunter2");
        t.putString("brandNewKey", "hunter2");
        sub.putString("channel", "my base");
        t.put("n", sub);
        ListTag l = new ListTag();
        l.add(StringTag.valueOf("a friend"));
        t.put("list", l);
        CompoundTag c = privacy().clean(t);
        assertFalse(c.toString().contains("hunter2") || c.toString().contains("my base") || c.toString().contains("a friend"), c.toString());
        assertEquals(c.getStringOr("password", ""), c.getStringOr("brandNewKey", ""));
        assertNotEquals(privacy().code("hunter2"), privacy().code("hunter2"), "each report has its own codes");
        assertEquals("hunter2", t.getStringOr("password", ""), "the device's own data stays");
    }

    @Test
    void whatEaWritesAndRegisteredIdsStay() {
        CompoundTag t = new CompoundTag();
        t.putString("expression", "if(A, B, 0) # for Bob\nC");
        t.putString("aunitName", "Bob");
        t.putString("lastTrip", "overheated");
        t.putString("fluid", "minecraft:water");
        t.putString("note", "some:thing");
        t.putInt("n", 4);
        CompoundTag state = new CompoundTag(), props = new CompoundTag();   // (as NbtUtils.writeBlockState has it)
        props.putString("type", "top");
        state.putString("id", "minecraft:water");
        state.put("properties", props);
        t.put("host", state);
        CompoundTag c = privacy().clean(t);
        assertTrue(c.getStringOr("aunitName", "").startsWith("~"), "a logger's unit is typed");
        assertEquals("if(A, B, 0) #\nC", c.getStringOr("expression", ""));
        assertEquals("overheated", c.getStringOr("lastTrip", ""));
        assertEquals("minecraft:water", c.getStringOr("fluid", ""));
        assertTrue(c.getStringOr("note", "").startsWith("~"));
        assertEquals(4, c.getIntOr("n", 0));
        assertEquals(state, c.getCompoundOrEmpty("host"));
    }

    @Test
    void playerIdsAndATeleportersOtherEndGo() {
        CompoundTag t = new CompoundTag();
        t.putIntArray("owner", new int[]{1, 2, 3, 4});
        var id = java.util.UUID.randomUUID();
        t.putIntArray("x", new int[]{(int) (id.getMostSignificantBits() >> 32), (int) id.getMostSignificantBits(),
            (int) (id.getLeastSignificantBits() >> 32), (int) id.getLeastSignificantBits()});
        t.putLong("ownerMost", 5);
        t.putIntArray("pts", new int[]{0, 8, 8, 16});
        t.putByte("targetKind", (byte) 1);
        t.putInt("targetX", 5000);
        t.putByteArray("picture", new byte[10_000]);
        assertEquals(Set.of("pts", "targetKind"), Set.copyOf(privacy().clean(t).keySet()));
    }

    @Test
    void anItemKeepsWhatItIsNotWhatIsWrittenOnIt() {
        Privacy p = privacy();
        CompoundTag item = new CompoundTag(), comps = new CompoundTag();
        item.putString("id", "minecraft:written_book");
        item.putInt("count", 1);
        comps.putString("minecraft:custom_name", "Dear diary");
        comps.putString("minecraft:written_book_content", "secret");
        comps.putInt("minecraft:damage", 7);
        item.put("components", comps);
        CompoundTag c = p.clean(item);
        assertEquals("minecraft:written_book", c.getStringOr("id", ""));
        assertEquals(Set.of("minecraft:damage"), Set.copyOf(c.getCompoundOrEmpty("components").keySet()));
        assertFalse(p.scrub("holds Dear diary").contains("diary"));
    }

    @Test
    void anotherModsDataOnItsItemsStaysIfTheReportIsAboutIt() {
        CompoundTag item = new CompoundTag(), comps = new CompoundTag(), suit = new CompoundTag();
        item.putString("id", "eln:wrench");
        item.putInt("count", 1);
        suit.putInt("charge", 5);
        suit.putString("label", "for Bob");
        comps.put("stasisdelvers:suit", suit);
        item.put("components", comps);
        assertTrue(privacy().clean(item).getCompoundOrEmpty("components").isEmpty());
        CompoundTag kept = new Privacy(IDS::contains, (x, y, z) -> true, "stasisdelvers").clean(item).getCompoundOrEmpty("components").getCompoundOrEmpty("stasisdelvers:suit");
        assertEquals(5, kept.getIntOr("charge", 0));
        assertTrue(kept.getStringOr("label", "").startsWith("~"));
    }

    @Test
    void knownTextsAndIdsGoButVersionsStay() {
        Privacy p = privacy();
        p.names(List.of("Steve_1"));
        String s = p.known("\u00a7eSteve_1 (123e4567-e89b-42d3-a456-426614174000) has 26.3.0.119");
        assertTrue(!s.contains("Steve_1") && !s.contains("123e4567") && s.endsWith("has 26.3.0.119"), s);
    }

    @Test
    void freeTextLosesNamesAddressesIdsAndFarPlaces() {
        Privacy p = privacy();
        p.names(List.of("Steve_1"));
        p.code("ab");
        String s = p.scrub("Steve_1 from 10.0.0.7:4242 (2001:db8:0:0:0:0:0:1, 123e4567-e89b-42d3-a456-426614174000) broke Tank 5, 64, -7 and Tank 5000, 64, 9");
        assertFalse(s.contains("Steve_1") || s.contains("10.0.0.7") || s.contains("2001:") || s.contains("123e4567") || s.contains("5000"), s);
        assertTrue(s.contains("Tank 5, 64, -7 and Tank (elsewhere)"), s);
        assertEquals("at (elsewhere) D : 0", p.scrub("at X : 900 Y : 64 Z : 3 D : 0"));
        for (String keep : List.of("2026-12-29 12:34:56", "absorber", "Version 26.3.0.119-beta", "12.5 V, 3 A", "java.util.List.of(List.java:123)"))
            assertEquals(keep, p.scrub(keep));
        JsonObject o = new JsonObject();
        o.addProperty("Channel", "ab");
        o.addProperty("n", 4);
        assertEquals("Channel: " + p.code("ab"), p.scrub("Channel: \u00a7aab"));   // (whose code may end in "ab")
        p.code("my base");
        p.code("my base two");
        p.code("#1 fan!");
        assertEquals("Channel: " + p.code("my base") + " (3 bar)", p.scrub("Channel: \u00a7amy base (3 bar)"));
        assertEquals("x " + p.code("my base two") + ", " + p.code("#1 fan!") + ", database, my bases", p.scrub("x my base two, #1 fan!, database, my bases"));
        p.code("\u00a7cRed one");
        p.code("!!!");
        assertEquals("Channel 1: " + p.code("ab") + " = ON", p.scrub("Channel 1: ab = ON"));
        assertFalse(p.scrub("Holds: \u00a7cRed one, !!!").matches(".*(Red|!!!).*"));
        assertFalse(p.scrub("from 2001:db8::1 and ::1").contains("::1"));
        assertFalse(p.scrub(o).toString().contains("\"ab\""), "a short text on its own goes too");
        assertTrue(p.scrub(o).toString().contains("\"n\":4"));
    }

    @Test
    void thousandsOfTextsAreNoTrouble() {
        Privacy p = privacy();
        for (int i = 0; i < 20_000; i++) p.code("lamp " + i);
        assertTimeout(java.time.Duration.ofSeconds(5), () -> {
            for (int i = 0; i < 2_000; i++) assertFalse(p.scrub("State: on lamp " + i + " and more").contains("lamp"));
        });
    }
}
