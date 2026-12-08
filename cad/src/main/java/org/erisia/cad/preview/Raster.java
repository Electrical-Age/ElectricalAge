package org.erisia.cad.preview;

import org.erisia.cad.Face;

import java.util.List;

/**
 * An offline preview: faces drawn with a z-buffer, textured (nearest texel), lit by one light, orthographic from a yaw
 * and pitch, back faces culled as the game culls them. For before/after pictures, not for judging z-fights (it draws one
 * of two coplanar faces, consistently; the game flickers).
 */
public final class Raster {
    public final int size;
    public final int[] rgb;
    final double[] depth;

    /** The colour of a face at texture coordinate (u, v), ARGB (alpha under 128: a hole). */
    @FunctionalInterface
    public interface Sampler {
        int at(Face f, double u, double v);
    }

    public Raster(int size, int background) {
        this.size = size;
        rgb = new int[size * size];
        depth = new double[size * size];
        java.util.Arrays.fill(rgb, background);
        java.util.Arrays.fill(depth, Double.MAX_VALUE);
    }

    /**
     * The lighting: ambient, plus direct times the light's cosine on a face (the light from the upper left front), plus
     * headlight times the eye's (a light at the eye, so faces turned to the viewer read bright whatever the view);
     * colours clip at full. Defaults: the old one light.
     */
    public double ambient = 0.45, direct = 0.55, headlight = 0;

    /**
     * Draw the faces seen from yaw (about y, degrees) and pitch (degrees, looking down), scaled to fit the box
     * {x0 y0 z0 x1 y1 z1} into the picture. Y is up.
     */
    public void draw(List<Face> faces, Sampler s, double yaw, double pitch, double[] fit) {
        double cy = Math.cos(Math.toRadians(yaw)), sy = Math.sin(Math.toRadians(yaw)), cp = Math.cos(Math.toRadians(pitch)), sp = Math.sin(Math.toRadians(pitch));
        // light from the upper left front
        double lx = -0.4, ly = 0.8, lz = -0.45, ll = Math.sqrt(lx * lx + ly * ly + lz * lz);
        for (Face f : faces) {
            double[] v = new double[3 * f.n];
            for (int i = 0; i < f.n; i++) System.arraycopy(project(f.xyz[3 * i], f.xyz[3 * i + 1], f.xyz[3 * i + 2], yaw, pitch, fit), 0, v, 3 * i, 3);
            double nz1 = sy * f.nx + cy * f.nz, nvz = sp * f.ny + cp * nz1;
            if (nvz >= 0) continue;   // facing away
            double light = ambient + direct * Math.max(0, (f.nx * lx + f.ny * ly + f.nz * lz) / ll) + headlight * -nvz;
            for (int t = 1; t + 1 < f.n; t++) tri(f, s, v, 0, t, t + 1, light);
        }
    }

    /** A point in the picture as draw places it: {x, y (pixels), depth (away from the eye, model units)}. */
    public double[] project(double px, double py, double pz, double yaw, double pitch, double[] fit) {
        double cy = Math.cos(Math.toRadians(yaw)), sy = Math.sin(Math.toRadians(yaw)), cp = Math.cos(Math.toRadians(pitch)), sp = Math.sin(Math.toRadians(pitch));
        double mx = (fit[0] + fit[3]) / 2, my = (fit[1] + fit[4]) / 2, mz = (fit[2] + fit[5]) / 2;
        double ext = Math.max(fit[3] - fit[0], Math.max(fit[4] - fit[1], fit[5] - fit[2])) * 0.62;
        double scale = size / (2 * ext);
        // view space: x right, y up, z away from the eye
        double x = px - mx, y = py - my, z = pz - mz;
        double x1 = cy * x - sy * z, z1 = sy * x + cy * z;
        double y2 = cp * y - sp * z1, z2 = sp * y + cp * z1;
        return new double[]{size / 2.0 - x1 * scale, size / 2.0 - y2 * scale, z2};   // (looking along +z with y up, +x is on the left)
    }

    /**
     * A box's twelve edges (x0 y0 z0 x1 y1 z1) as lines over what is drawn: in argb where nothing drawn is in front of
     * them (two pixels wide), in hidden where something is (one pixel), seen as draw sees.
     */
    public void box(double[] b, int argb, int hidden, double yaw, double pitch, double[] fit) {
        for (int e = 0; e < 12; e++) {
            int axis = e / 4, i = e % 4;
            double[] p = new double[3], q = new double[3];
            int u = (axis + 1) % 3, w = (axis + 2) % 3;
            p[axis] = b[axis];
            q[axis] = b[axis + 3];
            p[u] = q[u] = (i & 1) == 0 ? b[u] : b[u + 3];
            p[w] = q[w] = (i & 2) == 0 ? b[w] : b[w + 3];
            line(project(p[0], p[1], p[2], yaw, pitch, fit), project(q[0], q[1], q[2], yaw, pitch, fit), argb, hidden, Math.max(fit[3] - fit[0], fit[4] - fit[1]) * 0.004);
        }
    }

