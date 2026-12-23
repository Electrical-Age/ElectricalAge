package mods.eln.sim.mna;

import mods.eln.fluidcore.Sparse;
import mods.eln.sim.mna.component.Capacitor;
import mods.eln.sim.mna.component.DelayInterSystem2;
import mods.eln.sim.mna.component.InterSystem;
import mods.eln.sim.mna.component.Line;
import mods.eln.sim.mna.component.PowerSource;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.mna.component.Transformer;
import mods.eln.sim.mna.component.VoltageSource;
import mods.eln.sim.mna.misc.DroopLaw;
import mods.eln.sim.mna.process.BuckConverterProcess;
import mods.eln.sim.mna.process.PowerSourceBipole;
import mods.eln.sim.mna.state.State;
import mods.eln.sim.mna.state.VoltageState;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Spec-first (red -> green) MNA audit tests corresponding to M1-M8 of the 2026-12-21 Lean spec audit
 * (board #102, MnaSpec/PortLaws.lean & MnaSpec/Woodbury.lean).
 * <p>
 * Each distinct sub-bug has its own atomic test method so none is masked by an earlier assertion.
 * When {@code FLUIDCORE_VECTORS} is set in the environment, also appends hex-encoded {@code M} vectors
 * for {@code lake exe speccheck --suite=M}.
 */
@Tag("spec-vectors")
public class MnaSpecAuditTest {

    private static String hex(double v) {
        return String.format("%016x", Double.doubleToRawLongBits(v));
    }

    private static SubSystem.Th th(double u, double r) {
        SubSystem.Th t = new SubSystem.Th();
        t.U = u;
        t.R = r;
        return t;
    }

    private static void emit(String line) {
        String path = System.getenv("FLUIDCORE_VECTORS");
        if (path == null || path.isEmpty()) return;
        try {
            Files.writeString(Path.of(path), line + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /** M1: SubSystem.getTh must probe read-only and never clobber voltageSource.u back to stale d.state. */
    @Test
    void m1_getThDoesNotClobberVoltageSourceToStaleState() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState a = new VoltageState();
        root.addState(a);
        VoltageSource vs = new VoltageSource("vs", a, null).setU(10.0);
        root.addComponent(vs);
        root.addComponent(new Resistor(a, null).setR(10.0));
        root.step();
        assertEquals(10.0, a.state, 1e-12);

        vs.setU(24.0);
        SubSystem sub = a.getSubSystem();
        SubSystem.Th res = sub.getTh(a, vs);

        double invDiag = sub.inverseAt(vs.getCurrentState().getId(), vs.getCurrentState().getId());
        double iProbe = sub.solve(vs.getCurrentState());
        emit("M getth m1_probe " + hex(vs.getU()) + " " + hex(iProbe) + " " + hex(invDiag)
            + " " + hex(res.U) + " " + hex(res.R));

        assertEquals(0.0, res.U, 1e-12);
        assertEquals(10.0, res.R, 1e-12);
        assertEquals(24.0, vs.getU(), 1e-12,
            "M1: SubSystem.getTh clobbered voltageSource.u back to stale a.state (10 V)");
    }

    /** M2: DelayInterSystem2 must compute Rth/Uth accurately on HV buses (no 10 V/5 V two-solve cancellation). */
    @Test
    void m2_delayInterSystem2AccurateOnHvBusWithoutTwoSolveCancellation() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState srcNode = new VoltageState();
        VoltageState portNode = new VoltageState();
        VoltageState otherNode = new VoltageState();
        root.addState(srcNode);
        root.addState(portNode);
        root.addState(otherNode);

        double hv = 1e11;
        double rExact = 3.0;
        root.addComponent(new VoltageSource("hv", srcNode, null).setU(hv));
        root.addComponent(new Resistor(srcNode, portNode).setR(rExact));

        DelayInterSystem2 da = new DelayInterSystem2();
        da.connectTo(portNode, null);
        root.addComponent(da);

        DelayInterSystem2 db = new DelayInterSystem2();
        db.connectTo(otherNode, null);
        root.addComponent(db);
        root.addComponent(new Resistor(otherNode, null).setR(10.0));

        root.addProcess(new DelayInterSystem2.ThevnaCalculator(da, db));
        root.step();

        SubSystem subA = da.getSubSystem();
        double invDiag = subA.inverseAt(da.getCurrentState().getId(), da.getCurrentState().getId());
        double iProbe = subA.solve(da.getCurrentState());
        emit("M getth m2_delay_hv " + hex(da.getU()) + " " + hex(iProbe) + " " + hex(invDiag)
            + " " + hex(da.Uth) + " " + hex(da.Rth));

        assertEquals(rExact, da.Rth, 1e-10,
            "M2: DelayInterSystem2 Rth lost precision to 10 V/5 V two-solve cancellation");
        assertEquals(hv, da.Uth, 1e-1,
            "M2: DelayInterSystem2 Uth corrupted by inaccurate two-solve Rth");
    }

    /** M3a: Transformer.setRatio must dirty its SubSystem so the new turns ratio takes effect on the next step. */
    @Test
    void m3a_transformerSetRatioDirtiesSubSystem() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState src = new VoltageState(), a = new VoltageState(), b = new VoltageState();
        root.addState(src);
        root.addState(a);
        root.addState(b);
        root.addComponent(new VoltageSource("v", src, null).setU(10.0));
        root.addComponent(new Resistor(src, a).setR(1.0));
        Transformer tr = new Transformer(a, b);
        tr.setRatio(2.0);
        root.addComponent(tr);
        root.addComponent(new Resistor(b, null).setR(10.0));
        root.step();
        assertEquals(2.0 * a.state, b.state, 1e-9, "precondition: initial ratio 2.0");

        tr.setRatio(4.0);
        root.step();
        assertEquals(4.0 * a.state, b.state, 1e-9,
            "M3a: Transformer.setRatio(4.0) did not dirty SubSystem; ratio stayed stale at 2.0");
    }

    /** M3b: Transformer must stamp a symmetric matrix (unlocking Woodbury U^T A0^-1 = W^T) and stay nonsingular at r = -1, 0. */
    @Test
    void m3b_transformerSymmetricStampNonsingularAtNegOneAndZero() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState src = new VoltageState(), a = new VoltageState(), b = new VoltageState();
        root.addState(src);
        root.addState(a);
        root.addState(b);
        root.addComponent(new VoltageSource("v", src, null).setU(10.0));
        root.addComponent(new Resistor(src, a).setR(1.0));
        Transformer tr = new Transformer(a, b);
        tr.setRatio(2.0);
        root.addComponent(tr);
        Resistor load = new Resistor(b, null).setR(10.0);
        root.addComponent(load);
        root.step();

        SubSystem sub = a.getSubSystem();
        double[][] a0 = sub.A.dense();
        double maxAsym = 0.0;
        for (int i = 0; i < sub.stateCount; i++) {
            for (int j = i + 1; j < sub.stateCount; j++) {
                maxAsym = Math.max(maxAsym, Math.abs(a0[i][j] - a0[j][i]));
            }
        }
        load.setR(20.0);
        root.step();
        if (sub.rank > 0) {
            emitWoodburyVector("symwoodbury", "m3_transformer_sym", a0, sub, a.getId(), sub.stateCount - 1);
        }

        // ratio = -1 must be nonsingular
        RootSystem rootNeg = new RootSystem(0.05, 1);
        VoltageState s2 = new VoltageState(), a2 = new VoltageState(), b2 = new VoltageState();
        rootNeg.addState(s2);
        rootNeg.addState(a2);
        rootNeg.addState(b2);
        rootNeg.addComponent(new VoltageSource("v", s2, null).setU(10.0));
        rootNeg.addComponent(new Resistor(s2, a2).setR(1.0));
        Transformer trNeg = new Transformer(a2, b2);
        trNeg.setRatio(-1.0);
        rootNeg.addComponent(trNeg);
        rootNeg.addComponent(new Resistor(b2, null).setR(10.0));
        rootNeg.step();

        // ratio = 0 must be nonsingular
        RootSystem rootZero = new RootSystem(0.05, 1);
        VoltageState s3 = new VoltageState(), a3 = new VoltageState(), b3 = new VoltageState();
        rootZero.addState(s3);
        rootZero.addState(a3);
        rootZero.addState(b3);
        rootZero.addComponent(new VoltageSource("v", s3, null).setU(10.0));
        rootZero.addComponent(new Resistor(s3, a3).setR(1.0));
        Transformer trZero = new Transformer(a3, b3);
        trZero.setRatio(0.0);
        rootZero.addComponent(trZero);
        rootZero.addComponent(new Resistor(b3, null).setR(10.0));
        rootZero.step();

        assertEquals(0.0, maxAsym, 1e-12,
            "M3b: Transformer stamps an asymmetric SubSystem matrix (max |A[i][j]-A[j][i]| = " + maxAsym + ")");
        assertFalse(a2.getSubSystem().singularMatrix,
            "M3b: Transformer at ratio = -1 produced a singular matrix");
        assertEquals(-a2.state, b2.state, 1e-9);
        assertFalse(a3.getSubSystem().singularMatrix,
            "M3b: Transformer at ratio = 0 produced a singular matrix (-1/0)");
        assertEquals(10.0, a3.state, 1e-9);
        assertEquals(0.0, b3.state, 1e-9);
    }

    /** M4: PowerSource and PowerSourceBipole must float at Uth (zero current) when P = 0 and Uth < 0. */
    @Test
    void m4_powerSourceAndBipoleFloatAtZeroPowerWithNegativeUth() {
        RootSystem r1 = new RootSystem(0.05, 1);
        VoltageState bus = new VoltageState(), pin = new VoltageState();
        r1.addState(bus);
        r1.addState(pin);
        r1.addComponent(new VoltageSource("neg", bus, null).setU(-12.0));
        r1.addComponent(new Resistor(bus, pin).setR(2.0));
        PowerSource ps = new PowerSource("ps", pin);
        ps.setP(0.0);
        ps.setUmax(50.0);
        ps.setImax(10.0);
        r1.addComponent(ps);
        r1.step();

        emit("M powersource m4_zero_neg " + hex(-12.0) + " " + hex(2.0) + " " + hex(0.0)
            + " " + hex(50.0) + " " + hex(10.0) + " " + hex(ps.getU()));

        RootSystem r2 = new RootSystem(0.05, 1);
        VoltageState busA = new VoltageState(), aPin = new VoltageState(), bPin = new VoltageState();
        r2.addState(busA);
        r2.addState(aPin);
        r2.addState(bPin);
        r2.addComponent(new VoltageSource("negA", busA, null).setU(-12.0));
        r2.addComponent(new Resistor(busA, aPin).setR(2.0));
        r2.addComponent(new Resistor(bPin, null).setR(2.0));
        VoltageSource aSrc = new VoltageSource("aSrc", aPin, null);
        VoltageSource bSrc = new VoltageSource("bSrc", bPin, null);
        r2.addComponent(aSrc);
        r2.addComponent(bSrc);
        PowerSourceBipole psb = new PowerSourceBipole(aSrc, bSrc);
        psb.setP(0.0);
        psb.setUmax(50.0);
        psb.setImax(10.0);
        r2.addProcess(psb);
        r2.step();

        emit("M powerbipole m4_bipole_zero_neg " + hex(-12.0) + " " + hex(2.0) + " " + hex(0.0) + " " + hex(2.0)
            + " " + hex(0.0) + " " + hex(50.0) + " " + hex(10.0) + " " + hex(aSrc.getU()) + " " + hex(bSrc.getU()));

        assertEquals(-12.0, ps.getU(), 1e-12,
            "M4: PowerSource at P = 0 shorted negative Uth = -12 V bus to 0 V instead of floating");
        assertEquals(-12.0, aSrc.getU(), 1e-12,
            "M4: PowerSourceBipole at P = 0 did not float aSrc at -12 V");
        assertEquals(0.0, bSrc.getU(), 1e-12,
            "M4: PowerSourceBipole at P = 0 did not float bSrc at 0 V");
    }

    /** M5a: BuckConverterProcess limit loop must avoid limitRatio cancellation and recompute (u, v) after final n. */
    @Test
    void m5a_buckConverterLimitLoopRecomputesUVAndAvoidsCancellation() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState inSrcNode = new VoltageState(), inPos = new VoltageState(), inNeg = new VoltageState();
        VoltageState outPos = new VoltageState(), outNeg = new VoltageState();
        root.addState(inSrcNode);
        root.addState(inPos);
        root.addState(inNeg);
        root.addState(outPos);
        root.addState(outNeg);

        double aU = 1e4, aR = 0.02, bU = 0.0, bR = 1e4, outMax = 0.01;
        root.addComponent(new VoltageSource("inBus", inSrcNode, null).setU(aU));
        root.addComponent(new Resistor(inSrcNode, inPos).setR(aR * 0.5));
        root.addComponent(new Resistor(inNeg, null).setR(aR * 0.5));
        root.addComponent(new Resistor(outPos, null).setR(bR * 0.5));
        root.addComponent(new Resistor(outNeg, null).setR(bR * 0.5));

        VoltageSource ipS = new VoltageSource("ip", inPos, null);
        VoltageSource inS = new VoltageSource("in", inNeg, null);
        VoltageSource opS = new VoltageSource("op", outPos, null);
        VoltageSource onS = new VoltageSource("on", outNeg, null);
        root.addComponent(ipS);
        root.addComponent(inS);
        root.addComponent(opS);
        root.addComponent(onS);

        BuckConverterProcess buck = new BuckConverterProcess(ipS, inS, opS, onS);
        buck.setRatio(1.0);
        buck.setEfficiency(1.0);
        buck.setOutputLimit(outMax);
        root.addProcess(buck);
        root.step();

        emit("M buck m5_limit_cancel " + hex(aU) + " " + hex(aR) + " " + hex(bU) + " " + hex(bR)
            + " " + hex(1.0) + " " + hex(1.0) + " " + hex(outMax) + " " + hex(Double.POSITIVE_INFINITY)
            + " " + (buck.isFlowing() ? "1" : "0") + " " + hex(buck.getInputU()) + " " + hex(buck.getOutputU())
            + " " + hex(buck.getRatioUsed()));

        assertEquals(buck.getRatioUsed() * buck.getInputU(), buck.getOutputU(), 1e-6,
            "M5a: BuckConverterProcess exited k == 5 with stale (u, v): uOut != ratioUsed * uIn");
        assertTrue(buck.getOutputU() <= outMax * (1 + 1e-6),
            "M5a: BuckConverterProcess output " + buck.getOutputU() + " V exceeded outMax " + outMax + " V");
    }

    /** M5b: BuckConverterProcess.setEfficiency must guard NaN (matching setRatio). */
    @Test
    void m5b_buckConverterGuardsNaNEfficiency() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState inSrcNode = new VoltageState(), inPos = new VoltageState(), inNeg = new VoltageState();
        VoltageState outPos = new VoltageState(), outNeg = new VoltageState();
        root.addState(inSrcNode);
        root.addState(inPos);
        root.addState(inNeg);
        root.addState(outPos);
        root.addState(outNeg);

        root.addComponent(new VoltageSource("inBus", inSrcNode, null).setU(48.0));
        root.addComponent(new Resistor(inSrcNode, inPos).setR(0.5));
        root.addComponent(new Resistor(inNeg, null).setR(0.5));
        root.addComponent(new Resistor(outPos, null).setR(5.0));
        root.addComponent(new Resistor(outNeg, null).setR(5.0));

        VoltageSource ipS = new VoltageSource("ip", inPos, null);
        VoltageSource inS = new VoltageSource("in", inNeg, null);
        VoltageSource opS = new VoltageSource("op", outPos, null);
        VoltageSource onS = new VoltageSource("on", outNeg, null);
        root.addComponent(ipS);
        root.addComponent(inS);
        root.addComponent(opS);
        root.addComponent(onS);

        BuckConverterProcess buck = new BuckConverterProcess(ipS, inS, opS, onS);
        buck.setRatio(0.5);
        buck.setEfficiency(0.9);
        buck.setEfficiency(Double.NaN);
        root.addProcess(buck);
        root.step();

        assertTrue(buck.isFlowing() && Double.isFinite(buck.getOutputU()),
            "M5b: BuckConverterProcess.setEfficiency(NaN) poisoned efficiency (flowing=" + buck.isFlowing() + ")");
    }

    /** M5c: the input power limit holds on a nearly shorted output too, where it needs a ratio far below 1e-4. */
    @Test
    void m5c_powerLimitHoldsOnANearShort() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState bus = new VoltageState(), in = new VoltageState(), out = new VoltageState(), n1 = new VoltageState(), n2 = new VoltageState();
        for (VoltageState s : new VoltageState[]{bus, in, out, n1, n2}) root.addState(s);
        root.addComponent(new VoltageSource("bus", bus, null).setU(7221));
        root.addComponent(new Resistor(bus, in).setR(122));
        root.addComponent(new Resistor(n1, null).setR(1e-3));
        root.addComponent(new Resistor(out, null).setR(8e-4));
        root.addComponent(new Resistor(n2, null).setR(8e-4));
        VoltageSource[] src = {new VoltageSource("ip", in, null), new VoltageSource("in", n1, null),
            new VoltageSource("op", out, null), new VoltageSource("on", n2, null)};
        for (VoltageSource v : src) root.addComponent(v);
        BuckConverterProcess buck = new BuckConverterProcess(src[0], src[1], src[2], src[3]);
        buck.setRatio(1);
        buck.setPowerLimit(4.7);
        root.addProcess(buck);
        root.step();
        assertTrue(buck.isFlowing() && buck.isPowerLimited(), "limited");
        assertEquals(4.7, buck.getInputP(), 1e-3, "input power at its limit");
    }

    /** M6a: DroopLaw.terminalU must guard Rth == 0 without returning NaN. */
    @Test
    void m6a_droopLawGuardsZeroRth() {
        double uZeroR = DroopLaw.terminalU(th(12.0, 0.0), 24.0, 10.0);
        emit("M droop m6_zero_r " + hex(12.0) + " " + hex(0.0) + " " + hex(24.0) + " " + hex(10.0) + " 0 " + hex(uZeroR));

        assertTrue(Double.isFinite(uZeroR),
            "M6a: DroopLaw.terminalU returned non-finite " + uZeroR + " at Rth = 0");
        assertEquals(12.0, uZeroR, 1e-12,
            "M6a: DroopLaw.terminalU at Rth = 0 should return stiff bus voltage Uth = 12 V");
    }

    /** M6b: DroopLaw.terminalU must avoid catastrophic quadratic cancellation when k * Rth >> E (below isHighImpedance). */
    @Test
    void m6b_droopLawAvoidsQuadraticCancellation() {
        double uCancel = DroopLaw.terminalU(th(0.0, 5e7), 12.0, 1e10);
        double uNorm = DroopLaw.terminalU(th(220.0, 0.5), 230.0, 50.0);
        emit("M droop m6_cancel " + hex(0.0) + " " + hex(5e7) + " " + hex(12.0) + " " + hex(1e10) + " 0 " + hex(uCancel));
        emit("M droop m6_normal " + hex(220.0) + " " + hex(0.5) + " " + hex(230.0) + " " + hex(50.0) + " 0 " + hex(uNorm));

        assertEquals(12.0, uCancel, 1e-9,
            "M6b: DroopLaw.terminalU suffered catastrophic cancellation (got " + uCancel + ", expected ~12.0)");
    }

    /** M7a: Line.simProcessFlush must not produce (+Inf) * 0.0 = NaN when a resistor has R = +Inf. */
    @Test
    void m7a_lineFlushHandlesInfiniteResistor() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState a = new VoltageState(), mid = new VoltageState(), b = new VoltageState();
        a.state = 10.0;
        b.state = 0.0;

        Resistor r1 = new Resistor(a, mid).setR(Double.POSITIVE_INFINITY);
        Resistor r2 = new Resistor(mid, b).setR(10.0);
        LinkedList<Resistor> rs = new LinkedList<>();
        rs.add(r1);
        rs.add(r2);
        LinkedList<State> ss = new LinkedList<>();
        ss.add(mid);

        Line.newLine(root, rs, ss);
        Line line = (Line) r1.abstractedBy;
        line.simProcessFlush();

        assertTrue(Double.isFinite(mid.state),
            "M7a: Line.simProcessFlush produced NaN from (+Inf) * 0.0");
    }

    /** M7b: a Line flushes its inner voltages once a step, and leaves its SubSystem and the root when that breaks. */
    @Test
    void m7b_lineIsRegisteredOnceAndLeavesItsSubSystem() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState a = new VoltageState(), mid = new VoltageState(), b = new VoltageState();
        Resistor r1 = new Resistor(a, mid).setR(1.0);
        Resistor r2 = new Resistor(mid, b).setR(1.0);
        LinkedList<Resistor> rs = new LinkedList<>();
        rs.add(r1);
        rs.add(r2);
        LinkedList<State> ss = new LinkedList<>();
        ss.add(mid);

        Line.newLine(root, rs, ss);
        Line line = (Line) r1.abstractedBy;
        SubSystem sub = new SubSystem(root, 0.05);
        root.systems.add(sub);
        sub.addComponent(line);
        assertEquals(1, root.processF.stream().filter(p -> p == line).count(), "M7b: Line flushes once a step");
        assertSame(sub, line.getSubSystem());

        root.breakSystems(sub);
        assertFalse(root.processF.contains(line), "M7b: a broken Line still flushes");
        assertNull(line.getSubSystem(), "M7b: Line.quitSubSystem left its SubSystem set");
    }

    /** M8a: InterSystem with a grounded (null) pin must not claim canBeReplacedByInterSystem(). */
    @Test
    void m8a_groundedInterSystemCannotBeReplaced() {
        InterSystem grounded = new InterSystem();
        grounded.connectTo(new VoltageState(), null);
        assertFalse(grounded.canBeReplacedByInterSystem(),
            "M8a: InterSystem with a null (ground) pin must return canBeReplacedByInterSystem() == false");
    }

    /** M8b: Capacitor.getCurrent() must not be zeroed by a post-flush solve()/getTh() call. */
    @Test
    void m8b_capacitorCurrentSurvivesPostFlushGetTh() {
        RootSystem rCap = new RootSystem(0.05, 1);
        VoltageState s = new VoltageState(), n = new VoltageState();
        rCap.addState(s);
        rCap.addState(n);
        VoltageSource vs = new VoltageSource("v", s, null).setU(10.0);
        rCap.addComponent(vs);
        rCap.addComponent(new Resistor(s, n).setR(1.0));
        Capacitor cap = new Capacitor(n, null);
        cap.setC(1.0);
        rCap.addComponent(cap);
        rCap.step();

        double iBefore = cap.getCurrent();
        assertTrue(iBefore > 1.0, "precondition: capacitor is charging (~9.52 A)");
        s.getSubSystem().getTh(s, vs);
        double iAfter = cap.getCurrent();

        assertEquals(iBefore, iAfter, 1e-12,
            "M8b: Capacitor.getCurrent() dropped from " + iBefore + " to " + iAfter + " after post-flush getTh()");
    }

    /** M8c: RootSystem BFS must not cut an internal InterSystem chord past maxSubSystemSize into a self-coupled abstraction. */
    @Test
    void m8c_rootSystemBfsDoesNotCutInternalInterSystemChord() {
        RootSystem rBfs = new RootSystem(0.05, 1);
        int count = RootSystem.maxSubSystemSize + 10;
        VoltageState[] nodes = new VoltageState[count];
        for (int i = 0; i < count; i++) {
            nodes[i] = new VoltageState();
            rBfs.addState(nodes[i]);
        }
        rBfs.addComponent(new VoltageSource("v", nodes[0], null).setU(10.0));
        rBfs.addComponent(new Resistor(nodes[count - 1], null).setR(10.0));
        // Normal resistors span all nodes into one SubSystem regardless of BFS start node;
        // parallel InterSystem chords guarantee at least one chord is visited after size > maxSubSystemSize.
        InterSystem[] chords = new InterSystem[count - 1];
        for (int i = 0; i < count - 1; i++) {
            rBfs.addComponent(new Resistor(nodes[i], nodes[i + 1]).setR(1.0));
            chords[i] = new InterSystem();
            chords[i].connectTo(nodes[i], nodes[i + 1]);
            chords[i].setR(2.0);
            rBfs.addComponent(chords[i]);
        }
        rBfs.step();

        SubSystem expected = nodes[0].getSubSystem();
        for (int i = 0; i < count; i++) {
            assertSame(expected, nodes[i].getSubSystem(),
                "precondition: all nodes span a single SubSystem");
        }
        int cutChords = 0;
        for (InterSystem ch : chords) {
            if (ch.isAbstracted()) cutChords++;
        }
        assertEquals(0, cutChords,
            "M8c: RootSystem BFS cut " + cutChords + " internal InterSystem chord(s) past maxSubSystemSize into self-coupled abstractions");
        assertFalse(expected.interSystemConnectivity.contains(expected),
            "M8c: SubSystem is self-coupled in interSystemConnectivity");
    }

    /** M8d: a cable node between a resistor and a diode isn't folded into a Line: the SubSystem has to switch the diode. */
    @Test
    void m8d_aDiodeIsNotSwallowedByALine() {
        RootSystem root = new RootSystem(0.05, 1);
        mods.eln.sim.mna.state.VoltageStateLineReady mid = new mods.eln.sim.mna.state.VoltageStateLineReady();
        mid.setCanBeSimplifiedByLine(true);
        VoltageState src = new VoltageState(), out = new VoltageState();
        root.addState(src);
        root.addState(mid);
        root.addState(out);
        VoltageSource v = new VoltageSource("v", src, null).setU(10);
        root.addComponent(v);
        root.addComponent(new Resistor(src, mid).setR(1));
        mods.eln.sim.mna.component.ResistorSwitch d = new mods.eln.sim.mna.component.ResistorSwitch("d", mid, out);
        d.setR(1);
        d.setState(true);
        d.setDiode(true);
        root.addComponent(d);
        root.addComponent(new Resistor(out, null).setR(8));
        root.step();
        assertFalse(d.isAbstracted(), "M8d: the diode went into a Line");
        assertEquals(8, out.state, 1e-9);
        v.setU(-10);
        root.step();
        assertEquals(0, out.state, 1e-6, "M8d: the diode conducted backwards for a step");
    }

    /** M6c: a source refuses a NaN or infinite voltage, which would make its whole SubSystem NaN. */
    @Test
    void m6c_voltageSourceRefusesNonFinite() {
        VoltageSource v = new VoltageSource("v").setU(12);
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
            assertEquals(12, v.setU(bad).getU(), 0);
    }

    /** Woodbury low-rank vector tap (passes on symmetric SubSystem; also exercises --control with Skew). */
    @Test
    void woodburyLowRankVectorsMatchLeanSpec() {
        RootSystem root = new RootSystem(0.05, 1);
        VoltageState a = new VoltageState(), b = new VoltageState(), c = new VoltageState();
        root.addState(a);
        root.addState(b);
        root.addState(c);
        root.addComponent(new VoltageSource("v", a, null).setU(48.0));
        Resistor r1 = new Resistor(a, b).setR(2.0);
        Resistor r2 = new Resistor(b, c).setR(5.0);
        Resistor r3 = new Resistor(c, null).setR(10.0);
        Resistor r4 = new Resistor(b, null).setR(20.0);
        root.addComponent(r1);
        root.addComponent(r2);
        root.addComponent(r3);
        root.addComponent(r4);
        root.step();

        SubSystem sub = a.getSubSystem();
        double[][] a0 = sub.A.dense();
        r2.setR(7.5);
        r4.setR(12.0);
        root.step();
        assertEquals(2, sub.rank, "precondition: rank-2 Woodbury update active");

        emitWoodburyVector("woodbury", "sym_net_r2", a0, sub, b.getId(), c.getId());
        emitWoodburyVector("symwoodbury", "sym_net_r2", a0, sub, b.getId(), c.getId());
    }

    /** The low-rank update over the sparse factors, on circuits of every component: Lean factors the matrix dense. */
    @Test
    void woodburyOverTheSparseFactorsMatchesTheDenseSpec() {
        int emitted = 0;
        for (int seed = 0; seed < 60; seed++) {
            RandomCircuit c = new RandomCircuit(seed, 4 + seed % 12, 0.1, 100, true);
            // (no open switches: Lean's answer is compared to 1e-9, which 1e9 ohm beside 0.1 doesn't allow either solver)
            c.switches.forEach(s -> {
                s.setDiode(false);
                s.setState(true);
            });
            c.root.step();
            for (int k = 0; k < Math.min(3, c.resistors.size()); k++) c.resistors.get(k).setR(c.resistors.get(k).getR() * (1.5 + k));
            c.root.step();
            SubSystem sub = c.root.systems.get(0);
            if (sub.rank == 0) continue;
            emitted++;
            emitWoodburyVector("woodbury", "circuit" + seed, sub.A.dense(), sub, seed % sub.stateCount, seed * 7 % sub.stateCount);
            emitWoodburyVector("symwoodbury", "circuit" + seed, sub.A.dense(), sub, seed % sub.stateCount, seed * 7 % sub.stateCount);
        }
        assertTrue(emitted > 40, emitted + " circuits with a low-rank update");
    }

    /** M9: the factors themselves, with what solve and solveTransposed make of them; also of matrices without symmetry. */
    @Test
    void m9_sparseFactorsMatchLeanSpec() {
        for (int seed = 0; seed < 120; seed++) {
            java.util.Random rnd = new java.util.Random(seed);
            Sparse m;
            if (seed % 6 == 0) m = RandomCircuit.asymmetric(rnd, 25, seed);
            else {
                double[] r = RandomCircuit.RANGES[seed % 3];
                RandomCircuit c = new RandomCircuit(seed, seed == 119 ? 80 : 2 + seed % 25, r[0], r[1], true);
                c.root.step();
                m = c.root.systems.get(0).A;
            }
            SparseFactors f = SparseFactors.of(m);
            assertTrue(f != null, "circuit " + seed + " is regular");
            emitFactors("circuit" + seed, m, f, rnd);
        }
        // an open switch of 1e12 ohm between two nodes held by 1 milliohm: speccheck must notice its loss
        Sparse m = new Sparse(2);
        double g = 1e3, s = 1e-12;
        m.add(0, 0, g + s);
        m.add(0, 1, -s);
        m.add(1, 0, -s);
        m.add(1, 1, g + s);
        emitFactors("openswitch", m, SparseFactors.of(m), new java.util.Random(1));
    }

    private static void emitFactors(String name, Sparse m, SparseFactors f, java.util.Random rnd) {
        int n = m.size();
        double[] b = new double[n], x = new double[n], xT = new double[n];
        for (int i = 0; i < n; i++) b[i] = rnd.nextInt(3) == 0 ? 0 : rnd.nextGaussian() * 100;
        f.solve(b, x);
        f.solveTransposed(b, xT);
        StringBuilder s = new StringBuilder("M sparselu " + name + " " + n);
        for (double[] row : m.dense()) for (double v : row) s.append(" ").append(hex(v));
        for (int r : f.rowOf) s.append(" ").append(r);
        for (int q : f.colOf) s.append(" ").append(q);
        for (double d : f.invDiag) s.append(" ").append(hex(d));
        for (int k = 0; k < n; k++) {
            s.append(" ").append(f.lStart[k + 1] - f.lStart[k]);
            for (int t = f.lStart[k]; t < f.lStart[k + 1]; t++) s.append(" ").append(f.lCol[t]).append(" ").append(hex(f.lVal[t]));
            s.append(" ").append(f.uStart[k + 1] - f.uStart[k]);
            for (int t = f.uStart[k]; t < f.uStart[k + 1]; t++) s.append(" ").append(f.uCol[t]).append(" ").append(hex(f.uVal[t]));
        }
        for (double[] v : new double[][]{b, x, xT}) for (double d : v) s.append(" ").append(hex(d));
        emit(s.toString());
    }

    /** Two-terminal SubSystem.getTh(a, b): grounded, floating, rank-1 transformer (through = 0, shareA > 1),
     *  transformer + parallel load (finite r with unclamped shareA > 1), and two separate SubSystems. */
    @Test
    void m1_twoPortGetThMatchesLeanPsdSpec() {
        // 1. Grounded asymmetric resistive network with bias source
        {
            RootSystem root = new RootSystem(0.05, 1);
            VoltageState a = new VoltageState(), b = new VoltageState(), bias = new VoltageState();
            root.addState(a); root.addState(b); root.addState(bias);
            VoltageSource va = new VoltageSource("va", a, null).setU(15.0);
            VoltageSource vb = new VoltageSource("vb", b, null).setU(3.0);
            root.addComponent(va); root.addComponent(vb);
            root.addComponent(new VoltageSource("bias", bias, null).setU(12.0));
            root.addComponent(new Resistor(bias, a).setR(2.0));
            root.addComponent(new Resistor(a, b).setR(5.0));
            root.addComponent(new Resistor(b, null).setR(10.0));
            root.step();
            SubSystem.Th[] th = SubSystem.getTh(va, vb);
            emitTwoPortVector("grounded_asym", va, vb, th);
            // Total resistance: 5 || (2 + 10) = 60 / 17 ohm
            assertEquals(60.0 / 17.0, th[0].R + th[1].R, 1e-12);
            // Open-circuit voltages: 12 V through 2 ohm into (5 + 10) ohm divider
            assertEquals(12.0 * 15.0 / 17.0, th[0].U, 1e-12);
            assertEquals(12.0 * 10.0 / 17.0, th[1].U, 1e-12);
        }

        // 2. Floating ungrounded port: common-mode voltage preserved, exact differential R
        {
            RootSystem root = new RootSystem(0.05, 1);
            VoltageState a = new VoltageState(), b = new VoltageState();
            root.addState(a); root.addState(b);
            VoltageSource va = new VoltageSource("va", a, null).setU(20.0);
            VoltageSource vb = new VoltageSource("vb", b, null).setU(10.0);
            root.addComponent(va); root.addComponent(vb);
            root.addComponent(new Resistor(a, b).setR(4.0));
            root.step();
            SubSystem.Th[] th = SubSystem.getTh(va, vb);
            emitTwoPortVector("floating", va, vb, th);
            assertEquals(15.0, 0.5 * (th[0].U + th[1].U), 1e-12, "common-mode voltage preserved");
            assertEquals(th[0].U, th[1].U, 1e-12, "zero open-circuit differential voltage");
            assertEquals(4.0, th[0].R + th[1].R, 1e-12);
            assertEquals(2.0, th[0].R, 1e-12);
            assertEquals(2.0, th[1].R, 1e-12);
        }

        // 3. Rank-1 transformer Y = G [[r^2, -r], [-r, 1]] (r = 0.5, G = 0.1 S -> ga < 0, shareA = 2 > 1, through = 0)
        {
            RootSystem root = new RootSystem(0.05, 1);
            VoltageState a = new VoltageState(), b = new VoltageState(), sec = new VoltageState();
            root.addState(a); root.addState(b); root.addState(sec);
            VoltageSource va = new VoltageSource("va", a, null).setU(12.0);
            VoltageSource vb = new VoltageSource("vb", b, null).setU(8.0);
            root.addComponent(va); root.addComponent(vb);
            // Ideal transformer (ratio 0.5) connects primary a to secondary sec, with 10 ohm between sec and b:
            // I_a = -0.5 * I_sec = 0.5 * G * (0.5 Va - Vb) = 0.25 G Va - 0.5 G Vb; I_b = G * (Vb - 0.5 Va)
            Transformer tr = new Transformer(a, sec);
            tr.setRatio(0.5);
            root.addComponent(tr);
            root.addComponent(new Resistor(sec, b).setR(10.0));
            root.step();
            SubSystem.Th[] th = SubSystem.getTh(va, vb);
            emitTwoPortVector("transformer_rank1", va, vb, th);
            assertEquals(1e19, th[0].R + th[1].R, 1e9, "rank-1 transformer has through = 0 -> open circuit");
            assertTrue(th[0].R > 1.5e19 && th[1].R < -0.5e19, "unclamped shareA = 2 > 1 gives rA = 2e19, rB = -1e19");
        }

        // 4. Transformer + parallel 20 ohm load: ga = -0.025 < 0, shareA = 2 > 1, finite exact r = 20 ohm
        {
            RootSystem root = new RootSystem(0.05, 1);
            VoltageState a = new VoltageState(), b = new VoltageState(), sec = new VoltageState();
            root.addState(a); root.addState(b); root.addState(sec);
            VoltageSource va = new VoltageSource("va", a, null).setU(12.0);
            VoltageSource vb = new VoltageSource("vb", b, null).setU(8.0);
            root.addComponent(va); root.addComponent(vb);
            Transformer tr = new Transformer(a, sec);
            tr.setRatio(0.5);
            root.addComponent(tr);
            root.addComponent(new Resistor(sec, b).setR(10.0));
            root.addComponent(new Resistor(a, b).setR(20.0));
            root.step();
            SubSystem.Th[] th = SubSystem.getTh(va, vb);
            emitTwoPortVector("transformer_parallel", va, vb, th);
            assertEquals(20.0, th[0].R + th[1].R, 1e-11, "exact differential port resistance 20 ohm");
            assertEquals(40.0, th[0].R, 1e-11, "unclamped shareA = 2 gives ta.R = 40 ohm");
            assertEquals(-20.0, th[1].R, 1e-11, "unclamped 1 - shareA = -1 gives tb.R = -20 ohm");
            assertEquals(0.0, th[0].U, 1e-11);
            assertEquals(0.0, th[1].U, 1e-11);
        }

        // 5. Separate SubSystems (g = 0): both sides grounded (3 ohm and 7 ohm)
        {
            RootSystem root = new RootSystem(0.05, 1);
            VoltageState a = new VoltageState(), b = new VoltageState();
            root.addState(a); root.addState(b);
            VoltageSource va = new VoltageSource("va", a, null).setU(10.0);
            VoltageSource vb = new VoltageSource("vb", b, null).setU(4.0);
            root.addComponent(va); root.addComponent(vb);
            root.addComponent(new Resistor(a, null).setR(3.0));
            root.addComponent(new Resistor(b, null).setR(7.0));
            root.step();
            SubSystem.Th[] th = SubSystem.getTh(va, vb);
            emitTwoPortVector("separate_subs", va, vb, th);
            assertEquals(3.0, th[0].R, 1e-12);
            assertEquals(7.0, th[1].R, 1e-12);
            assertEquals(0.0, th[0].U, 1e-12);
            assertEquals(0.0, th[1].U, 1e-12);
        }

        // 6. Separate SubSystems (g = 0), one side ungrounded with a charged capacitor + stiff dead-end resistor:
        // exercises the g == 0 ga/gb rounding cutoff (`gb <= ROUNDING * sb.stiffest -> gb = outB = 0`, open circuit).
        {
            RootSystem root = new RootSystem(0.05, 1);
            VoltageState a = new VoltageState(), b = new VoltageState(), bMid = new VoltageState(), bEnd = new VoltageState();
            root.addState(a); root.addState(b); root.addState(bMid); root.addState(bEnd);
            VoltageSource va = new VoltageSource("va", a, null).setU(10.0);
            VoltageSource vb = new VoltageSource("vb", b, null).setU(5.0);
            root.addComponent(va); root.addComponent(vb);
            root.addComponent(new Resistor(a, null).setR(3.0));
            Capacitor cap = new Capacitor(b, bMid);
            cap.setC(1.0);
            root.addComponent(cap);
            root.addComponent(new Resistor(bMid, bEnd).setR(1e-3));
            root.step();
            vb.setU(8.0); // step voltage so capacitor carries transient history if cutoff were missing
            SubSystem.Th[] th = SubSystem.getTh(va, vb);
            emitTwoPortVector("separate_ungrounded_side", va, vb, th);
            assertEquals(0.0, th[0].R, 1e-12);
            assertEquals(1e19, th[1].R, 1e9, "ungrounded side B cuts off to open circuit (1e19 ohm)");
            assertEquals(0.0, th[0].U, 1e-9);
            assertEquals(0.0, th[1].U, 1e-9);
        }
    }

    private static void emitTwoPortVector(String name, VoltageSource a, VoltageSource b, SubSystem.Th[] th) {
        SubSystem sa = a.getSubSystem(), sb = b.getSubSystem();
        boolean same = sa == sb;
        int ia = a.getCurrentState().getId(), ib = b.getCurrentState().getId();
        double outA = -sa.solve(a.getCurrentState());
        double outB = -sb.solve(b.getCurrentState());
        double g = same && !sa.singularMatrix ? sa.inverseAt(ia, ib) : 0.0;
        double yAA = sa.singularMatrix ? 0.0 : -sa.inverseAt(ia, ia);
        double yBB = sb.singularMatrix ? 0.0 : -sb.inverseAt(ib, ib);
        double stiffA = sa.stiffest, stiffB = sb.stiffest;
        emit("M getth2 " + name + " " + (same ? "1" : "0")
            + " " + hex(a.getU()) + " " + hex(b.getU())
            + " " + hex(outA) + " " + hex(outB)
            + " " + hex(yAA) + " " + hex(yBB) + " " + hex(g)
            + " " + hex(stiffA) + " " + hex(stiffB)
            + " " + hex(th[0].U) + " " + hex(th[0].R)
            + " " + hex(th[1].U) + " " + hex(th[1].R));
    }

    private static void emitWoodburyVector(String subTag, String name, double[][] a0, SubSystem sub, int p, int q) {
        int n = sub.stateCount;
        int k = sub.rank;
        StringBuilder sb = new StringBuilder();
        sb.append("M ").append(subTag).append(" ").append(name)
            .append(" ").append(n).append(" ").append(k)
            .append(" ").append(p).append(" ").append(q);
        for (int r = 0; r < n; r++)
            for (int c = 0; c < n; c++)
                sb.append(" ").append(hex(a0[r][c]));
        for (int j = 0; j < k; j++) {
            sb.append(" ").append(sub.cols[j].a)
                .append(" ").append(sub.cols[j].b)
                .append(" ").append(hex(sub.dg[j]));
        }
        for (int i = 0; i < n; i++) sb.append(" ").append(hex(sub.Idata[i]));
        for (int i = 0; i < n; i++) sb.append(" ").append(hex(sub.XtempData[i]));
        sb.append(" ").append(hex(sub.inverseAt(p, q)));
        emit(sb.toString());
    }
}
