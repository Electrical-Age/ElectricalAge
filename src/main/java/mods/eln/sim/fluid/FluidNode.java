package mods.eln.sim.fluid;

/**
 * A volume in a fluid network (notes/pipes/DESIGN.md section 5): a device's vessel, a lumped piece of pipe, a junction,
 * or a fixed reservoir (the atmosphere, a lake) whose state never changes. Contents: each species' mass (water and air
 * in their own fields, the others in extra: SpeciesRegistry ids from 2) and the internal energy. Heights: z is the node's bottom (m), height its inside height (m); a port's height
 * on a node is a fraction of that (0 bottom, 1 top).
 */
public final class FluidNode {
    public final double volume, z, height;
    public final boolean fixed;
    public double mWater, mAir, energy;
    /** Masses of the other species (kg): extra[i] is species i + 2; null while there are none. */
    public double[] extra;
    /** Heat into the contents this step (W; devices add to it, the network clears it after each step). */
    public double heat;
    /** A piece of pipe: pieces coupled to each other are lumped into one node per run (FluidWorld); resistance is the
     *  piece's own (1/conductance, along its length), so the run's ends get half the run's. */
    public boolean lumpable;
    public double resistance;
    /** Game tick this piece burst (not saved; a run that just burst is venting: its other pieces wait). */
    public long burstTick = Long.MIN_VALUE / 2;
    /**
     * A heat link through its wall, inside the fluid core's implicit step (Network.Node.wallUA): conductance (W/K) to a
     * wall at wallT (K), both set before each step by the device (on the server thread; the solve only reads them); wallJ
     * the heat that passed in over the last step (J, + in), for the device to take from (or give to) its thermal load
     * after the step. A bare vessel's loss to the air is one too, its wall at the local ambient (a tank, DeviceOutlet).
     */
    public double wallUA, wallT, wallJ;
    /**
     * Progress of its network (Baughn 2026-11-10: over a quarter of a second without progress is not workable): the
     * stretch (s) of ticks in a row now, and the longest since loaded, whose step covered under half the tick, and the
     * time (s) the cap on owed time dropped. Kept on the node, so a network rebuilt mid-stall keeps the record; not saved.
     */
    public double stallNow, longestStall, droppedTime;
    /** Its network's count of heavy steps (CoreStep's background steps); on the node, so a rebuild keeps it. */
    public int slowSteps;
    /** Wall heat (J) a step moved that its devices haven't booked yet, when its network's core was replaced (CoreStep
     *  hands a long step's heat out over its ticks): the next core hands it on. */
    public double wallCarry;
    final Flash state = new Flash();

    public FluidNode(double volume, double z, double height, boolean fixed) {
        this.volume = volume;
        this.z = z;
        this.height = height;
        this.fixed = fixed;
        state.T = Water.T_AMBIENT;
    }

    /** A volume of air at ambient pressure and temperature (a new, empty pipe). */
    public static FluidNode air(double volume, double z, double height) {
        FluidNode n = new FluidNode(volume, z, height, false);
        n.fill(0, Water.P_ATM, Water.T_AMBIENT);
        return n;
    }

    /** The atmosphere: air at 1 atm and 20 C, never changing. */
    public static FluidNode atmosphere(double z) {
        return atmosphere(z, Water.T_AMBIENT);
    }

    /** The same at T (K; the local ambient). */
    public static FluidNode atmosphere(double z, double T) {
        FluidNode n = new FluidNode(1e6, z, 1, true);
        n.fill(0, Water.P_ATM, T);
        return n;
    }

    /** A fixed body of liquid water at temperature T (a lake or the well): what it gives is always liquid. */
    public static FluidNode lake(double z, double T) {
        FluidNode n = new FluidNode(1e6, z, 1, true);
        n.mWater = 0.999 * n.volume * Water.RHO_L;   // (a sliver of gas space: its surface)
        n.mAir = 0;
        n.energy = n.energyAt(T);
        n.update();
        return n;
    }

    /** A fixed body of liquid water at ambient temperature open to the air (1 atm on it): a pump's sump. */
    public static FluidNode sump(double z) {
        return sump(z, Water.T_AMBIENT);
    }

