package mods.eln.mechanical

import mods.eln.gl.GL11

import mods.eln.Eln
import mods.eln.cable.CableRenderDescriptor
import mods.eln.misc.*
import mods.eln.node.NodeBase
import mods.eln.node.transparent.TransparentNode
import mods.eln.node.transparent.TransparentNodeDescriptor
import mods.eln.node.transparent.TransparentNodeEntity
import mods.eln.sim.ElectricalLoad
import mods.eln.sim.IProcess
import mods.eln.sim.ThermalLoadInitializer
import mods.eln.sim.mna.component.Resistor
import mods.eln.sim.mna.component.VoltageSource
import mods.eln.sim.mna.misc.DroopLaw
import mods.eln.sim.mna.misc.IRootSystemPreStepProcess
import mods.eln.sim.nbt.NbtElectricalLoad
import mods.eln.sim.nbt.NbtThermalLoad
import mods.eln.sim.process.destruct.ThermalLoadWatchDog
import mods.eln.sim.process.destruct.Failure
import mods.eln.sim.process.heater.ElectricalLoadHeatThermalLoad
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import java.awt.Color
import mods.eln.sound.MachineSounds
import java.io.DataInputStream
import java.io.DataOutputStream


class GeneratorDescriptor(
    name: String,
    obj: Obj3D,
    cable: ElectricalCableDescriptor,
    nominalRads: Float,
    nominalU: Float,
    powerOutPerDeltaU: Float,
    nominalP: Float,
    thermalLoadInitializer: ThermalLoadInitializer,
    ) :
    SimpleShaftDescriptor(name, GeneratorElement::class, null) {

    val RtoU = LinearFunction(0f, 0f, nominalRads, nominalU)
    val cable = cable
    val thermalLoadInitializer = thermalLoadInitializer
    val powerOutPerDeltaU = powerOutPerDeltaU
    val nominalRads = nominalRads
    val nominalP = nominalP
    val nominalU = nominalU
    val generationEfficiency = 0.95
    /** Steady temperature at nominal output, as a fraction of the thermal warm limit. */
    val nominalHeatFraction = 0.65
    // (no single shaft loop: GeneratorRender plays MachineSounds)

    init {
        // WP16b: sized from the heat the generator really makes at nominal output (loss P(1/eff - 1) plus the
        // drag share), so that it sits at nominalHeatFraction of its warm limit there and overheats only on
        // overload (~1.6 x nominal). 1.7.10 sized it at P(1 - eff) but heated it with 1/20 of its loss.
        thermalLoadInitializer.setMaximalPower(nominalHeatPower() / nominalHeatFraction)

        voltageLevelColor = VoltageLevelColor.VeryHighVoltage
    }

    /** Heat (W) at nominal power and speed: electrical loss + drag heat (+ ~0.3 W cable I^2 R, ignored). */
    fun nominalHeatPower() = nominalP.toDouble() * (1 / generationEfficiency - 1) +
        DRAG_SHARE * nominalP * (1 - generationEfficiency)

    /** Its windage and friction (W) at a speed (rad/s). */
    fun dragW(rads: Double) = DRAG_SHARE * nominalP * (rads / nominalRads) * (rads / nominalRads)

    companion object {
        /** Windage and friction at its rated speed, as a share of its rating (a real machine's 1-2 %). */
        const val DRAG_SHARE = 0.015
    }

    override val obj = obj
    override val static = arrayOf(obj.getPart("main")).requireNoNulls()
    override val rotating = arrayOf(obj.getPart("rotor")).requireNoNulls()

    override fun addInformation(stack: ItemStack, player: Player?, list: MutableList<String>, par4: Boolean) {
        list.add("Shaft-driven electrical generator.")
        // (the name players see, "400 V Generator": the descriptor's, "Generator", keys saves; ElnLang.SHOWN)
        val showV = !Utils.nameShowsVoltage(newItemStack().hoverName.string, nominalU.toDouble())
        val rating = (if (showV) Utils.plotVolt("", nominalU.toDouble()).trim() + ", " else "") +
            Utils.plotPower("", nominalP.toDouble()).trim() + " at " + Utils.plotRads("", nominalRads.toDouble()).trim()
        list.add("Output: " + rating + ".")
        mods.eln.client.ItemTooltips.detail(list, Utils.plotRads("Max speed: ", absoluteMaximumShaftSpeed).trim() + ".")
    }
}

class GeneratorRender(entity: TransparentNodeEntity, desc_: TransparentNodeDescriptor) : ShaftRender(entity, desc_) {
    val entity = entity

