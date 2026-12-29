package mods.eln.sim;

import mods.eln.node.NodeBase;
import mods.eln.sim.process.destruct.FaultNetwork;

import mods.eln.misc.Utils;
import mods.eln.sim.mna.RootSystem;
import mods.eln.sim.mna.component.Component;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.process.destruct.IDestructable;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class Simulator /* ,IPacketHandler */ {

    public RootSystem mna;

    /** The slow thermal list's step, s (electrical cables' and some devices' loads: setAsSlow), once per tick. */
    public static final double THERMAL_SLOW_PERIOD = 0.05;

    private ArrayList<IProcess> slowProcessList;
    private List<IProcess> slowPreProcessList;

    private ArrayList<IProcess> electricalProcessList;

    private ArrayList<IProcess> thermalFastProcessList, thermalSlowProcessList;
    private ArrayList<ThermalConnection> thermalFastConnectionList, thermalSlowConnectionList;
    private ArrayList<ThermalLoad> thermalFastLoadList, thermalSlowLoadList;
    private Set<IDestructable> destructableSet;

    boolean run;

    /** Run d.destructImpl() at the end of this slow tick (only the worst of each circuit; see tick()). */
    public void queueDestruct(IDestructable d) {
        destructableSet.add(d);
    }

    public double electricalPeriod, thermalPeriod, callPeriod;
    int electricalInterSystemOverSampling;
    int nodeCount = 0;

    int simplifyCMin = 0;
    int simplifyCMax = 100;

    double avgTickTime = 0;
    long electricalNsStack = 0, thermalFastNsStack = 0, slowNsStack = 0, thermalSlowNsStack = 0;

    double timeout = 0;
    double electricalTimeout = 0;
    double thermalTimeout = 0;

    private int printTimeCounter = 0;

    /** Per-tick timings for the cable benchmark (gametest CableBench); null outside it. */
    public interface TickProbe {
        void tick(long electricalNs, long thermalFastNs, long thermalSlowNs, long slowNs, long totalNs);
    }

    public static volatile TickProbe probe;

    /** List sizes {electrical processes, thermal fast loads, fast connections, fast processes, slow loads, slow connections, slow processes, slow processes (non-thermal)}. */
    public int[] counts() {
        return new int[]{electricalProcessList.size(), thermalFastLoadList.size(), thermalFastConnectionList.size(), thermalFastProcessList.size(),
            thermalSlowLoadList.size(), thermalSlowConnectionList.size(), thermalSlowProcessList.size(), slowProcessList.size()};
    }

    public ArrayList<IProcess> getElectricalProcessList() {
        return electricalProcessList;
    }

    public double getMinimalThermalC(double Rs, double Rp) {
        return thermalPeriod * 3 / ((1 / (1 / Rp + 1 / Rs)));
    }

    public boolean checkThermalLoad(double thermalRs, double thermalRp, double thermalC) {
        if (thermalC < getMinimalThermalC(thermalRs, thermalRp)) {
            mods.eln.Eln.LOG.warn("checkThermalLoad: Rs {}, Rp {}, C {} are too fast for the simulator", thermalRs, thermalRp, thermalC);
            throw new IllegalStateException("Thermal load outside safe limits.");
        }
        return true;
    }

    public Simulator(double callPeriod, double electricalPeriod, int electricalInterSystemOverSampling, double thermalPeriod) {
        this.callPeriod = callPeriod;
        this.electricalPeriod = electricalPeriod;
        this.electricalInterSystemOverSampling = electricalInterSystemOverSampling;
        this.thermalPeriod = thermalPeriod;


        mna = new RootSystem(electricalPeriod, electricalInterSystemOverSampling);

        slowProcessList = new ArrayList<IProcess>();
        slowPreProcessList = new ArrayList<IProcess>();

        electricalProcessList = new ArrayList<IProcess>();
        // electricalConnectionList = new ArrayList<ElectricalConnection>();
        // electricalLoadList = new ArrayList<ElectricalLoad>();

        thermalFastProcessList = new ArrayList<IProcess>();
        thermalSlowProcessList = new ArrayList<IProcess>();
        thermalFastConnectionList = new ArrayList<ThermalConnection>();
        thermalFastLoadList = new ArrayList<ThermalLoad>();
        thermalSlowConnectionList = new ArrayList<ThermalConnection>();
        thermalSlowLoadList = new ArrayList<ThermalLoad>();
        destructableSet = new HashSet<IDestructable>();

        run = false;
    }

    public void init() {
        warnedSubstepCap = false;
        nodeCount = 0;

        mna = new RootSystem(electricalPeriod, electricalInterSystemOverSampling);

        slowProcessList.clear();
        slowPreProcessList.clear();

        electricalProcessList.clear();
        // electricalConnectionList.clear();
        // electricalLoadList.clear();

        thermalFastProcessList.clear();
        thermalSlowProcessList.clear();
        thermalFastConnectionList.clear();
        thermalFastLoadList.clear();
        thermalSlowConnectionList.clear();
        thermalSlowLoadList.clear();
        destructableSet.clear();

        run = true;
    }

    public void stop() {
        nodeCount = 0;

        mna = null;

        slowProcessList.clear();
        slowPreProcessList.clear();

        electricalProcessList.clear();
        // electricalConnectionList.clear();
        // electricalLoadList.clear();

        thermalFastProcessList.clear();
        thermalSlowProcessList.clear();
        thermalFastConnectionList.clear();
        thermalFastLoadList.clear();
        thermalSlowConnectionList.clear();
        thermalSlowLoadList.clear();
        destructableSet.clear();

        run = false;
    }

    public void addElectricalComponent(Component c) {
        if (c != null) {
            mna.addComponent(c);
            // electricalConnectionList.add(connection);
            // connection.L1.electricalConnections.add(connection);
            // connection.L2.electricalConnections.add(connection);
        }
    }

    public void removeElectricalComponent(Component c) {
        if (c != null) {
            mna.removeComponent(c);

            // electricalConnectionList.remove(connection);
            // connection.L1.electricalConnections.remove(connection);
            // connection.L2.electricalConnections.remove(connection);
        }
    }

    public void addThermalConnection(ThermalConnection connection) {
        if (connection != null) {
            if (connection.L1.isSlow() == connection.L2.isSlow()) {
                if (connection.L1.isSlow()) {
                    thermalSlowConnectionList.add(connection);
                    slowJoined = true;
                } else {
                    thermalFastConnectionList.add(connection);
                    fastJoined = true;
                }

            } else {
                mods.eln.Eln.LOG.warn("addThermalConnection: one load is slow, the other fast");
            }
        }
    }

    public void removeThermalConnection(ThermalConnection connection) {
        if (connection != null) {
            thermalSlowConnectionList.remove(connection);
            thermalFastConnectionList.remove(connection);
        }
    }

    public void addElectricalLoad(State load) {
        if (load != null) {
            mna.addState(load);
        }
    }

    public void removeElectricalLoad(State load) {
        if (load != null) {
            mna.removeState(load);
        }
    }

    public void addThermalLoad(ThermalLoad load) {
        if (load != null) {
            load.stepBound = load.stepGersh = 0;   // (gathered while it was off the list, by a connection left behind)
            if (load.isSlow()) {
                thermalSlowLoadList.add(load);
                slowJoined = true;
            } else {
                thermalFastLoadList.add(load);
                fastJoined = true;
            }
        }
    }

    public void removeThermalLoad(ThermalLoad load) {
        if (load != null) {
            thermalSlowLoadList.remove(load);
            thermalFastLoadList.remove(load);
        }
    }

    public void addSlowProcess(IProcess process) {
        if (process != null) slowProcessList.add(process);
    }

    public void removeSlowProcess(IProcess process) {
        if (process != null) slowProcessList.remove(process);
    }

    public void addSlowPreProcess(IProcess process) {
        if (process != null) slowPreProcessList.add(process);
    }

    public void removeSlowPreProcess(IProcess process) {
        if (process != null) slowPreProcessList.remove(process);
    }

    public void addElectricalProcess(IProcess process) {
        if (process != null) electricalProcessList.add(process);
    }

    public void removeElectricalProcess(IProcess process) {
        if (process != null) electricalProcessList.remove(process);
    }

    public void addThermalFastProcess(IProcess process) {
        if (process != null) thermalFastProcessList.add(process);
    }

    public void removeThermalFastProcess(IProcess process) {
        if (process != null) thermalFastProcessList.remove(process);
    }

    public void addThermalSlowProcess(IProcess process) {
        if (process != null) thermalSlowProcessList.add(process);
    }

    public void removeThermalSlowProcess(IProcess process) {
        if (process != null) thermalSlowProcessList.remove(process);
    }

    public void addAllElectricalConnection(Iterable<ElectricalConnection> connection) {
        if (connection != null) {
            for (ElectricalConnection c : connection) {
                addElectricalComponent(c);
            }
        }
    }

    public void removeAllElectricalConnection(Iterable<ElectricalConnection> connection) {
        if (connection != null) {
            for (ElectricalConnection c : connection) {
                removeElectricalComponent(c);
            }
        }
    }

    public void addAllElectricalComponent(Iterable<Component> cList) {
        if (cList != null) {
            for (Component c : cList) {
                addElectricalComponent(c);
            }
        }
    }

    public void removeAllElectricalComponent(Iterable<Component> cList) {
        if (cList != null) {
            for (Component c : cList) {
                removeElectricalComponent(c);
            }
        }
    }

    public void addAllThermalConnection(Iterable<ThermalConnection> connection) {
        if (connection != null) {
            for (ThermalConnection c : connection) {
                addThermalConnection(c);
            }
        }
    }

    public void removeAllThermalConnection(Iterable<ThermalConnection> connection) {
        if (connection != null) {
            for (ThermalConnection c : connection) {
                removeThermalConnection(c);
            }
        }
    }

    public void addAllElectricalLoad(Iterable<ElectricalLoad> load) {
        if (load != null) {
            for (ElectricalLoad l : load) {
                addElectricalLoad(l);
            }
        }
    }

    public void removeAllElectricalLoad(Iterable<ElectricalLoad> load) {
        if (load != null) {
            for (ElectricalLoad l : load) {
                removeElectricalLoad(l);
            }
        }
    }

    public void addAllThermalLoad(Iterable<ThermalLoad> load) {
        if (load != null) {
            for (ThermalLoad c : load) {
                addThermalLoad(c);
            }
        }
    }

    public void removeAllThermalLoad(Iterable<ThermalLoad> load) {
        if (load != null) {
            for (ThermalLoad c : load) {
                removeThermalLoad(c);
            }
        }
    }

    public void addAllSlowProcess(ArrayList<IProcess> process) {
        if (process != null) slowProcessList.addAll(process);
    }

    public void removeAllSlowProcess(ArrayList<IProcess> process) {
        if (process != null) slowProcessList.removeAll(process);
    }

    public void addAllElectricalProcess(ArrayList<IProcess> process) {
        if (process != null) electricalProcessList.addAll(process);
    }

    public void removeAllElectricalProcess(ArrayList<IProcess> process) {
        if (process != null) electricalProcessList.removeAll(process);
    }

    public void addAllThermalFastProcess(ArrayList<IProcess> process) {
        if (process != null) thermalFastProcessList.addAll(process);
    }

    public void removeAllThermalFastProcess(ArrayList<IProcess> process) {
        if (process != null) thermalFastProcessList.removeAll(process);
    }

    public void addAllThermalSlowProcess(ArrayList<IProcess> process) {
        if (process != null) thermalSlowProcessList.addAll(process);
    }

    public void removeAllThermalSlowProcess(ArrayList<IProcess> process) {
        if (process != null) thermalSlowProcessList.removeAll(process);
    }

    // private ArrayList<Double> conectionSerialConductance = new ArrayList<Double>();

    public boolean pleaseCrash = false;

    /**
     * Does tick() step the world's field buses (BusNet, static)? The game's simulator does; a private one (the Machine
     * API's test bench, which may run inside a GameTest) must not, or the world's buses would advance out of turn.
     */
    public boolean tickFieldBuses = true;

    /** One server tick (50 ms). 26.x: called by Eln's ServerTickEvent.Pre listener (1.12: START phase). */
    public void tick() {
        if (pleaseCrash) throw new StackOverflowError();
        long stackStart;

        long startTime = System.nanoTime();
        long e0 = electricalNsStack, tf0 = thermalFastNsStack, ts0 = thermalSlowNsStack;

        // field buses first: last tick's writes become this tick's values (inline: init() and stop() clear the lists)
        if (tickFieldBuses) mods.eln.bus.BusNet.tick();

        for (Object o : slowPreProcessList.toArray()) {
            IProcess process = (IProcess) o;
            process.process(1.0 / 20);
        }

        timeout += callPeriod;

        while (timeout > 0) {
            if (timeout < electricalTimeout && timeout < thermalTimeout) {
                thermalTimeout -= timeout;
                electricalTimeout -= timeout;
                timeout = 0;
                break;
            }

            double dt;

            if (electricalTimeout <= thermalTimeout) {
                dt = electricalTimeout;
                electricalTimeout += electricalPeriod;

                stackStart = System.nanoTime();

                mna.step();
                for (IProcess p : electricalProcessList) {
                    p.process(electricalPeriod);
                }

                electricalNsStack += System.nanoTime() - stackStart;
            } else {
                dt = thermalTimeout;
                thermalTimeout += thermalPeriod;

                stackStart = System.nanoTime();
                // / Utils.print("*");

                if (fastJoined) {
                    fastJoined = false;
                    fastSubsteps = substepsNow("fast", thermalPeriod, thermalFastConnectionList, thermalFastLoadList);
                }
                int n = thermalStep("fast", thermalPeriod, fastSubsteps, thermalFastConnectionList, thermalFastProcessList, thermalFastLoadList);
                if (!fastJoined) fastSubsteps = n;

                thermalFastNsStack += System.nanoTime() - stackStart;
            }
            thermalTimeout -= dt;
            electricalTimeout -= dt;
            timeout -= dt;
        }

        {
            stackStart = System.nanoTime();
            if (slowJoined) {
                slowJoined = false;
                slowSubsteps = substepsNow("slow", THERMAL_SLOW_PERIOD, thermalSlowConnectionList, thermalSlowLoadList);
            }
            int n = thermalStep("slow", THERMAL_SLOW_PERIOD, slowSubsteps, thermalSlowConnectionList, thermalSlowProcessList, thermalSlowLoadList);
            if (!slowJoined) slowSubsteps = n;
            thermalSlowNsStack += System.nanoTime() - stackStart;
        }

        stackStart = System.nanoTime();

        for (Object o : slowProcessList.toArray()) {
            IProcess process = (IProcess) o;
            process.process(0.05);
        }

        if (!destructableSet.isEmpty()) {
            // Failures queued by watchdogs during this tick; run here, where changing the simulation is safe.
            IDestructable[] queued = destructableSet.toArray(new IDestructable[0]);
            destructableSet.clear();
            // One failure per network of connected nodes per tick, the worst: it opens the circuit, and the rest of the
            // network is relieved (FaultNetwork.relieve). A fault through a run of cables burns the weakest one instead
            // of every cable that went over its limit (26.x, Baughn's playtest).
            java.util.Map<NodeBase, java.util.Set<NodeBase>> networkOf = new java.util.HashMap<>();
            java.util.Map<java.util.Set<NodeBase>, IDestructable> worst = new java.util.IdentityHashMap<>();
            java.util.List<IDestructable> run = new java.util.ArrayList<>();
            for (IDestructable d : queued) {
                if (!(d.circuit() instanceof NodeBase node)) {
                    run.add(d);
                    continue;
                }
                java.util.Set<NodeBase> net = networkOf.get(node);
                if (net == null) {
                    net = FaultNetwork.of(node);
                    for (NodeBase n : net) networkOf.put(n, net);
                }
                IDestructable w = worst.get(net);
                if (w == null || d.severity() > w.severity()) {
                    if (w != null) w.cancelFail();
                    worst.put(net, d);
                } else {
                    d.cancelFail();
                }
            }
            for (IDestructable d : run) {
                d.destructImpl();
            }
            for (java.util.Map.Entry<java.util.Set<NodeBase>, IDestructable> e : worst.entrySet()) {
                e.getValue().destructImpl();
                FaultNetwork.relieve(e.getKey());
            }
        }

        slowNsStack += System.nanoTime() - stackStart;
        TickProbe pr = probe;
        if (pr != null) pr.tick(electricalNsStack - e0, thermalFastNsStack - tf0, thermalSlowNsStack - ts0,
            System.nanoTime() - stackStart, System.nanoTime() - startTime);
        avgTickTime += 1.0 / 20 * ((int) (System.nanoTime() - startTime) / 1000);

		/*stackStart = System.nanoTime();
		for (int idx = 0; idx < 100; idx++) {
			ByteArrayOutputStream bos = new ByteArrayOutputStream(8);
			DataOutputStream stream = new DataOutputStream(bos);

			try {
				for (int idx2 = 0; idx2 < 10; idx2++)
					stream.writeInt(idx2+0xAAAAAAAA);
			} catch (IOException e) {
				e.printStackTrace();
			}
			MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();

			for (Object obj : server.getPlayerList().getPlayers()) {
				EntityPlayerMP player = (EntityPlayerMP) obj;
				WorldServer worldServer = (WorldServer) FMLCommonHandler.instance().getMinecraftServerInstance().getWorld(player.dimension);
				PlayerManager playerManager = worldServer.getPlayerChunkMap();
				Utils.sendPacketToClient(bos, player);
			}
			//SPacketCustomPayload packet = new SPacketCustomPayload(Eln.channelName, bos.toByteArray());
			//Eln.eventChannel.sendToAll(new FMLProxyPacket(packet));
		}
		
		Utils.println((System.nanoTime() - stackStart) / 1000);*/

        if (++printTimeCounter == 20) {
            printTimeCounter = 0;
            electricalNsStack /= 20;
            thermalFastNsStack /= 20;
            thermalSlowNsStack /= 20;
            slowNsStack /= 20;

            Utils.println("ticks " + new DecimalFormat("#").format((int) avgTickTime) + " us" + "  E " + electricalNsStack / 1000 + "  TF " + thermalFastNsStack / 1000 + "  TS " + thermalSlowNsStack / 1000 + "  S " + slowNsStack / 1000

                + "    " + mna.getSubSystemCount() + " SS"
                + "    " + electricalProcessList.size() + " EP"
                + "    " + thermalFastLoadList.size() + " TFL"
                + "    " + thermalFastConnectionList.size() + " TFC"
                + "    " + thermalFastProcessList.size() + " TFP"
                + "    " + thermalSlowLoadList.size() + " TSL"
                + "    " + thermalSlowConnectionList.size() + " TSC"
                + "    " + thermalSlowProcessList.size() + " TSP"
                + "    " + slowProcessList.size() + " SP"
            );

            avgTickTime = 0;

            electricalNsStack = 0;
            thermalFastNsStack = 0;
            slowNsStack = 0;
            thermalSlowNsStack = 0;
        }
    }

    public boolean isRegistred(ElectricalLoad load) {
        return mna.isRegistred(load);
    }

    /** /elnlab thermalscan: both thermal lists' stability report (ThermalScan), loads named by namer. */
    public java.util.List<String> thermalScan(java.util.function.Function<ThermalLoad, String> namer) {
        java.util.List<String> out = new java.util.ArrayList<>();
        ThermalScan.scan(out, "fast", thermalPeriod, thermalFastLoadList, thermalFastConnectionList, namer);
        ThermalScan.scan(out, "slow", THERMAL_SLOW_PERIOD, thermalSlowLoadList, thermalSlowConnectionList, namer);
        out.add("substeps per step now: fast " + (fastJoined ? "pending" : fastSubsteps) + ", slow " + (slowJoined ? "pending" : slowSubsteps));
        return out;
    }

    /** The thermal networks as they are now (bug reports): the named loads, each connection of theirs with the load at its
     *  other end, and the substeps taken. */
    public java.util.List<String> thermalDump(java.util.function.Function<ThermalLoad, String> namer) {
        java.util.List<String> out = new java.util.ArrayList<>();
        thermalDump(out, "fast", thermalPeriod, fastSubsteps, thermalFastLoadList, thermalFastConnectionList, namer);
        thermalDump(out, "slow", THERMAL_SLOW_PERIOD, slowSubsteps, thermalSlowLoadList, thermalSlowConnectionList, namer);
        return out;
    }

    private static void thermalDump(java.util.List<String> out, String list, double dt, int substeps, java.util.List<ThermalLoad> loads,
                                    java.util.List<ThermalConnection> cons, java.util.function.Function<ThermalLoad, String> namer) {
        out.add(list + " list: " + dt + " s a step, " + substeps + " substeps; " + loads.size() + " loads and " + cons.size() + " connections on the server");
        java.util.Map<ThermalLoad, Integer> ids = new java.util.IdentityHashMap<>();
        java.util.List<String> links = new java.util.ArrayList<>();
        java.util.List<ThermalLoad> listed = new java.util.ArrayList<>();
        java.util.function.ToIntFunction<ThermalLoad> id = l -> ids.computeIfAbsent(l, x -> {
            listed.add(x);
            return listed.size() - 1;
        });
        for (ThermalLoad l : loads) if (namer.apply(l) != null) id.applyAsInt(l);
        for (ThermalConnection c : cons)
            if (namer.apply(c.L1) != null || namer.apply(c.L2) != null) links.add("link " + id.applyAsInt(c.L1) + " " + id.applyAsInt(c.L2));
        for (int i = 0; i < listed.size(); i++) {
            ThermalLoad l = listed.get(i);
            String name = namer.apply(l);
            out.add("load " + i + " Tc=" + l.Tc + " ambient=" + l.ambient + " C=" + l.C + " Rp=" + l.Rp + " Rs=" + l.Rs + " Pc=" + l.Pc
                + " Prs=" + l.Prs + " Psp=" + l.Psp + "  " + (name == null ? "(outside the area)" : name));
        }
        out.addAll(links);
    }

    /** At most this many substeps per thermal step (a load with a near-zero C would otherwise stall the tick). */
    static final int MAX_THERMAL_SUBSTEPS = 32;

    /** Substeps the next fast and slow thermal steps take (thermalStep's result; usually 1). */
    int fastSubsteps = 1, slowSubsteps = 1;
    /** A load or connection joined the list since its last step: the next step gathers the bound first. */
    private boolean fastJoined = true, slowJoined = true;
    private boolean warnedSubstepCap;

    /**
     * One explicit Euler step of dt for a thermal list, as n equal substeps; returns the n the next step needs (#760).
     * Euler is stable while dt lambda_max(C^-1 L) <= 2. Each load's C is sized for the load alone, so a short voxel
     * cable piece at a junction, or a device load sized for the fast step in the slow list, can pass it. The bound
     * used is the smaller of two valid ones, per edge (max over loads of sum_j g_ij (1/C_i + 1/C_j) + 1/(Rp_i C_i):
     * tight for a light load among stiff ones, connections/3 at EA's minimal C) and Gershgorin (2 sum_j g_ij / C_i +
     * 1/(Rp_i C_i): tight for a stiff load among light ones). It is gathered in the step's own loops for the next step,
     * and by a pass of its own (substepsNow) when a load or connection joined the list, so a new junction never takes an
     * unstable step; a C, Rs or Rp changed in place is followed one step late. Heat conducted by processes (ThermalResistor) is not in it.
     */
    int thermalStep(String list, double dt, int n, Iterable<ThermalConnection> connectionList, Iterable<IProcess> processList, Iterable<ThermalLoad> loadList) {
        if (n > 1) return thermalStepSplit(list, dt, n, connectionList, processList, loadList);
        // Compute heat transferred over each thermal connection:
        for (ThermalConnection c : connectionList) {
            double rs = c.L2.Rs + c.L1.Rs;
            double i = (c.L2.Tc - c.L1.Tc) / rs;   // (as before #760, bit for bit)
            c.L1.PcTemp += i;
            c.L2.PcTemp -= i;

            c.L1.PrsTemp += Math.abs(i);
            c.L2.PrsTemp += Math.abs(i);
            gather(c, 1 / rs);
        }
        if (processList != null) {
            for (IProcess process : processList) {
                process.process(dt);
            }
        }
        double[] r = new double[2];
        for (ThermalLoad load : loadList) {
            if (load.EnergyTemp != 0) { // moveEnergyTo: joules since the last step of this load -> watts over dt
                load.PcTemp += load.EnergyTemp / dt;
                load.PspTemp += Math.abs(load.EnergyTemp) / dt;
                load.EnergyTemp = 0;
            }
            load.PcTemp -= (load.Tc - load.ambient) / load.Rp;

            load.Tc += load.PcTemp * dt / load.C;

            load.Pc = load.PcTemp;
            load.Prs = load.PrsTemp;
            load.Psp = load.PspTemp;
            load.PcTemp = 0;
            load.PrsTemp = 0;
            load.PspTemp = 0;
            boundOf(load, r);
        }
        return substepsFor(list, dt, r);
    }

    /** The substeps a step needs now, by a pass of its own (after a load or connection joined the list). */
    private int substepsNow(String list, double dt, Iterable<ThermalConnection> connectionList, Iterable<ThermalLoad> loadList) {
        for (ThermalConnection c : connectionList) gather(c, 1 / (c.L2.Rs + c.L1.Rs));
        double[] r = new double[2];
        for (ThermalLoad load : loadList) boundOf(load, r);
        return substepsFor(list, dt, r);
    }

    /** A connection of conductance g adds to both ends' bounds: g (1/C_i + 1/C_j) (per edge) and g / C_i (Gershgorin). */
    private static void gather(ThermalConnection c, double g) {
        double a = g / c.L1.C, b = g / c.L2.C;
        c.L1.stepBound += a + b;
        c.L2.stepBound += a + b;
        c.L1.stepGersh += a;
        c.L2.stepGersh += b;
    }

    /** Raises r {per edge, Gershgorin} to this load's bounds (reset for the next step); a NaN never hides the others. */
    private static void boundOf(ThermalLoad load, double[] r) {
        double loss = 1 / (load.Rp * load.C);
        double e = load.stepBound + loss, g = 2 * load.stepGersh + loss;
        load.stepBound = load.stepGersh = 0;
        if (e > r[0]) r[0] = e;
        if (g > r[1]) r[1] = g;
    }

    /** Both bounds hold; the smaller decides (per edge is tight for a light load among stiff ones, Gershgorin for a stiff one among light ones). */
    private int substepsFor(String list, double dt, double[] r) {
        double k = dt * Math.min(r[0], r[1]);
        if (!(k > 2)) return 1;
        int n = (int) Math.min(MAX_THERMAL_SUBSTEPS, Math.ceil(k / 2));
        if (k > 2 * MAX_THERMAL_SUBSTEPS && !warnedSubstepCap) {
            warnedSubstepCap = true;
            mods.eln.Eln.LOG.warn("thermal step (" + list + "): dt * lambda bound " + k + " needs more than " + MAX_THERMAL_SUBSTEPS
                + " substeps; capped (a load with a tiny C or Rp?)");
        }
        return n;
    }

    /**
     * thermalStep as n explicit substeps: the processes run once (their power, and moveEnergyTo's, held over the step,
     * as in a single step); connections and the loss through Rp are recomputed each substep. Pc and Prs are the
     * step's averages. One stiff junction splits its whole list: every load in it then steps more finely.
     */
    private int thermalStepSplit(String list, double dt, int n, Iterable<ThermalConnection> connectionList, Iterable<IProcess> processList, Iterable<ThermalLoad> loadList) {
        if (processList != null) {
            for (IProcess process : processList) {
                process.process(dt);
            }
        }
        for (ThermalLoad load : loadList) {
            if (load.EnergyTemp != 0) {
                load.PcTemp += load.EnergyTemp / dt;
                load.PspTemp += Math.abs(load.EnergyTemp) / dt;
                load.EnergyTemp = 0;
            }
            load.stepSource = load.PcTemp;
            load.stepPc = 0;
        }
        double h = dt / n;
        double[] r = new double[2];
        for (int k = 0; k < n; k++) {
            for (ThermalConnection c : connectionList) {
                double g = 1 / (c.L2.Rs + c.L1.Rs);
                double i = (c.L2.Tc - c.L1.Tc) * g;
                c.L1.PcTemp += i;
                c.L2.PcTemp -= i;
                c.L1.PrsTemp += Math.abs(i) / n;
                c.L2.PrsTemp += Math.abs(i) / n;
                if (k == 0) gather(c, g);
            }
            for (ThermalLoad load : loadList) {
                load.PcTemp -= (load.Tc - load.ambient) / load.Rp;
                load.Tc += load.PcTemp * h / load.C;
                load.stepPc += load.PcTemp / n;
                load.PcTemp = load.stepSource;
            }
        }
        for (ThermalLoad load : loadList) {
            load.Pc = load.stepPc;
            load.Prs = load.PrsTemp;
            load.Psp = load.PspTemp;
            load.PcTemp = 0;
            load.PrsTemp = 0;
            load.PspTemp = 0;
            boundOf(load, r);
        }
        return substepsFor(list, dt, r);
    }
}