    /** The same at T (K; the local ambient), at most just under boiling (it is open to 1 atm). */
    public static FluidNode sump(double z, double T) {
        FluidNode n = new FluidNode(1e6, z, 1, true);
        n.fill(0.9 * n.volume * Water.RHO_L, Water.P_ATM, Math.min(T, Water.TB - 1));   // (fuller would compress the liquid: fill keeps GAS_MIN of gas)
        return n;
    }

    /** Set the contents: liquid water mLiquid (kg), and air to make up the pressure p (Pa) above it, at T (K). */
    public FluidNode fill(double mLiquid, double p, double T) {
        mWater = mLiquid;
        extra = null;
        double vGas = Math.max(volume - mLiquid / Water.RHO_L, Flash.GAS_MIN * volume);
        double pv = mLiquid > 0 ? Math.min(Water.psat(T), p) : 0;
        mWater += mLiquid > 0 ? pv * vGas / (Water.R_V * T) : 0;
        mAir = Math.max(0, p - pv) * vGas / (Water.R_AIR * T);
        energy = energyAt(T);
        update();
        return this;
    }

    public void update() {
        guardFinite();
        if (CoreStep.ON) {
            coreUpdate();
            return;
        }
        state.solve(mWater, mAir, extra, energy, volume, state.T);
    }

    /** Is the fluid core stepping the networks (the switch, CoreStep.ON)? */
    public static boolean coreOn() {
        return CoreStep.ON;
    }

    /** The fluid core's node for this one (CoreStep.ON): its thermodynamics behind every read; and its species' ids (null: water and air). */
    private mods.eln.fluidcore.Network.Node core;
    private int[] coreIds;
    /** A core node of its network's species, for a state taken from the network's core (takeSolved) where core has others. */
    private mods.eln.fluidcore.Network.Node taken;
    /** The one of the two whose state is this node's (level, pressureAt); null: none yet, or not worked out yet (readLater). */
    private mods.eln.fluidcore.Network.Node read;
    /** Its state came from the run it is a piece of (takeShareOf): read is solved on first use, which few pieces see. */
    private boolean readLater;
    /** The energy state was solved for (its masses: state.m), so solved() can tell a write since. */
    private double solvedU = Double.NaN;

    /** The core node, (re)built for the species this one holds, its masses and energy set from this one's (no solve). */
    private mods.eln.fluidcore.Network.Node loadCore() {
        int[] ids = null;
        if (extra != null) {
            int count = 0;
            for (double e : extra) if (e > 0) count++;
            if (count > 0) {
                ids = new int[2 + count];
                ids[0] = SpeciesRegistry.WATER;
                ids[1] = SpeciesRegistry.AIR;
                int j = 2;
                for (int i = 0; i < extra.length; i++) if (extra[i] > 0) ids[j++] = i + 2;
            }
        }
        if (core == null || !java.util.Arrays.equals(ids, coreIds)) {
            mods.eln.fluidcore.Species[] sp = null;
            if (ids != null) {
                sp = new mods.eln.fluidcore.Species[ids.length];
                for (int j = 0; j < ids.length; j++) sp[j] = CoreStep.toCore(SpeciesRegistry.get().byId(ids[j]));
            }
            core = new mods.eln.fluidcore.Network.Node(volume, z, height, fixed, sp);
            coreIds = ids;
        }
        core.m[0] = mWater;
        core.m[1] = mAir;
        for (int j = 2; j < core.m.length; j++) core.m[j] = extra[coreIds[j] - 2];
        core.U = energy;
        return core;
    }

    /** Tests: how many times nodes solved a state of their own, instead of taking the core's or their run's. */
    static long SOLVES;

    private void coreUpdate() {
        SOLVES++;
        loadCore().update();
        show(core, coreIds);
    }

    private void show(mods.eln.fluidcore.Network.Node c, int[] ids) {
        state.fromCore(c, ids, volume);
        solvedU = c.U;
        read = c;
        readLater = false;
    }