    override val cableRender = Eln.stdCableRender800V
    val desc = desc_ as GeneratorDescriptor
    /** Current over nominal, either way (motor or generator): the electrical hum's loudness. */
    val load = SlewLimiter(1f)

    init {
        // hum by current, rotor tones and air by speed: running up as a motor, it chirps (jrddunbr)
        MachineSounds.electric(coordonate(), { rads / desc.nominalRads }, { load.position.toDouble() }, 1f, 0f, 1f)
            .forEach { addLoopedSound(it) }
    }

    override fun refresh(deltaT: Float) {
        super.refresh(deltaT)
        load.step(deltaT)
    }

    override fun getCableRender(side: Direction, lrdu: LRDU): CableRenderDescriptor? {
        if (lrdu == LRDU.Down && side == front) return Eln.stdCableRender800V
        return null
    }

    override fun networkUnserialize(stream: DataInputStream) {
        super.networkUnserialize(stream)
        val power = stream.readDouble()
        load.target = Math.min(1.0, Math.abs(power / desc.nominalP)).toFloat()
    }
}


class GeneratorElement(node: TransparentNode, desc_: TransparentNodeDescriptor) :
    SimpleShaftElement(node, desc_) {
    val desc = desc_ as GeneratorDescriptor
    /** H = 1.5 s of its nominal power at its nominal speed (Argon's sizing; Baughn 2026-10-29: realistic inertia). */
    override val shaftInertia = inertiaOf(1.5, desc.nominalP.toDouble(), desc.nominalRads.toDouble())

    internal val inputLoad = NbtElectricalLoad("inputLoad")
    internal val positiveLoad = NbtElectricalLoad("positiveLoad")
    internal val inputToPositiveResistor = Resistor(inputLoad, positiveLoad)
    internal val electricalPowerSource = VoltageSource("PowerSource", positiveLoad, null)
    internal val electricalProcess = GeneratorElectricalProcess()
    internal val shaftProcess = GeneratorShaftProcess()

    internal val thermal = NbtThermalLoad("thermal")
    internal val heater: ElectricalLoadHeatThermalLoad
    internal val thermalLoadWatchDog = ThermalLoadWatchDog()

    init {
        electricalLoadList.add(positiveLoad)
        electricalLoadList.add(inputLoad)
        electricalComponentList.add(electricalPowerSource)
        electricalComponentList.add(inputToPositiveResistor)

        electricalProcessList.add(shaftProcess)
        desc.cable.applyTo(inputLoad)
        desc.cable.applyTo(inputToPositiveResistor)
        desc.cable.applyTo(positiveLoad)

        desc.thermalLoadInitializer.applyTo(thermal)
        desc.thermalLoadInitializer.applyTo(thermalLoadWatchDog)
        thermal.setAsSlow()
        thermalLoadList.add(thermal)
        thermalLoadWatchDog.set(thermal).set(Failure(this).rotating { shaft.energy })
        // Baughn 2026-10-05: enable the watchdog (1.7.10 created it but never ran it, so overheating did nothing)
        slowProcessList.add(thermalLoadWatchDog)

        heater = ElectricalLoadHeatThermalLoad(inputLoad, thermal)
        // WP16b: slow list (like poles/downlinks): the heater moves a power for one step of the load, and the
        // thermal load is slow. 1.7.10 had it on the fast list, i.e. 20 x the cable's I^2 R per tick.
        slowProcessList.add(heater)

        // TODO: Add running lights. (More. Electrical sparks, perhaps?)
        // TODO: Add the thermal explosions—there should be some.
    }

    inner class GeneratorElectricalProcess : IProcess, IRootSystemPreStepProcess {
        override fun process(time: Double) {
            val targetU = desc.RtoU.getValue(shaft.rads)

            // P = k (E - U) both ways (see DroopLaw). 1.7.10 motored with Ut = 0.999 th.U + 0.001 E, i.e. a current
            // 0.001 (th.U - E) / th.R set by the network's resistance, not the machine's: through an ideal (non-isolating)
            // transformer the source side's R is reflected x n^2, and the motor drew next to nothing (2026-10-09,
            // notes/xfmr-dual-source.md). Generating is unchanged.
            // Motoring is deliberately uncapped (Baughn 2026-10-09): a stalled motor on a stiff supply draws k (U - E) and
            // overheats; inrush protection is the player's job.
            val th = positiveLoad.getSubSystem().getTh(positiveLoad, electricalPowerSource)
            val Ut = DroopLaw.terminalU(th, targetU, desc.powerOutPerDeltaU.toDouble())
            electricalPowerSource.setU(Ut)
        }

        override fun rootSystemPreStepProcess() {
            process(0.0)
        }
    }

    inner class GeneratorShaftProcess() : IProcess {
        private var powerFraction = 0.0f

        override fun process(time: Double) {
            val p = electricalPowerSource.p
            powerFraction = (p / desc.nominalP).toFloat()
            val eff = desc.generationEfficiency
            val electricalE = p * time // energy delivered to the circuit this step; < 0 when motoring
            var E = electricalE
            if (E < 0)
                E *= 0.9  // Not a very efficient motor. (Baughn 2026-10-05: 0.75 -> 0.9, so motoring up to ~58% of nominal stays under the warm limit now that the watchdog runs)
            maybePublishE(E / time)
            // WP16: generating, the shaft has to supply E / eff (1.7.10 took E * eff: 5 % of the output was free
            // energy). Motoring: shaft gain 0.9 * 0.95 (1.7.10: 0.75 * 0.95 of the absorbed energy); the rest is heat
            // (1.7.10 moved a negative heat, i.e. motoring cooled the generator).
            val shaftE = if (E >= 0) E / eff else E * eff
            val lossE = if (E >= 0) shaftE - E else shaftE - electricalE
            // windage and friction: DRAG_SHARE of its rating at its rated speed, as the square of the speed (AdventurAgent's
            // client check, 2026-10-29: 1.7.10's 0.4 W per rad/s with a 10 rad/s floor took 4 W even at a standstill, an
            // unbounded torque under 1/2 I w^2: an unloaded generator on a motor-driven line held it at 0.5 rad/s)
            val drag = desc.dragW(shaft.rads) * time
            shaft.energy -= shaftE + drag * eff
            // WP16b: energy (J) of this step. 1.7.10 passed these joules to movePowerTo (W), i.e. heated with
            // 1/20 of the loss; moveEnergyTo is right for a process at any rate (this one is electrical).
            thermal.moveEnergyTo(lossE + drag * (1 - eff))
        }
    }

    var lastE = 0.0
    fun maybePublishE(E: Double) {
        if (Math.abs(E - lastE) / desc.nominalP > 0.01) {
            lastE = E
            needPublish()
        }
    }

    override fun connectJob() {
        super.connectJob()
        Eln.simulator.mna.addProcess(electricalProcess)
    }

    override fun disconnectJob() {
        super.disconnectJob()
        Eln.simulator.mna.removeProcess(electricalProcess)
    }


    override fun getElectricalLoad(side: Direction, lrdu: LRDU): ElectricalLoad? {
        if (lrdu != LRDU.Down) return null;
        return when (side) {
            front -> inputLoad
            front.back() -> inputLoad
            else -> null
        }
    }

    override fun portLabel(side: Direction, lrdu: LRDU?, leftward: Int): String? =
        if (lrdu == LRDU.Down && (side == front || side == front.back())) mods.eln.i18n.I18N.tr("Power output") else null

    override fun getThermalLoad(side: Direction?, lrdu: LRDU?) = thermal

    override fun getConnectionMask(side: Direction?, lrdu: LRDU?): Int {
        if (lrdu == LRDU.Down && (side == front || side == front.back())) return NodeBase.maskElectricalPower
        return 0
    }

    override fun multiMeterString(side: Direction?) =
        Utils.plotER(shaft.energy, shaft.rads) + Utils.plotUIP(electricalPowerSource.getU(), electricalPowerSource.getI())

    override fun thermoMeterString(side: Direction?) = Utils.plotCelsius("T", thermal.getT())

    override fun onBlockActivated(entityPlayer: Player?, side: Direction?, vx: Float, vy: Float, vz: Float): Boolean {
        return false
    }

    override fun networkSerialize(stream: DataOutputStream) {
        super.networkSerialize(stream)
        stream.writeDouble(lastE)
    }

    override fun getWaila(): Map<String, String> {
        val info = mods.eln.compat.jade.ProbeLines.of()
        info.headline(mods.eln.i18n.I18N.tr("Speed"), Utils.plotRads("", shaft.rads))
        info.headline(mods.eln.i18n.I18N.tr("Power"), Utils.plotPower("", electricalPowerSource.p))
        info.headline(mods.eln.i18n.I18N.tr("Voltage"), Utils.plotVolt("", electricalPowerSource.getU()))
        info.detail(mods.eln.i18n.I18N.tr("Current"), Utils.plotAmpere("", electricalPowerSource.getI()))
        info.detail(mods.eln.i18n.I18N.tr("Temperature"), Utils.plotCelsius("", thermal.t))
        info.detail(mods.eln.i18n.I18N.tr("Shaft energy"), Utils.plotEnergy("", shaft.energy))
        return info
    }
}
