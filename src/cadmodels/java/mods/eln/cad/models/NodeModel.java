package mods.eln.cad.models;

import org.erisia.cad.Mesh;
import org.erisia.cad.Model;
import org.erisia.cad.Solid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An EA node model (Obj3D, drawn by a Render class): its parts (in order; the first is usually "main"), the
 * materials' palette entries ("paint" is the device's paint), the rotation origins (NAME.txt), extra lines for NAME.txt,
 * and the hitbox (NAME.hitbox, px, front XN). Written by {@link Catalog} to assets/eln/model/NAME/.
 */
public final class NodeModel {
    public final String name;
    public final Map<String, Model> parts = new LinkedHashMap<>();
    public final Map<String, double[]> origins = new LinkedHashMap<>();
    public final List<String> txt = new ArrayList<>();
    public final List<double[]> hitbox = new ArrayList<>();
    /** Material -> palette entry, where not the same name ("paint" -> the device's paint). */
    public final Map<String, String> palette = new LinkedHashMap<>();
    public boolean writeHitbox;
    /** Parts that turn full circles, and about which axis (0 x, 1 y, 2 z) through their origin: the checker sweeps them
     *  (org.erisia.cad.Motion.sweep) against main. */
    public final Map<String, Integer> spins = new LinkedHashMap<>();
    /** Parts its render draws blended (a furnace's glass at 0.3 alpha): written whole, nothing culled in them (Cull). */
    public final java.util.Set<String> seeThrough = new java.util.HashSet<>();

    /** Parts left out of its selection outline (NAME.outline): those drawn only in some states (its descriptor's
     *  sometimesDrawn) and those its descriptor doesn't hold (a valve drawn through a getter, a belt link built above the
     *  block and moved by the render), so the outline is from the parts the game's
     *  hitbox is (TransparentNodeDescriptor.hitboxModelParts). */
    public final java.util.Set<String> outlineWithout = new java.util.LinkedHashSet<>();

    public NodeModel(String name, String paint) {
        this.name = name;
        palette.put("paint", paint);
    }

    /** A part with these meshes. */
    public Model part(String part, List<? extends Solid> meshes) {
        Model m = parts.computeIfAbsent(part, k -> new Model());
        m.addAll(meshes);
        return m;
    }

    public NodeModel origin(String part, double x, double y, double z) {
        origins.put(part, new double[]{x, y, z});
        return this;
    }

    /** The part turns full circles about axis ('x', 'y' or 'z') through its origin (for the checker's sweep). */
    public NodeModel spin(String part, char axis) {
        spins.put(part, axis - 'x');
        return this;
    }

    /** These parts are drawn see-through (blended), so the writer culls none of their faces. */
    public NodeModel seeThrough(String... names) {
        seeThrough.addAll(java.util.List.of(names));
        return this;
    }

    /** Leave these parts out of its selection outline (see outlineWithout). */
    public NodeModel outlineWithout(String... names) {
        outlineWithout.addAll(java.util.List.of(names));
        return this;
    }

    public NodeModel hitbox(double... box) {
        writeHitbox = true;
        for (int i = 0; i < box.length; i += 6) hitbox.add(java.util.Arrays.copyOfRange(box, i, i + 6));
        return this;
    }

    /** All meshes of a part as a list (for mcmodel-style building). */
    public static List<Mesh> list(Mesh... ms) {
        return new ArrayList<>(List.of(ms));
    }
}