    /** The core node its level and port pressures come from, or null before its first update. */
    private mods.eln.fluidcore.Network.Node read() {
        if (readLater) {
            SOLVES++;
            guardFinite();   // (written into since it took its share: as update() would)
            read = loadCore();
            read.update();
            readLater = false;
        }
        return read;
    }

    /** Is its state the one of the contents it holds now (nothing was written into it since it was solved)? */
    private boolean solved() {
        if (energy != solvedU) return false;
        for (int i = Math.max(state.n, speciesBound()) - 1; i >= 0; i--) if (mass(i) != (i < state.n ? state.m[i] : 0)) return false;
        return true;
    }

    /**
     * update(), taking the state from c, this node in its network's core (its species' registry ids; null: water and air),
     * where c holds exactly these contents: c has just been solved for them. Else (a device wrote into it during a
     * background step, a rounding trace was cut) it is solved here.
     */
    void takeSolved(mods.eln.fluidcore.Network.Node c, int[] ids) {
        boolean same = energy == c.U && Double.isFinite(energy);
        for (int i = speciesBound() - 1; i >= 0 && same; i--) {
            int j = ids == null ? (i < 2 ? i : -1) : java.util.Arrays.binarySearch(ids, i);
            same = mass(i) == (j < 0 ? 0 : c.m[j]);
        }
        if (!same) {
            update();
            return;
        }
        c.update();   // (nothing to do, unless its state isn't the one of its contents)
        // (into a core node of this one's own: c goes on to the next step, in the background on another thread. core where
        // the species are the same, so its next solve starts from here)
        boolean own = core != null && java.util.Arrays.equals(ids, coreIds);
        mods.eln.fluidcore.Network.Node to = own ? core : taken;
        if (to == null || to.species() != c.species()) to = new mods.eln.fluidcore.Network.Node(volume, z, height, fixed, c.species());
        if (own) core = to;
        else taken = to;
        to.copyState(c);
        show(to, ids);
    }

    /**
     * Set this one's contents to share of src's, its state included: a piece of a run is at the run's temperature and
     * pressure, with its share of every phase, so it needs no solve of its own (each piece's was a third of the fluids'
     * time on the server thread; board #118). src is solved first if something was written into it since.
     */
    public void takeShareOf(FluidNode src, double share) {
        if (!src.solved()) src.update();
        setShareOf(src, share);
        state.shareOf(src.state, share);
        solvedU = energy;
        read = null;
        readLater = true;
    }

    /** Below this (kg) a negative mass is corrupt, not a rounding trace. */
    static final double NEGATIVE_MASS = -1e-9;

    /** Does it hold what heal puts right? */
    public boolean corrupt() {
        boolean bad = !Double.isFinite(energy) || !(mWater >= NEGATIVE_MASS) || !(mAir >= NEGATIVE_MASS) || !Double.isFinite(mWater) || !Double.isFinite(mAir);
        if (extra != null) for (double e : extra) bad |= !(e >= NEGATIVE_MASS) || !Double.isFinite(e);
        return bad;
    }

    /**
     * Contents no honest step leaves (a non-finite energy or mass, or a mass under NEGATIVE_MASS) put right: every mass
     * at least 0 (non-finite: 0), the energy theirs in equilibrium at T (K). Nothing changes otherwise. No update: the
     * caller does it. True if it healed them.
     */
    public boolean heal(double T) {
        if (!corrupt()) return false;
        mWater = Double.isFinite(mWater) ? Math.max(0, mWater) : 0;
        mAir = Double.isFinite(mAir) ? Math.max(0, mAir) : 0;
        if (extra != null) for (int i = 0; i < extra.length; i++) extra[i] = Double.isFinite(extra[i]) ? Math.max(0, extra[i]) : 0;
        energy = energyAt(T);
        return true;
    }

    /** The mod's log ("eln"), without loading Eln (unit tests run this class bare). */
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("eln");
    /** Nodes guardFinite healed since its last warning, and when that was (System.nanoTime). */
    private static int unwarnedHeals;
    private static long lastHealWarn = Long.MIN_VALUE / 2;

