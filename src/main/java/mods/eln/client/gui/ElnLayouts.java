package mods.eln.client.gui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mods.eln.Eln;
import mods.eln.gui.MenuSpec;
import mods.eln.gui.SlotSpec;
import mods.eln.gui.layout.Layout;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Screen layouts (P4b): descriptor class -> assets/eln/gui/&lt;name&gt;.json, laid out with the client font. Read
 * fresh from the resource manager each time a screen opens, so a resource pack (or a reload) changes them live.
 */
public final class ElnLayouts {
    private ElnLayouts() {
    }

    static final Map<Class<?>, java.util.function.Function<Object, String>> NAMES = new HashMap<>();

    public static void register(Class<?> descriptor, String name) {
        NAMES.put(descriptor, d -> name);
    }

    /** A layout chosen by the descriptor (variants: a voltage probe has no sensor-type buttons). */
    public static void register(Class<?> descriptor, java.util.function.Function<Object, String> name) {
        NAMES.put(descriptor, name);
    }

    static String name(Object descriptor) {
        if (descriptor == null) return null;
        for (Class<?> c = descriptor.getClass(); c != null; c = c.getSuperclass()) {
            var n = NAMES.get(c);
            if (n != null) return n.apply(descriptor);
        }
        return null;
    }

    static JsonObject json(String name) {
        var rm = Minecraft.getInstance().getResourceManager();
        var res = rm.getResource(Identifier.fromNamespaceAndPath(Eln.MODID, "gui/" + name + ".json"));
        if (res.isEmpty()) return null;
        try (Reader r = res.get().openAsReader()) {
            return JsonParser.parseReader(r).getAsJsonObject();
        } catch (Exception e) {
            Eln.LOG.error("EA screen layout {} unreadable", name, e);
            return null;
        }
    }

    static final Layout.Measure FONT = s -> Minecraft.getInstance().font.width(s);

    /** The laid-out screen of a device, or null (no layout: the screen places itself). */
    public static Layout.Result layout(Object descriptor) {
        String n = name(descriptor);
        return n == null ? null : named(n);
    }

    /** The laid-out assets/eln/gui/&lt;name&gt;.json, or null: there is none. */
    static Layout.Result named(String name) {
        JsonObject o = json(name);
        if (o == null) return null;
        Layout.Result r = Layout.layout(o, FONT);
        if (!r.problems().isEmpty()) Eln.LOG.warn("EA screen layout {}: {}", name, r.problems());
        return r;
    }

    /** Slot and inventory positions and the panel size from the layout (the client menu's spec). */
    public static MenuSpec apply(MenuSpec spec, Object descriptor) {
        Layout.Result r = layout(descriptor);
        if (r == null) return spec;
        List<SlotSpec> slots = new ArrayList<>();
        for (SlotSpec s : spec.slots()) slots.add(place(r, String.valueOf(s.index()), s));
        List<SlotSpec> wear = new ArrayList<>();
        for (SlotSpec s : spec.wear()) wear.add(place(r, "wear" + s.index(), s));
        Layout.Rect inv = r.get("inventory", "");
        return new MenuSpec(slots, spec.playerInventory(), spec.refreshRateDivider(),
            inv != null ? inv.x() + 1 : spec.inventoryX(), inv != null ? inv.y() + 1 : spec.inventoryY(), r.width(), r.height(), wear, spec.armor());
    }

    /** The slot at the layout's slot of that id, or as it was if the layout has none. */
    static SlotSpec place(Layout.Result r, String id, SlotSpec s) {
        Layout.Rect rect = r.get("slot", id);
        if (rect == null) return s;
        int inset = rect.w() > 18 ? 5 : 1;
        return new SlotSpec(s.kind(), s.index(), rect.x() + inset, rect.y() + inset, s.limit(), s.filter(),
            rect.w() > 18 ? SlotSpec.BIG : s.skin(), s.comment());
    }
}
