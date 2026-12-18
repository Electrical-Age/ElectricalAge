package mods.eln.client;

import mods.eln.client.gui.ElnScreen;
import mods.eln.gui.ElnNodeMenu;
import mods.eln.node.voxel.PipeSensorPart;
import mods.eln.node.voxel.PipeSensorPart.Row;
import mods.eln.node.voxel.VoxelNode;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import static mods.eln.i18n.I18N.tr;

/**
 * The fluid bus sensor's screen (layout gui/fluid_bus_sensor.json; Baughn 2026-12-17): per row, what it reads (a
 * drop-down: off, pressure, temperature, a fluid's fraction or quantity), the fluid (for those two), the full scale (a
 * bus level of 1), its channel (the swatch and button every bus screen has) and its reading now. Each change goes to
 * the server as a row packet (VoxelNode.PART_ROW_PACKET); the readings come back with the block's publish, every few
 * ticks while the screen is open (NodeMenus.PART_SPEC).
 */
public class FluidBusSensorScreen extends ElnScreen {
    /** The part on the client: found again at each use (a publish replaces the block's parts). */
    final Part part;
    /** The species a row may read (the menu's open data): keys, names. */
    final String[] keys, names;

    /** A PART menu's render: the block and the part's point, by which the published part is found. */
    public record Part(net.minecraft.core.BlockPos pos, int[] at) {
        public PipeSensorPart get() {
            var level = Minecraft.getInstance().level;
            if (level == null || !(level.getBlockEntity(pos) instanceof mods.eln.node.voxel.VoxelNodeEntity e)) return null;
            for (var p : e.clientParts)
                if (p instanceof PipeSensorPart s && s.sensing == PipeSensorPart.BUS && s.x == at[0] && s.y == at[1] && s.z == at[2]) return s;
            return null;
        }
    }

    public FluidBusSensorScreen(ElnNodeMenu menu, Inventory inventory, Component title, Object render) {
        super(menu, inventory, title);
        this.part = (Part) render;
        keys = new String[menu.partData.size()];
        names = new String[menu.partData.size()];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = menu.partData.get(i)[0];
            names[i] = menu.partData.get(i)[1];
        }
    }

    static final String[] WHAT = {tr("Off"), tr("Pressure"), tr("Temperature"), tr("Fraction"), tr("Quantity")};

    Row row(int i) {
        PipeSensorPart s = part.get();
        return s == null || i >= s.rows.length ? null : s.rows[i];
    }

    int speciesIndex(Row r) {
        for (int i = 0; i < keys.length; i++) if (keys[i].equals(r.species)) return i;
        return -1;
    }

    @Override
    protected void init() {
        super.init();
        // the column headings (Baughn 2026-12-18: the full scale needs one), each over its column's first control
        heading("head", "button", "w0", tr("Reads"));
        heading("head", "button", "p0", tr("Fluid"));
        heading("head", "field", "f0", tr("Full scale"));
        heading("head", "button", "c0", tr("Channel"));
        heading("head", "text", "v0", tr("Now"));
        for (int t = 0; t < PipeSensorPart.ROWS; t++) {
            final int i = t;
            dropdown("w" + i, WHAT, () -> row(i) == null ? 0 : row(i).what, w -> send(i, VoxelNode.ROW_WHAT, w),
                tr("Row %1$ reading", i + 1), tr("Fraction: share by volume at the sensor. Quantity: buckets in the pipe or device."));
            var sp = dropdown("p" + i, names, () -> row(i) == null ? -1 : speciesIndex(row(i)), k -> sendSpecies(i, keys[k]),
                tr("Row %1$ fluid", i + 1));
            refreshers.add(() -> sp.visible = row(i) != null && row(i).bySpecies());
            var f = field("f" + i, () -> row(i) == null ? "" : num(row(i).scale), v -> {
                try {
                    send(i, VoxelNode.ROW_SCALE, Double.parseDouble(v.trim()));
                } catch (NumberFormatException e) {
                    // (not a number: the server's value stays, and shows again; so does one the server refuses, 0 or less)
                }
            }, tr("Full scale: the reading, in its unit, that sends 1.0 on the channel"));
            refreshers.add(() -> f.visible = row(i) != null && row(i).what != Row.OFF);
            busChannel("s" + i, "c" + i, () -> row(i) == null ? mods.eln.bus.BusChannel.UNUSED : row(i).channel,
                c -> send(i, VoxelNode.ROW_CHANNEL, c), tr("Row %1$ bus channel", i + 1));
            text("v" + i, () -> {
                Row r = row(i);
                return r == null || r.what == Row.OFF ? "" : PipeSensorPart.reading(r.what, r.value);
            });
        }
    }

    /** A row's field to the server (VoxelNode.rowPacket): what or channel as a byte, the full scale as a float. */
    void send(int row, byte field, double v) {
        send(row, field, out -> {
            if (field == VoxelNode.ROW_SCALE) out.writeFloat((float) v);
            else out.writeByte((int) v);
        });
    }

    void sendSpecies(int row, String key) {
        send(row, VoxelNode.ROW_SPECIES, out -> out.writeUTF(key));
    }

    interface Body {
        void write(java.io.DataOutputStream out) throws java.io.IOException;
    }

    void send(int row, byte field, Body body) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getBlockEntity(menu.pos) instanceof mods.eln.node.NodeBlockEntity be)) return;
        try {
            var bos = new java.io.ByteArrayOutputStream();
            var out = new java.io.DataOutputStream(bos);
            be.preparePacketForServer(out);
            out.writeByte(VoxelNode.PART_ROW_PACKET);
            out.writeInt(menu.descriptorId);
            out.writeByte(row);
            out.writeByte(field);
            body.write(out);
            be.sendPacketToServer(bos);
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
    }
}
