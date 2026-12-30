package mods.eln.misc;

import mods.eln.gl.GL11;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.util.*;

/**
 * OBJ model: parsing, parts, bounding boxes and the .txt properties are common (the server uses the geometry, e.g.
 * Utils.getSixNodePinDistance in descriptor constructors). Only the GL drawing (display lists, texture binds) is
 * client-only (@SideOnly), and display lists are built lazily at first draw.
 */
public class Obj3D {
    private Timer updateTimer = null;
    private boolean locked = false;

    List<Vertex> vertex = new ArrayList<Vertex>();
    List<Uv> uv = new ArrayList<Uv>();

    // Model obj properties read from the txt file
    Map<String, String> nameToStringHash = new Hashtable<String, String>();

    public float xDim, yDim, zDim;
    public float xMin = 0, yMin = 0, zMin = 0;
    public float xMax = 0, yMax = 0, zMax = 0;
    public float dimMax, dimMaxInv;

    private String dirPath;
    /** Bind a texture from this model's folder (screens, reflections). */
    public void bindTexture(String texFilename) {
        mods.eln.gl.GL11.bindTexture(Identifier.fromNamespaceAndPath("eln", ("model/" + dirPath + "/" + texFilename).toLowerCase(java.util.Locale.ROOT)));
    }
    public static class FaceGroup {
        String mtlName = null;
        public Identifier textureResource;
        List<Face> face = new ArrayList<Face>();
        boolean listReady = false;
        int glList;

        public void bindTexture() {
            UtilsClient.bindTexture(textureResource);
        }

        public BoundingBox boundingBox() {
            float xMin = 0, xMax = 0, yMin = 0, yMax = 0, zMin = 0, zMax = 0;
            for (Face f : face) {
                for (Vertex v : f.vertex) {
                    xMin = xMax = v.x;
                    yMin = yMax = v.y;
                    zMin = zMax = v.z;
                    break;
                }
            }
            for (Face f : face) {
                for (Vertex v : f.vertex) {
                    xMin = Math.min(xMin, v.x);
                    xMax = Math.max(xMax, v.x);
                    yMin = Math.min(yMin, v.y);
                    yMax = Math.max(yMax, v.y);
                    zMin = Math.min(zMin, v.z);
                    zMax = Math.max(zMax, v.z);
                }
            }
            return new BoundingBox(xMin, xMax, yMin, yMax, zMin, zMax);
        }

        public void draw() {
            if (textureResource != null) {
                bindTexture();
                drawNoBind();
            } else {
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                drawNoBind();
                GL11.glEnable(GL11.GL_TEXTURE_2D);
            }
        }

        private void drawVertex() {
            drawVertex(0, 0);
        }

        /**
         * Everything as quads. The renderer draws only those (a triangle is one with its last corner twice), and models are
         * written as triangles, so the two halves of a flat four-cornered face are joined again: half the vertices, the
         * same picture (a quad is drawn as those same two triangles).
         */
        private void drawVertex(float offsetX, float offsetY) {
            if (face.isEmpty()) return;
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < face.size(); i++) {
                Face f = face.get(i), g = i + 1 < face.size() && f.halfOf(face.get(i + 1)) ? face.get(++i) : f;
                GL11.glNormal3f(f.normal.x, f.normal.y, f.normal.z);
                for (int idx = 0; idx < 4; idx++) {
                    Face at = idx < 3 ? f : g;
                    int k = Math.min(idx, 2);
                    if (at.uv[k] != null) GL11.glTexCoord2f(at.uv[k].u + offsetX, at.uv[k].v + offsetY);
                    GL11.glVertex3f(at.vertex[k].x, at.vertex[k].y, at.vertex[k].z);
                }
            }
            GL11.glEnd();
        }

        /** How many quads drawing it takes. */
        int quads() {
            int n = 0;
            for (int i = 0; i < face.size(); i++, n++) if (i + 1 < face.size() && face.get(i).halfOf(face.get(i + 1))) i++;
            return n;
        }