    /** A line between two projected points, tested against the depths drawn (bias: model units it may be behind). */
    void line(double[] a, double[] b, int argb, int hidden, double bias) {
        int n = (int) Math.ceil(Math.max(Math.abs(b[0] - a[0]), Math.abs(b[1] - a[1])) * 2) + 1;
        for (int k = 0; k <= n; k++) {
            double t = k / (double) n, x = a[0] + (b[0] - a[0]) * t, y = a[1] + (b[1] - a[1]) * t, z = a[2] + (b[2] - a[2]) * t;
            int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
            if (ix < 0 || iy < 0 || ix >= size || iy >= size) continue;
            boolean seen = z <= depth[iy * size + ix] + bias;
            if (seen) {
                rgb[iy * size + ix] = argb;
                if (ix + 1 < size) rgb[iy * size + ix + 1] = argb;
                if (iy + 1 < size) rgb[(iy + 1) * size + ix] = argb;
            } else if (rgb[iy * size + ix] != argb) rgb[iy * size + ix] = hidden;
        }
    }

    void tri(Face f, Sampler s, double[] v, int a, int b, int c, double light) {
        double ax = v[3 * a], ay = v[3 * a + 1], bx = v[3 * b], by = v[3 * b + 1], cx = v[3 * c], cy = v[3 * c + 1];
        double area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
        if (Math.abs(area) < 1e-9) return;
        int x0 = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx)))), x1 = Math.min(size - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx))));
        int y0 = Math.max(0, (int) Math.floor(Math.min(ay, Math.min(by, cy)))), y1 = Math.min(size - 1, (int) Math.ceil(Math.max(ay, Math.max(by, cy))));
        for (int y = y0; y <= y1; y++)
            for (int x = x0; x <= x1; x++) {
                double px = x + 0.5, py = y + 0.5;
                double wa = ((bx - px) * (cy - py) - (by - py) * (cx - px)) / area, wb = ((cx - px) * (ay - py) - (cy - py) * (ax - px)) / area, wc = 1 - wa - wb;
                if (wa < -1e-9 || wb < -1e-9 || wc < -1e-9) continue;
                double z = wa * v[3 * a + 2] + wb * v[3 * b + 2] + wc * v[3 * c + 2];
                int i = y * size + x;
                if (z >= depth[i] - 1e-6) continue;
                double u = 0, w = 0;
                if (f.uv != null) {
                    u = wa * f.uv[2 * a] + wb * f.uv[2 * b] + wc * f.uv[2 * c];
                    w = wa * f.uv[2 * a + 1] + wb * f.uv[2 * b + 1] + wc * f.uv[2 * c + 1];
                }
                int col = s.at(f, u, w);
                if ((col >>> 24) < 128) continue;
                depth[i] = z;
                int r = (int) Math.min(255, ((col >> 16) & 255) * light), g = (int) Math.min(255, ((col >> 8) & 255) * light), bl = (int) Math.min(255, (col & 255) * light);
                rgb[i] = 0xFF000000 | r << 16 | g << 8 | bl;
            }
    }

    /** Multiply two ARGB colours. */
    public static int tint(int c, int t) {
        int r = ((c >> 16) & 255) * ((t >> 16) & 255) / 255, g = ((c >> 8) & 255) * ((t >> 8) & 255) / 255, b = (c & 255) * (t & 255) / 255;
        return (c & 0xFF000000) | r << 16 | g << 8 | b;
    }

    public void writePng(java.nio.file.Path path) throws java.io.IOException {
        var img = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, size, size, rgb, 0, size);
        javax.imageio.ImageIO.write(img, "png", path.toFile());
    }

    /** Several pictures side by side, with a gap. */
    public static void writeRow(java.nio.file.Path path, List<Raster> pics) throws java.io.IOException {
        int s = pics.get(0).size, gap = 4;
        var img = new java.awt.image.BufferedImage(pics.size() * (s + gap) - gap, s, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < pics.size(); i++) img.setRGB(i * (s + gap), 0, s, s, pics.get(i).rgb, 0, s);
        javax.imageio.ImageIO.write(img, "png", path.toFile());
    }
}