    /**
     * A guard, not a model: contents heal() would put right (a non-finite energy or mass, or a mass under
     * NEGATIVE_MASS), however they got there, healed at its last temperature (20 C if that isn't a sound one), with a
     * warning at most once a minute naming where (asked for only then; null: its height). Unguarded, WaterAir.solve
     * answers a NaN energy with its last temperature less 1 K, so the node cooled 1 K per update to the EOS floor
     * (120 K) and every step of its network failed. CoreStep checks the core's own results first and writes a failing
     * step out (CoreStep.failed) rather than heal it. True if it healed the node (no update: the caller does it;
     * update() itself runs this first).
     */
    public boolean guardFinite(java.util.function.Supplier<Object> where) {
        double u = energy, last = state.T, t = last > mods.eln.fluidcore.WaterAir.T_MIN && last < mods.eln.fluidcore.WaterAir.T_MAX ? last : Water.T_AMBIENT;
        if (!heal(t)) return false;
        long now = System.nanoTime();
        synchronized (FluidNode.class) {
            unwarnedHeals++;
            if (now - lastHealWarn < 60_000_000_000L) return true;
            Object at = where == null ? null : where.get();
            LOG.warn("Electrical Age: a fluid node {} held {} J (a non-finite energy or mass, or a negative mass): reset to its contents at {} K ({} so healed since the last warning)",
                at != null ? "at " + at : "at height " + z, u, String.format(java.util.Locale.ROOT, "%.1f", t), unwarnedHeals);
            unwarnedHeals = 0;
            lastHealWarn = now;
        }
        return true;
    }

    /** guardFinite(null): where unknown. */
    public boolean guardFinite() {
        return guardFinite(null);
    }

    /** Mass of species id (kg), both phases. */
    public double mass(int id) {
        if (id == SpeciesRegistry.WATER) return mWater;
        if (id == SpeciesRegistry.AIR) return mAir;
        return extra != null && id - 2 < extra.length ? extra[id - 2] : 0;
    }

    /** Add m kg of species id (no energy: the caller books it). */
    public void addMass(int id, double m) {
        if (id == SpeciesRegistry.WATER) mWater += m;
        else if (id == SpeciesRegistry.AIR) mAir += m;
        else {
            if (m == 0 && (extra == null || id - 2 >= extra.length)) return;
            if (extra == null) extra = new double[Math.max(id - 1, SpeciesRegistry.get().size() - 2)];
            else if (id - 2 >= extra.length) extra = java.util.Arrays.copyOf(extra, Math.max(id - 1, SpeciesRegistry.get().size() - 2));
            extra[id - 2] += m;
        }
    }

    /** Ids past water and air it may hold (extra's length + 2), for loops over all its species. */
    public int speciesBound() {
        return extra == null ? 2 : extra.length + 2;
    }

    /** Liquid mass of species id (kg). */
    public double liquid(int id) {
        return state.liquid(id);
    }

    /** Vapour (or gas) mass of species id (kg). */
    public double vapour(int id) {
        return state.vapour(id);
    }

    /** The liquid layer species id is in (0 the bottom), or -1 if it has no liquid here. */
    public int layerOf(int id) {
        if (state.liquid(id) <= 0) return -1;
        for (int l = 0; l < state.layers; l++) if (state.inLayer(id, l)) return l;
        return -1;
    }

    /** How many liquid layers it holds (one per miscibility group with liquid), and the top of layer l (share of its volume). */
    public int layers() {
        return state.layers;
    }

    public double layerTop(int l) {
        return state.layerTop[l];
    }

    /** Volume of all its liquid (m^3). */
    public double liquidVolume() {
        return state.vLiquid;
    }

    /**
     * Specific enthalpy of water vapour at T (J/kg) as this node's thermodynamics has it: with the fluid core on, at the
     * node's vapour pressure (its vapour is not ideal); else Water's. What a device books for steam it takes or puts.
     */
    public double hVapour(double T) {
        if (CoreStep.ON) return mods.eln.fluidcore.WaterAir.hVapour(T, Math.max(state.pVapour, 1));
        return Water.hVapour(T);
    }