        public void drawNoBind() {
            GL11.glCallList(list());
        }

        /** Its display list, compiled on first use. */
        int list() {
            if (!listReady) {
                listReady = true;
                glList = GL11.glGenLists(1);

                GL11.glNewList(glList, GL11.GL_COMPILE);
                drawVertex();
                GL11.glEndList();
            }
            return glList;
        }
    }

    public class Obj3DPart {
        // TODO(Baughn): Profile, see if it makes sense to use vertex arrays.

        List<Vertex> vertex;
        List<Uv> uv;

        List<FaceGroup> faceGroup = new ArrayList<FaceGroup>();

        Map<String, Float> nameToFloatHash = new Hashtable<String, Float>();

        public float xMin = 0, yMin = 0, zMin = 0;
        public float xMax = 0, yMax = 0, zMax = 0;
        private BoundingBox boundingBox = null;

        float ox, oy, oz;
        float ox2, oy2, oz2;

        public Obj3DPart(List<Vertex> vertex, List<Uv> uv) {
            this.vertex = vertex;
            this.uv = uv;
        }

        void clear() {
            faceGroup.clear();
            boundingBox = null;
            xMin = 0;
            yMin = 0;
            zMin = 0;
            xMax = 0;
            yMax = 0;
            zMax = 0;
        }

        void addVertex(Vertex v) {
            vertex.add(v);
            xMin = Math.min(xMin, v.x);
            yMin = Math.min(yMin, v.y);
            zMin = Math.min(zMin, v.z);
            xMax = Math.max(xMax, v.x);
            yMax = Math.max(yMax, v.y);
            zMax = Math.max(zMax, v.z);
            boundingBox = null;
        }

        public float getFloat(String name) {
            return nameToFloatHash.getOrDefault(name, 0f);
        }

        /**
         * The part's origin (its .txt originX, originY, originZ; block units, the model's frame); getFloat("originY")
         * gives the same.
         */
        public float[] origin() {
            return new float[]{ox, oy, oz};
        }

        public void draw(float angle, float x, float y, float z) {
            if (locked) return;

            GL11.glPushMatrix();

            GL11.glTranslatef(ox, oy, oz);
            GL11.glRotatef(angle, x, y, z);
            GL11.glTranslatef(-ox, -oy, -oz);
            draw();

            GL11.glPopMatrix();
        }

        public void draw(float angle, float x, float y, float z, float texOffsetX, float texOffsetY) {
            if (locked) return;

            GL11.glPushMatrix();

            GL11.glTranslatef(ox, oy, oz);
            GL11.glRotatef(angle, x, y, z);
            GL11.glTranslatef(-ox, -oy, -oz);
            draw(texOffsetX, texOffsetY);

            GL11.glPopMatrix();
        }

        public void draw(float angle, float x, float y, float z, float angle2, float x2, float y2, float z2) {
            if (locked) return;

            GL11.glPushMatrix();

            GL11.glTranslatef(ox, oy, oz);
            GL11.glRotatef(angle, x, y, z);
            GL11.glTranslatef(ox2, oy2, oz2);
            GL11.glRotatef(angle2, x2, y2, z2);
            GL11.glTranslatef(-ox2, -oy2, -oz2);
            GL11.glTranslatef(-ox, -oy, -oz);
            draw();

            GL11.glPopMatrix();
        }

        public void drawNoBind(float angle, float x, float y, float z) {
            if (locked) return;

            GL11.glPushMatrix();

            GL11.glTranslatef(ox, oy, oz);
            GL11.glRotatef(angle, x, y, z);
            GL11.glTranslatef(-ox, -oy, -oz);
            drawNoBind();

            GL11.glPopMatrix();
        }

        public void drawNoBind() {
            if (locked) return;

            for (FaceGroup fg : faceGroup) {
                fg.drawNoBind();
            }
        }

        /** How many quads drawing it takes (what it costs a frame where it isn't baked). */
        public int quads() {
            int n = 0;
            for (FaceGroup fg : faceGroup) n += fg.quads();
            return n;
        }

        /** The model it belongs to, and its name there. */
        public Obj3D model() {
            return Obj3D.this;
        }

        public String name() {
            return Obj3D.this.nameOf(this);
        }

        /** Its triangles with texture coordinates (x, y, z, u, v for each of the three corners, 15 floats) added to out:
         *  a mesh to tear open (gl/Tear: a burst vessel's wreck). */
        public void trianglesUv(List<float[]> out) {
            for (FaceGroup fg : faceGroup)
                for (Face f : fg.face) {
                    Vertex[] v = f.vertex;
                    Uv[] t = f.uv;
                    for (int i = 1; i + 1 < v.length; i++) {
                        float[] tri = new float[15];
                        int[] k = {0, i, i + 1};
                        for (int c = 0; c < 3; c++) {
                            tri[c * 5] = v[k[c]].x;
                            tri[c * 5 + 1] = v[k[c]].y;
                            tri[c * 5 + 2] = v[k[c]].z;
                            tri[c * 5 + 3] = t[k[c]] == null ? 0 : t[k[c]].u;
                            tri[c * 5 + 4] = t[k[c]] == null ? 0 : t[k[c]].v;
                        }
                        out.add(tri);
                    }
                }
        }

        /** The display lists that draw it (one per face group), compiled now if they weren't (gl/Tear finds them by id). */
        public int[] listIds() {
            int[] out = new int[faceGroup.size()];
            for (int i = 0; i < out.length; i++) out[i] = faceGroup.get(i).list();
            return out;
        }

        /** Its triangles (9 coordinates each, model units) added to out: geometry for hitboxes (ModelShape). */
        public void triangles(List<double[]> out) {
            for (FaceGroup fg : faceGroup)
                for (Face f : fg.face) {
                    Vertex[] v = f.vertex;
                    for (int i = 1; i + 1 < v.length; i++)
                        out.add(new double[]{v[0].x, v[0].y, v[0].z, v[i].x, v[i].y, v[i].z, v[i + 1].x, v[i + 1].y, v[i + 1].z});
                }
        }

        public void draw() {
            if (locked) return;

            //	Minecraft.getMinecraft().profiler.startSection("OBJ");
            for (FaceGroup fg : faceGroup) {
                fg.draw();
            }
            //	Minecraft.getMinecraft().profiler.endSection();
        }

        public void draw(float texOffsetX, float texOffsetY) {
            if (locked) return;

            //	Minecraft.getMinecraft().profiler.startSection("OBJ");
            for (FaceGroup fg : faceGroup) {
                fg.drawVertex(texOffsetX, texOffsetY);
            }
            //	Minecraft.getMinecraft().profiler.endSection();
        }

        // Returns the bounding box of the vertices we'd draw.
        public BoundingBox boundingBox() {
            if (boundingBox == null) {
                BoundingBox box = BoundingBox.mergeIdentity();
                for (FaceGroup fg : faceGroup) {
                    box = box.merge(fg.boundingBox());
                }
                boundingBox = box;
            }
            return boundingBox;
        }
    }

    Hashtable<String, Obj3DPart> nameToPartHash = new Hashtable<String, Obj3DPart>();

    public class Vertex {
        Vertex(float x, float y, float z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Vertex(String[] value) {
            x = Float.parseFloat(value[0]);
            y = Float.parseFloat(value[1]);
            z = Float.parseFloat(value[2]);
        }

        public float x, y, z;
    }

    class Uv {
        Uv(float u, float v) {
            this.u = u;
            this.v = v;
        }

        Uv(String[] value) {
            u = Float.parseFloat(value[0]);
            v = Float.parseFloat(value[1]);
        }

        public float u, v;
    }

    class Normal {
        Normal(float x, float y, float z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Normal(String[] value) {
            x = Float.parseFloat(value[0]);
            y = Float.parseFloat(value[1]);
            z = Float.parseFloat(value[2]);
        }

        Normal(Vertex o, Vertex a, Vertex b) {
            float a_x = a.x - o.x;
            float a_y = a.y - o.y;
            float a_z = a.z - o.z;

            float b_x = b.x - o.x;
            float b_y = b.y - o.y;
            float b_z = b.z - o.z;

            x = a_y * b_z - a_z * b_y;
            y = a_z * b_x - a_x * b_z;
            z = a_x * b_y - a_y * b_x;

            float norme = (float) Math.sqrt(x * x + y * y + z * z);

            x /= norme;
            y /= norme;
            z /= norme;
        }

        public float x, y, z;
    }

    class Face {
        Face(Vertex[] vertex, Uv[] uv, Normal normal) {
            this.vertex = vertex;
            this.uv = uv;
            this.normal = normal;
            vertexNbr = vertex.length;
        }

        public Vertex[] vertex;
        public Uv[] uv;
        Normal normal;
        public int vertexNbr;

        /** Is g the other half of a flat quad with this one first: fanned from the same corner, on from this one's last? */
        boolean halfOf(Face g) {
            return vertex[0] == g.vertex[0] && vertex[2] == g.vertex[1] && uv[0] == g.uv[0] && uv[2] == g.uv[1]
                && normal.x * g.normal.x + normal.y * g.normal.y + normal.z * g.normal.z > 1 - 1e-6f;
        }
    }

    public Identifier getModelResourceLocation(String name) {
        if (name == null) return null; // 1.12 built "model/<dir>/null" for a missing key; nothing to load either way
        // 26.x: resource paths must be lower case (the asset files are), and some MTL files name textures by an
        // absolute Windows path of the original author's machine: keep the file name only (1.12 was lenient)
        String file = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        Identifier id = Identifier.tryBuild("eln", ("model/" + dirPath + "/" + file).toLowerCase(java.util.Locale.ROOT));
        if (id == null) mods.eln.Eln.LOG.warn("Electrical Age: bad texture name '{}' in model {}", name, dirPath);
        return id;
    }

    /**
     * Load a resource (obj, mtl, txt file) for a model.
     *
     * @param filePath the path from the "assets/eln" folder
     * @return the  {@code BufferedReader} or null if the resource does not exist
     */
    @Nullable
    private BufferedReader getResourceAsStream(String filePath, boolean trySource) {
        BufferedReader reader = null;
        // 1.12 port: asset files are lower case (Identifier lower-cases paths); .obj/.mtl references keep their case
        filePath = filePath.toLowerCase(java.util.Locale.ROOT);
        if (trySource) {
            final String path = "../src/main/resources/assets/eln/" + filePath;
            try {
                return new BufferedReader(new FileReader(path));
            } catch (FileNotFoundException e) {
                System.out.println(e);
            }
        }

        final String path = "assets/eln/" + filePath;
        try {
            InputStream in = getClass().getClassLoader().getResourceAsStream(path);
            reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        } catch (Exception e) {
            // txt files are optional.
            if (!filePath.endsWith(".txt")) {
                System.out.println(e);
            }
        }

        return reader;
    }

    public boolean loadFile(final String filePath) {
        return loadFile(filePath, false);
    }

    /** The OBJ it was loaded from (under assets/eln/), for files beside it (a model's .hitbox). */
    public String filePath;

    public boolean loadFile(final String filePath, boolean reload) {
        this.filePath = filePath;
        Obj3DPart part = null;
        FaceGroup fg = null;

        if (reload) {
            locked = true;
            vertex.clear();
            uv.clear();
            xMax = 0;
            yMin = 0;
            zMin = 0;
            xMax = 0;
            yMax = 0;
            zMax = 0;
        }

        dirPath = filePath.substring(0, filePath.lastIndexOf('/'));
        String mtlName = null;

        try {
            {
                BufferedReader bufferedReader = getResourceAsStream("model/" + filePath, reload);
                if (bufferedReader == null) {
                    Utils.println(String.format(" - failed to load obj '%s'", filePath));
                    return false;
                }

                String line;
                while ((line = bufferedReader.readLine()) != null) {
                    String[] words = line.split(" ");
                    if (words[0].equals("o")) {
                        if (reload) {
                            part = nameToPartHash.get(words[1]);
                            if (part != null) {
                                part.clear();
                            } else {
                                part = new Obj3DPart(vertex, uv);
                                nameToPartHash.put(words[1], part);
                            }
                        } else {
                            part = new Obj3DPart(vertex, uv);
                            nameToPartHash.put(words[1], part);
                        }

                    } else if (words[0].equals("v")) {
                        Vertex v = new Vertex(Float.parseFloat(words[1]), Float.parseFloat(words[2]), Float.parseFloat(words[3]));
                        part.addVertex(v);
                        xMin = Math.min(xMin, v.x);
                        yMin = Math.min(yMin, v.y);
                        zMin = Math.min(zMin, v.z);
                        xMax = Math.max(xMax, v.x);
                        yMax = Math.max(yMax, v.y);
                        zMax = Math.max(zMax, v.z);
                    } else if (words[0].equals("vt")) {
                        part.uv.add(new Uv(Float.parseFloat(words[1]),
                            1 - Float.parseFloat(words[2])));
                    } else if (words[0].equals("f")) {
                        int vertexNbr = words.length - 1;
                        if (vertexNbr == 3) {
                            Vertex[] verticeId = new Vertex[vertexNbr];
                            Uv[] uvId = new Uv[vertexNbr];
                            for (int idx = 0; idx < vertexNbr; idx++) {
                                String[] id = words[idx + 1].split("/");

                                verticeId[idx] = part.vertex.get(Integer.parseInt(id[0]) - 1);
                                if (id.length > 1 && !id[1].equals("")) {
                                    uvId[idx] = part.uv.get(Integer.parseInt(id[1]) - 1);
                                } else {
                                    uvId[idx] = null;
                                }
                            }
                            fg.face.add(new Face(verticeId, uvId, new Normal(verticeId[0], verticeId[1], verticeId[2])));
                        } else {
                            Utils.println("obj assert vertexNbr != 3");
                        }
                    } else if (words[0].equals("mtllib")) {
                        mtlName = words[1];
                    } else if (words[0].equals("usemtl")) {
                        fg = new FaceGroup();
                        fg.mtlName = words[1];
                        part.faceGroup.add(fg);
                    }
                }
            }

            {
                BufferedReader bufferedReader = getResourceAsStream("model/" + dirPath + "/" + mtlName, reload);
                if (bufferedReader == null) {
                    Utils.println(String.format(" - failed to load mtl '%s'", mtlName));
                    return false;
                }

                String line;
                while ((line = bufferedReader.readLine()) != null) {
                    String[] words = line.split(" ");
                    if (words[0].equals("newmtl")) {
                        mtlName = words[1];
                    } else if (words[0].equals("map_Kd")) {
                        for (Obj3DPart partPtr : nameToPartHash.values()) {
                            for (FaceGroup fgroup : partPtr.faceGroup) {
                                if (fgroup.mtlName != null && fgroup.mtlName.equals(mtlName))
                                    fgroup.textureResource = getModelResourceLocation(words[1]);
                            }
                        }
                    }
                }
            }
        } catch (FileNotFoundException e) {
            e.printStackTrace();
            return false;
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }

        part = null;

        try {
            final String txtPath = filePath.replace(".obj", ".txt").replace(".OBJ", ".txt");
            BufferedReader bufferedReader = getResourceAsStream("model/" + txtPath, reload);
            if (bufferedReader == null) {
                Utils.println(String.format(" - failed to load txt '%s'", txtPath));
            } else {
                String line;
                int lineNumber = 0;
                while ((line = bufferedReader.readLine()) != null) {
                    ++lineNumber;
                    String[] words = line.split(" ");
                    if (words[0].startsWith("#")) {
                        // # is a comment - ignore line.
                    } else if (words.length == 1 && "".equals(words[0])) {
                        // empty line, ignore.
                    } else if (words[0].equals("o")) {
                        part = nameToPartHash.get(words[1]);
                    } else if (words[0].equals("f")) {
                        // (the origins are floats like any other too: getFloat("originY") read 0 whatever the .txt
                        // said: the boilers' gauges, the oil separator's basin and the macerator's piece placed
                        // themselves by it; Baughn 2026-11-28: fix it for all)
                        if (words[1].startsWith("origin")) part.nameToFloatHash.put(words[1], Float.valueOf(words[2]));
                        if (words[1].equals("originX")) {
                            part.ox = Float.valueOf(words[2]);
                        } else if (words[1].equals("originY")) {
                            part.oy = Float.valueOf(words[2]);
                        } else if (words[1].equals("originZ")) {
                            part.oz = Float.valueOf(words[2]);
                        } else if (words[1].equals("originX2")) {
                            part.ox2 = Float.valueOf(words[2]);
                        } else if (words[1].equals("originY2")) {
                            part.oy2 = Float.valueOf(words[2]);
                        } else if (words[1].equals("originZ2")) {
                            part.oz2 = Float.valueOf(words[2]);
                        } else {
                            part.nameToFloatHash.put(words[1], Float.valueOf(words[2]));
                        }
                    } else if (words[0].equals("s")) {
                        nameToStringHash.put(words[1], words[2]);
                    } else if (!reload && words.length == 2 && words[0].equals("r")) {
                        int refresh = Integer.parseInt(words[1]);
                        if (refresh != 0) {
                            updateTimer = new Timer();
                            updateTimer.scheduleAtFixedRate(new TimerTask() {
                                @Override
                                public void run() {
                                    Utils.println("Reloading model data from " + filePath);
                                    loadFile(filePath, true);
                                }
                            }, refresh, refresh);
                        }
                    } else {
                        mods.eln.Eln.LOG.warn("Invalid syntax in EA model text file {} on line {}: {}",
                            txtPath, lineNumber, line);
                    }
                }
            }
        } catch (UnsupportedEncodingException e) {
            e.printStackTrace();
        } catch (IOException e) {
            e.printStackTrace();
        }

        xDim = xMax - xMin;
        yDim = yMax - yMin;
        zDim = zMax - zMin;

        dimMax = Math.max(Math.max(xMax, yMax), zMax);
        dimMaxInv = 1.0f / dimMax;

        if (reload) {
            locked = false;
        }

        return true;
    }

    /** The name a part has in this model, or null. */
    public String nameOf(Obj3DPart part) {
        for (var e : nameToPartHash.entrySet()) if (e.getValue() == part) return e.getKey();
        return null;
    }

    /**
     * Is a part named so a see-through light plane (a halo, a glow, a reflection), which a hitbox leaves out? From the
     * 281 part names of the legacy models: alpha, halo, nodepth, reflection, and the LED glows leda0.. (the solid LEDs,
     * led*, ledp*, stay).
     */
    public static boolean isLightPlane(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.contains("alpha") || n.contains("halo") || n.contains("nodepth") || n.contains("reflection") || n.matches("leda\\d+.*");
    }

    /** 26.x: every part (placeholder models that draw a whole 1.12 model). */
    public java.util.Collection<Obj3DPart> parts() {
        return nameToPartHash.values();
    }

    public Obj3DPart getPart(String part) {
        return nameToPartHash.get(part);
    }

    public void draw(String part) {
        Obj3DPart partPtr = getPart(part);
        if (partPtr != null)
            partPtr.draw();
    }

    public String getString(String name) {
        return nameToStringHash.get(name); // Property read from the txt file
    }
}
