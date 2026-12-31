package mods.eln.bugreport;

import mods.eln.Eln;
import mods.eln.gametest.TestCase;
import mods.eln.gametest.TestContext;
import mods.eln.gametest.cases.Ids;
import mods.eln.misc.Direction;
import mods.eln.sixnode.energymeter.EnergyMeterElement;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** /eln bugreport on a small plant: everything is in it, the energy meter's password isn't, and its fluid network can
 *  be run again from it. Anyone may use the command; describing a device stays with ops. */
public final class BugReportCases implements TestCase {
    private static final String PASSWORD = "Xyzzy hunter2", TELLTALE = "hunter2";
    private EnergyMeterElement meter;

    public static void addTo(List<TestCase> cases) {
        cases.add(new BugReportCases());
    }

    public String id() {
        return "bug_report_collects";
    }

    public int width() {
        return 16;
    }

    public void build(TestContext c) {
        c.source(Ids.six("Electrical Source"), c.at(1, 1, 1), Eln.LVU);
        var booth = (mods.eln.transparentnode.teleporter.TeleporterElement) mods.eln.gametest.cases.Wp10bCases.placeFacing(c, Ids.transparent("Experimental Transporter"), c.at(9, 1, 1), Direction.XN);
        CompoundTag t0 = new CompoundTag();
        booth.writeToNBT(t0);
        t0.putByte("targetKind", mods.eln.transparentnode.teleporter.Target.KIND_COORDS);
        t0.putInt("targetX", 7654321);
        booth.readFromNBT(t0);
        meter = (EnergyMeterElement) c.placeSix(Ids.six("Energy Meter"), c.at(2, 1, 1));
        meter.networkUnserialize(c.stream(o -> {
            o.writeByte(EnergyMeterElement.clientPasswordId);
            o.writeUTF(PASSWORD);
        }));
        for (int x = 4; x <= 5; x++) {
            var t = c.placeTransparent(Ids.transparent("Iron Tank"), c.at(x, 1, 1));
            t.front = Direction.XP;
            t.reconnect();
        }
    }

    public void measure(TestContext c) {
        BlockPos at = c.at(2, 1, 1);
        c.check("the meter took its password", PASSWORD.equals(TestContext.field(meter, "password")), "");
        try {
            Collector col = new Collector(new Collector.Request(c.level(), at, at, "it hums", "c0de"), List.of());
            int ticks = 1;
            while (!col.tick()) ticks++;
            Map<String, byte[]> files = ReportZip.read(ReportZip.pack(col.files(), ReportZip.MAX_ZIP));
            for (String f : List.of("report.json", "devices.json", "nodes.nbt", "electrical.json", "electrical.txt", "thermal.txt", "errors.txt", "fluid/stats.txt", "fluid/0.map.txt"))
                c.check(f + " is in", files.containsKey(f), files.keySet() + " in " + ticks + " ticks");
            String report = text(files, "report.json");
            c.check("no part failed", !report.contains(" failed"), report.substring(report.lastIndexOf("\"notes\"")));
            c.check("what the player wrote is in", report.contains("it hums"), "");
            c.check("and the code of the report it goes with", report.contains("\"with\": \"c0de\""), "");
            c.check("there is something to report on here", col.anything(), "");
            BlockPos high = at.above(200);
            c.check("nothing far above", !new Collector(new Collector.Request(c.level(), high, high, "", ""), List.of()).anything(), "");
            CompoundTag nodes = NbtIo.readCompressed(new ByteArrayInputStream(files.get("nodes.nbt")), NbtAccounter.unlimitedHeap());
            String saved = nodes.toString();
            c.check("the meter is saved, its password as a code", saved.contains("password:\"~"), "");
            c.check("the electrical dump names the meter", text(files, "electrical.json").contains("EnergyMeterElement"), "");
            for (var e : files.entrySet()) c.check("no password in " + e.getKey(), !new String(e.getValue(), StandardCharsets.UTF_8).contains(TELLTALE), "");
            c.check("nor where the teleporter leads", !text(files, "devices.json").contains("7654321") && !saved.contains("7654321"), "");
            c.check("no password in the saved data", !saved.contains(TELLTALE), "");
            String dump = files.keySet().stream().filter(f -> f.matches("fluid/\\d+\\.txt")).findFirst().orElse(null);
            c.check("a fluid network is dumped", dump != null, files.keySet().toString());
            if (dump != null) {
                double[] dt = new double[1];
                c.check("and reads back", mods.eln.fluidcore.NetworkDump.read(text(files, dump), dt).nodes.size() > 0, "dt " + dt[0]);
            }
        } catch (Exception e) {
            c.check("the report is made", false, e.toString());
        }
        var player = c.player().createCommandSourceStack().withPermission(net.minecraft.server.permissions.PermissionSet.NO_PERMISSIONS);
        var commands = c.level().getServer().getCommands().getDispatcher();
        c.check("anyone may report", commands.parse("eln bugreport it hums", player).getExceptions().isEmpty()
            && !commands.parse("eln bugreport it hums", player).getReader().canRead(), "");
        String issue = BugReports.issue("ELN-7K3FQ2X9", "it hums & \"sparks\" #5").toString();
        c.check("the issue has what was typed, escaped", issue.endsWith("it%20hums%20%26%20%22sparks%22%20%235"), issue);
        c.check("describe stays with ops", commands.parse("eln describe 0 0 0", player).getReader().canRead(), "");
    }

    private static String text(Map<String, byte[]> files, String name) {
        return new String(files.getOrDefault(name, new byte[0]), StandardCharsets.UTF_8);
    }
}