    /** The internal energy (J) its contents would have at T, in equilibrium. */
    public double energyAt(double T) {
        if (CoreStep.ON) return loadCore().energyAt(T);
        return Flash.energyAt(mWater, mAir, extra, volume, T);
    }

    /** Add share of src's contents (masses and energy) to this one (lumping pieces of a run; no update). */
    public void addShareOf(FluidNode src, double share) {
        mWater += src.mWater * share;
        mAir += src.mAir * share;
        energy += src.energy * share;
        if (src.extra != null) for (int i = 0; i < src.extra.length; i++) if (src.extra[i] != 0) addMass(i + 2, src.extra[i] * share);
    }

    /** Set this one's contents to share of src's (writing a lumped run back to its pieces; no update). */
    public void setShareOf(FluidNode src, double share) {
        mWater = src.mWater * share;
        mAir = src.mAir * share;
        energy = src.energy * share;
        double[] from = src.extra;   // (src may be this node: read before replacing)
        if (from == null) extra = null;
        else {
            double[] to = new double[from.length];
            for (int i = 0; i < to.length; i++) to[i] = from[i] * share;
            extra = to;
        }
    }

    public double T() {
        return state.T;
    }

    public double P() {
        return state.P;
    }

    /** The water vapour's partial pressure (Pa). */
    public double pVapour() {
        return state.pVapour;
    }

    /** Liquid water (kg). */
    public double mLiquid() {
        return state.mLiquid;
    }

    /** Water vapour (kg). */
    public double mVapour() {
        return state.mVapour;
    }

    /** The top of all its liquid, as a fraction of its height. */
    public double level() {
        if (CoreStep.ON && read() != null) return read.level();
        return state.level(volume);
    }

    public double mass() {
        double m = mWater + mAir;
        if (extra != null) for (double e : extra) m += e;
        return m;
    }

    /** Pressure at a port at height fraction f: the gas pressure plus the liquid layers' columns above the port. */
    public double pressureAt(double f) {
        if (CoreStep.ON && read() != null) return read.portP(f);
        if (state.layers <= 1) {
            double depth = Math.max(0, level() - f) * height;
            return state.P + (state.layers == 1 ? state.layerRho[0] : Water.RHO_L) * FluidNetwork.G * depth;
        }
        double p = state.P, bottom = 0;
        for (int l = 0; l < state.layers; l++) {
            double top = state.layerTop[l];
            if (top > f) p += state.layerRho[l] * FluidNetwork.G * (top - Math.max(f, bottom)) * height;
            bottom = top;
        }
        return p;
    }

    /**
     * The mean pressure over an opening span tall (a share of its height) centred at f: what pushes through a pipe's open
     * end, wet as far as the liquid reaches up it. span 0: pressureAt(f).
     */
    public double pressureOver(double f, double span) {
        if (span <= 0) return pressureAt(f);
        double lo = Math.max(0, f - span / 2), hi = Math.min(1, f + span / 2);
        if (hi <= lo) return pressureAt(f);
        if (state.layers <= 1 && !(CoreStep.ON && read() != null)) {
            double rho = state.layers == 1 ? state.layerRho[0] : Water.RHO_L, L = level();
            double mean;   // (the mean depth under the level over lo..hi, in shares of the height)
            if (L <= lo) mean = 0;
            else if (L >= hi) mean = L - (lo + hi) / 2;
            else mean = (L - lo) * (L - lo) / (2 * (hi - lo));
            return state.P + rho * FluidNetwork.G * mean * height;
        }
        double sum = 0;
        for (int i = 0; i < 8; i++) sum += pressureAt(lo + (hi - lo) * (i + 0.5) / 8);
        return sum / 8;
    }

    /** Split off a fraction of this node's contents into a new node of volume fraction*volume (for a run being cut). */
    public FluidNode splitOff(double fraction, double z, double height) {
        FluidNode n = new FluidNode(volume * fraction, z, height, false);
        n.setShareOf(this, fraction);
        n.state.T = state.T;
        n.update();
        return n;
    }
}
