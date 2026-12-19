package mods.eln.oil;

import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElementRender;
import mods.eln.node.transparent.TransparentNodeEntity;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The tank: its vessel, its sight glass (TankElement's fill and steam, published) and its coupled ports.
 * Each coupled port draws a continuation of the connected pipe straight into the tank shell with a compact bolted
 * collar (~30 % wider than the pipe) seated on the shell surface (Baughn 2026-12-18).
 */
public class TankRender extends TransparentNodeElementRender {
    final TankDescriptor desc;
    public float fill;
    /** Its liquid layers when it holds more than one (each one's top and colour; empty: one liquid, drawn as before). */
    float[] layerTops = new float[0];
    int[] layerColours = new int[0];
    /** Whether its gas is mostly steam (the sight glass shows it over the water). */
    public boolean steam;
    /** Whether it draws the tank (a lone tank, or a box's lowest corner), and the box's size. */
    public boolean draws = true;
    public int sx = 1, sy = 1, sz = 1;
    /** Its ports with a pipe on them (TankElement.coupled); its place in the box (0 alone). */
    public int coupled, ox, oy, oz;
    /** Connected pipe spec per port bit 4..12 (TankElement.portSpec): (alloy ? 0x80 : 0) | round(drawn * 16). */
    public int[] portSpec = new int[13];
    /** The shell's radius (px; mods.eln.cad.models.Tank R) and its top (px). */
    public static final float SHELL_R = 5.5f, SHELL_TOP = 15f;
    /** The shell's flat top's radius and its rim's height (px), max pipe radius (XL), how far ports sink into the shell (px). */
    public static final double TOP_FLAT_R = 4.0, TOP_RIM = 14.5, NOZZLE_R = 3.0, SINK = 0.5;
    /** The 14-sided shell's flats lie this much inside its radius (PlumbingCases' shell test too). */
    public static final double FLATS = Math.cos(Math.PI / 14);

    /** One scaled unit-part cylinder drawn for a coupled port (shared with TankPortPreviewTest). */
    public record PortPiece(String part, float yPx, float startPx, float lenPx, float rPx, float turnDeg, float pivotPx) {
    }

    public TankRender(TransparentNodeEntity entity, TransparentNodeDescriptor d) {
        super(entity, d);
        desc = (TankDescriptor) d;
    }

    /** Connected pipe radius (px) for port bit 4..12, falling back to the tank's own tier pipe. */
    public float portRadius(int bit) {
        int raw = bit >= 0 && bit < portSpec.length ? (portSpec[bit] & 0x7F) : 0;
        if (raw > 0) return raw / 32f;
        return desc != null && desc.pipeTier() == 1 ? 0.75f : 0.5f;
    }

    /** Whether the pipe connected to port bit 4..12 is alloy. */
    public boolean portAlloy(int bit) {
        if (bit >= 0 && bit < portSpec.length && portSpec[bit] != 0) return (portSpec[bit] & 0x80) != 0;
        return desc != null && desc.pipeTier() == 1;
    }

    /** Compact flange collar radius (px) for a pipe of radius r: ~30 % wider than the pipe (at least +0.15 px lip, capped at 3.75 px). */
    public static double flangeRadius(double r) {
        return Math.min(3.75, Math.max(1.3 * r, r + 0.15));
    }

    /** How far the flange collar stands proud outside the tank shell surface (px). */
    public static double collarProud(double r) {
        return Math.min(0.95, Math.max(0.55, 0.35 * r + 0.35));
    }

    /** Cylinders to draw for a coupled side port on `face` (2..5) at height `yPx` for a pipe of radius `r` and metal `alloy`. */
    public List<PortPiece> sidePieces(int face, float yPx, float r, boolean alloy) {
        float[] sp = sidePort(face, r);
        String pipePart = alloy ? "pipe_alloy" : "pipe_iron";
        List<PortPiece> out = new ArrayList<>(4);
        if (sp[3] != 0) {
            float pivot = (float) (r * Math.sin(Math.toRadians(Math.abs(sp[3]))));
            out.add(new PortPiece(pipePart, yPx, 0f, pivot + 0.4f, r, 0f, 0f));
            out.add(new PortPiece("collar", yPx, 0f, Math.min(sp[1], pivot * 2 + 0.5f), r + 0.25f, 0f, 0f));
            out.add(new PortPiece(pipePart, yPx, pivot, sp[0] - pivot, r, sp[3], pivot));
            if (sp[2] - sp[1] > 0.05f) out.add(new PortPiece("collar", yPx, sp[1], sp[2] - sp[1], (float) flangeRadius(r), sp[3], pivot));
        } else {
            out.add(new PortPiece(pipePart, yPx, 0f, sp[0], r, 0f, 0f));
            if (sp[2] - sp[1] > 0.05f) out.add(new PortPiece("collar", yPx, sp[1], sp[2] - sp[1], (float) flangeRadius(r), 0f, 0f));
        }
        return out;
    }

    /** Cylinders to draw for a coupled top port for a pipe of radius `r` and metal `alloy`. */
    public List<PortPiece> topPieces(float r, boolean alloy) {
        float[] tp = topPort(r);
        List<PortPiece> out = new ArrayList<>(2);
        out.add(new PortPiece(alloy ? "pipe_alloy" : "pipe_iron", 0f, 0f, tp[0], r, 0f, 0f));
        if (tp[2] - tp[1] > 0.05f) out.add(new PortPiece("collar", 0f, tp[1], tp[2] - tp[1], (float) flangeRadius(r), 0f, 0f));
        return out;
    }

    @Override
    public void draw() {
        // coupled ports: connected pipe running directly into the shell, with a compact bolted ~1.3x collar on the shell
        if (coupled != 0) {
            for (int face = 2; face <= 5; face++)
                for (int hi = 0; hi < 2; hi++) {
                    int bit = 2 * face + hi;
                    if ((coupled & 1 << bit) == 0) continue;
                    mods.eln.gl.GL11.glPushMatrix();
                    mods.eln.misc.Direction.fromEnumFacing(net.minecraft.core.Direction.from3DDataValue(face)).glRotateXnRef();
                    for (PortPiece p : sidePieces(face, hi == 0 ? TankElement.LOW : TankElement.HIGH, portRadius(bit), portAlloy(bit)))
                        drawSideCylinder(p);
                    mods.eln.gl.GL11.glPopMatrix();
                }
            if ((coupled & 1 << 12) != 0)
                for (PortPiece p : topPieces(portRadius(12), portAlloy(12))) drawTopCylinder(p);
        }
        if (!draws) return;
        if (sx == 1 && sy == 1 && sz == 1) {
            front.glRotateXnRef();
            desc.drawShell();
            desc.drawGlass(fill, steam, layerTops, layerColours);
            return;
        }
        // a box (TankGroup): one shell and sight glass over all of it, from its lowest corner (Baughn 2026-10-29)
        mods.eln.gl.GL11.glTranslatef((sx - 1) / 2f, (sy - 1) / 2f, (sz - 1) / 2f);
        front.glRotateXnRef();
        boolean alongX = front == mods.eln.misc.Direction.XN || front == mods.eln.misc.Direction.XP;
        float across = alongX ? sx : sz;
        mods.eln.gl.GL11.glPushMatrix();
        mods.eln.gl.GL11.glScalef(across, sy, alongX ? sz : sx);
        desc.drawShell();
        mods.eln.gl.GL11.glPopMatrix();
        // the sight glass on the scaled shell's front, the box's height but its own width (Baughn 2026-11-03)
        mods.eln.gl.GL11.glTranslatef(-(across - 1) * SHELL_R / 16f, 0, 0);
        mods.eln.gl.GL11.glScalef(1, sy, 1);
        desc.drawGlass(fill, steam, layerTops, layerColours);
    }

    private void drawSideCylinder(PortPiece p) {
        if (p.lenPx <= 0.05f || p.rPx <= 0.01f) return;
        float[] o = desc.partOrigin(p.part);
        if (o == null) return;
        mods.eln.gl.GL11.glPushMatrix();
        mods.eln.gl.GL11.glTranslatef(-0.5f + p.pivotPx / 16f, (p.yPx - 8f) / 16f, 0);
        if (p.turnDeg != 0) mods.eln.gl.GL11.glRotatef(p.turnDeg, 0, 1, 0);
        float relStart = p.startPx - p.pivotPx;
        if (relStart != 0) mods.eln.gl.GL11.glTranslatef(relStart / 16f, 0, 0);
        mods.eln.gl.GL11.glScalef(p.lenPx, p.rPx, p.rPx);
        mods.eln.gl.GL11.glTranslatef(-o[0], -o[1], -o[2]);
        desc.drawPart(p.part);
        mods.eln.gl.GL11.glPopMatrix();
    }

    private void drawTopCylinder(PortPiece p) {
        if (p.lenPx <= 0.05f || p.rPx <= 0.01f) return;
        float[] o = desc.partOrigin(p.part);
        if (o == null) return;
        mods.eln.gl.GL11.glPushMatrix();
        mods.eln.gl.GL11.glTranslatef(0, 0.5f - p.startPx / 16f, 0);
        mods.eln.gl.GL11.glRotatef(-90f, 0, 0, 1);
        mods.eln.gl.GL11.glScalef(p.lenPx, p.rPx, p.rPx);
        mods.eln.gl.GL11.glTranslatef(-o[0], -o[1], -o[2]);
        desc.drawPart(p.part);
        mods.eln.gl.GL11.glPopMatrix();
    }

    /** From this block's FACE (3D value, a side) to just inside the box's shell (px), all round a cylinder of radius rad. */
    public float nozzle(int face, double rad) {
        boolean alongX = face == 4 || face == 5;
        int o = alongX ? ox : oz, n = alongX ? sx : sz, oAcross = alongX ? oz : ox, nAcross = alongX ? sz : sx;
        double across = (oAcross * 16 + 8) - nAcross * 8.0, half = SHELL_R * FLATS * nAcross;
        double edge = Math.min(Math.abs(across) + rad, 0.95 * half);
        double reach = SHELL_R * FLATS * n * Math.sqrt(1 - edge * edge / (half * half));
        boolean high = face == 3 || face == 5;
        double faceAt = high ? (o + 1) * 16 : o * 16, shellAt = high ? n * 8.0 + reach : n * 8.0 - reach;
        return (float) (Math.max(0, Math.abs(shellAt - faceAt)) + SINK);
    }

    /**
     * Side port geometry for a connected pipe of radius r: {pipeLen, collarStart, collarEnd, turnDeg}.
     * Straight in whenever the collar fits on the curved shell; corner ports whose straight line misses the shell turn
     * toward the nearest point on the shell ellipse (Baughn 2026-11-09).
     */
    public float[] sidePort(int face, double r) {
        double rf = flangeRadius(r);
        boolean alongX = face == 4 || face == 5;
        int o = alongX ? ox : oz, n = alongX ? sx : sz, oAcross = alongX ? oz : ox, nAcross = alongX ? sz : sx;
        double au = SHELL_R * FLATS * n, av = SHELL_R * FLATS * nAcross;
        double v = oAcross * 16 + 8;
        if (Math.abs(v - nAcross * 8.0) + rf <= 0.95 * av) {
            double outerAcross = Math.min(Math.abs(v - nAcross * 8.0), 0.95 * SHELL_R * nAcross);
            double outerReach = SHELL_R * n * Math.sqrt(1 - outerAcross * outerAcross / (SHELL_R * nAcross * SHELL_R * nAcross));
            boolean high = face == 3 || face == 5;
            double faceAt = high ? (o + 1) * 16 : o * 16, outerShell = high ? n * 8.0 + outerReach : n * 8.0 - outerReach;
            double shellCenter = Math.max(0, Math.abs(outerShell - faceAt));
            float collarEnd = nozzle(face, rf);
            float pipeLen = Math.max(nozzle(face, r), collarEnd + 0.1f);
            float collarStart = (float) Math.max(0.0, shellCenter - collarProud(r));
            return new float[]{pipeLen, collarStart, collarEnd, 0f};
        }
        boolean high = face == 3 || face == 5;
        double faceAt = high ? (o + 1) * 16 : o * 16;
        double best = Double.MAX_VALUE, bu = 0, bv = 0;
        for (int k = 0; k < 1440; k++) {
            double t = 2 * Math.PI * k / 1440, pu = n * 8.0 + au * Math.cos(t), pv = nAcross * 8.0 + av * Math.sin(t);
            double d = Math.hypot(pu - faceAt, pv - v);
            if (d < best) {
                best = d;
                bu = pu;
                bv = pv;
            }
        }
        double in = Math.abs(bu - faceAt), side = bv - v;
        double rMin = Math.min(au, av);
        double sagPipe = rMin > r ? rMin - Math.sqrt(rMin * rMin - r * r) : r;
        double sagCollar = rMin > rf ? rMin - Math.sqrt(rMin * rMin - rf * rf) : rf;
        double sideModel = switch (face) {
            case 2, 5 -> -side;
            default -> side;
        };
        float collarEnd = (float) (best + sagCollar + SINK);
        float pipeLen = Math.max((float) (best + sagPipe + SINK), collarEnd + 0.1f);
        float collarStart = (float) Math.max(0.0, best - collarProud(r));
        return new float[]{pipeLen, collarStart, collarEnd, (float) Math.toDegrees(Math.atan2(-sideModel, in))};
    }

    /** From this block's top down into the box's shell (px), all round a cylinder of radius rad. */
    public float topNozzle(double rad) {
        double dx = (ox * 16 + 8) - sx * 8.0, dz = (oz * 16 + 8) - sz * 8.0;
        double rho = Math.hypot(dx / (SHELL_R * sx), dz / (SHELL_R * sz)) + rad / (SHELL_R * Math.min(sx, sz));
        double flat = TOP_FLAT_R / SHELL_R;
        double top = rho <= flat ? SHELL_TOP : rho >= 1 ? TOP_RIM : SHELL_TOP - (SHELL_TOP - TOP_RIM) * (rho - flat) / (1 - flat);
        return (float) (16 * sy - top * sy + SINK);
    }

    /** Top port geometry for a connected pipe of radius r: {pipeLen, collarStart, collarEnd} measured down from y = 16. */
    public float[] topPort(double r) {
        double rf = flangeRadius(r);
        double shellCenter = Math.max(0, topNozzle(0) - SINK);
        float collarEnd = topNozzle(rf);
        float pipeLen = Math.max(topNozzle(r), collarEnd + 0.1f);
        float collarStart = (float) Math.max(0.05, shellCenter - collarProud(r));
        return new float[]{pipeLen, collarStart, collarEnd};
    }

    /** A box draws past its block: its whole size. */
    @Override
    public net.minecraft.world.phys.AABB renderBounds() {
        var p = tileEntity.getBlockPos();
        return draws && (sx > 1 || sy > 1 || sz > 1) ? new net.minecraft.world.phys.AABB(p.getX(), p.getY(), p.getZ(), p.getX() + sx, p.getY() + sy, p.getZ() + sz).inflate(1) : null;
    }

    @Override
    public void networkUnserialize(DataInputStream stream) {
        super.networkUnserialize(stream);
        try {
            fill = stream.readFloat();
            steam = stream.readBoolean();
            int n = stream.readByte();
            layerTops = new float[n];
            layerColours = new int[n];
            for (int l = 0; l < n; l++) {
                layerTops[l] = stream.readFloat();
                layerColours[l] = stream.readInt();
            }
            draws = stream.readBoolean();
            sx = stream.readByte();
            sy = stream.readByte();
            sz = stream.readByte();
            coupled = stream.readShort();
            ox = stream.readByte();
            oy = stream.readByte();
            oz = stream.readByte();
            java.util.Arrays.fill(portSpec, 0);
            for (int b = 4; b <= 12; b++) if ((coupled & (1 << b)) != 0) portSpec[b] = stream.readUnsignedByte();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
