package mods.eln.sixnode.logicgate

import mods.eln.gl.GL11


import mods.eln.registry.ElnDeviceRegistry
import mods.eln.Eln
import mods.eln.cable.CableRenderDescriptor
import mods.eln.i18n.I18N
import mods.eln.i18n.I18N.tr
import mods.eln.misc.*
import mods.eln.node.Node
import mods.eln.node.six.*
import mods.eln.sim.ElectricalLoad
import mods.eln.sim.IProcess
import mods.eln.sim.ThermalLoad
import mods.eln.sim.nbt.NbtElectricalGateInput
import mods.eln.sim.nbt.NbtElectricalGateOutput
import mods.eln.sim.nbt.NbtElectricalGateOutputProcess
import mods.eln.sixnode.AnalogFunction
import mods.eln.wiki.Data
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.nbt.CompoundTag
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Chips are drawn at three quarters of their model: a case 6 voxels across (Baughn). */
const val CHIP_SCALE = 0.75f

open class LogicGateDescriptor(name: String, obj: Obj3D?, functionName: String, functionClass: Class<out LogicFunction>,
                               elementClass: Class<out LogicGateElement>, renderClass: Class<*>?) :
    SixNodeDescriptor(name, elementClass, renderClass) {
    private val case = obj?.getPart("Case")
    private val top = obj?.getPart(functionName)
    private val pins = arrayOfNulls<Obj3D.Obj3DPart>(4)

    internal val function = functionClass.newInstance()

    init {
        pins[0] = obj?.getPart("Output")
        for (i in 1..function.inputCount) pins[i] = obj?.getPart("Input$i")

        voltageLevelColor = VoltageLevelColor.SignalVoltage
        modelScale = CHIP_SCALE
    }

    /** Placed anywhere on a face of a voxel block, several to a face (Baughn: pack chips). */
    override fun placeAnywhere() = true

    override fun drawsOwnPins() = true

    override fun drawPlaced(side: Direction, front: LRDU) {
        front.glRotateOnX()
        draw()
    }

    /** The case, without its pins (3 voxels at CHIP_SCALE). */
    override fun bodyHalf(): Int {
        val b = case?.boundingBox() ?: return super.bodyHalf()
        val across = maxOf(-b.min.y, b.max.y, -b.min.z, b.max.z) * CHIP_SCALE * 16
        return Math.ceil(across - 0.01).toInt().coerceIn(1, 8)
    }

    constructor(name: String, obj: Obj3D?, functionName: String, functionClass: Class<out LogicFunction>) :
        this(name, obj, functionName, functionClass, LogicGateElement::class.java, null) {
    }
    fun draw() {
        GL11.glPushMatrix()
        GL11.glScalef(CHIP_SCALE, CHIP_SCALE, CHIP_SCALE)
        pins.forEach { it?.draw() }
        case?.draw()
        top?.draw()
        GL11.glPopMatrix()
    }


    // 26.x port: handleRenderType() removed (client rendering; redone in P3)
    // 26.x port: shouldUseRenderHelper() removed (client rendering; redone in P3)

    // 26.x port: shouldUseRenderHelperEln() removed (client rendering; redone in P3)

    override fun hasItemDraw() = true

    override fun drawItem(entity: Boolean) {
        GL11.glTranslatef(0.0f, 0.0f, -0.2f)
        GL11.glScalef(1.25f / CHIP_SCALE, 1.25f / CHIP_SCALE, 1.25f / CHIP_SCALE)   // (the item as big as before)
        GL11.glRotatef(-90.0f, 0.0f, 1.0f, 0.0f)
        draw()

    }


    override fun getFrontFromPlace(side: Direction?, player: Player?): LRDU? =
        super.getFrontFromPlace(side, player).left()

    override fun setParent(item: Item?, damage: Int) {
        super.setParent(item, damage)
        Data.addSignal(newItemStack())
    }

    override fun addInformation(itemStack: ItemStack?, entityPlayer: Player?, list: MutableList<String>?, par4: Boolean) {
        super.addInformation(itemStack, entityPlayer, list, par4)
        if (list != null) {
            function.infos.split("\n").forEach { list.add(it) }
        }
    }
}

open class LogicGateElement(node: SixNode, side: Direction, sixNodeDescriptor: SixNodeDescriptor) :
    SixNodeElement(node, side, sixNodeDescriptor) {
    private val descriptor = sixNodeDescriptor as LogicGateDescriptor

    private val outputPin = NbtElectricalGateOutput("output")
    private val outputProcess = NbtElectricalGateOutputProcess("outputProcess", outputPin)
    private val inputPins = arrayOfNulls<NbtElectricalGateInput>(3)

    protected val function = if (descriptor.function.hasState) descriptor.function.javaClass.newInstance()
    else descriptor.function

    init {
        electricalLoadList.add(outputPin)
        for (i in 0..descriptor.function.inputCount - 1) {
            inputPins[i] = NbtElectricalGateInput("input$i")
            electricalLoadList.add(inputPins[i])
        }

        electricalComponentList.add(outputProcess)
        electricalProcessList.add(IProcess {
            val inputs = arrayOfNulls<Double?>(3)
            for (i in 0..2) {
                val inputPin = inputPins[i]
                if (inputPin?.isConnected == true) {
                    inputs[i] = inputPin.normalized
                }
            }

            val output = function.process(inputs)
            outputProcess.setOutputNormalizedSafe(if (output) 1.0 else 0.0)
        })
    }

    override fun getElectricalLoad(lrdu: LRDU?): ElectricalLoad? = when (lrdu) {
        front -> outputPin
        front.inverse() -> inputPins[0]
        front.left() -> inputPins[1]
        front.right() -> inputPins[2]
        else -> null
    }

    /** Its inputs by the function's names (inputLabel); the output is the generic "Signal output". */
    override fun portLabel(lrdu: LRDU?, offset: Int): String? = when (lrdu) {
        front.inverse() -> function.inputLabel(0)
        front.left() -> function.inputLabel(1)
        front.right() -> function.inputLabel(2)
        else -> null
    }

    override fun getConnectionMask(lrdu: LRDU?): Int = when (lrdu) {
        front -> Node.maskElectricalOutputGate;
        front.inverse() -> if (inputPins[0] != null) Node.maskElectricalInputGate else 0
        front.left() -> if (inputPins[1] != null) Node.maskElectricalInputGate else 0
        front.right() -> if (inputPins[2] != null) Node.maskElectricalInputGate else 0
        else -> 0
    }

    override fun multiMeterString(): String? {
        val builder = StringBuilder()
        for (i in 1..3) {
            val pin = inputPins[i - 1]
            if (pin?.isConnected == true) {
                builder.append("I$i: ").append(if (pin.stateLow()) "0"
                else if (pin.stateHigh()) "1" else "?").append(", ")
            }
        }
        builder.append(tr(" O: ")).append(if (outputProcess.u == 50.0) "1" else "0")
        return builder.toString()
    }

    override fun getWaila(): MutableMap<String, String> = function.getWaila(
        inputPins.map { if (it?.isConnected == true) it.normalized else null }.toTypedArray(),
        outputPin.u / Eln.SVU)

    override fun readFromNBT(nbt: CompoundTag?) {
        super.readFromNBT(nbt)
        function.readFromNBT(nbt, "function")
    }

    override fun writeToNBT(nbt: CompoundTag?) {
        super.writeToNBT(nbt)
        function.writeToNBT(nbt, "function")
    }

    override fun getThermalLoad(lrdu: LRDU?): ThermalLoad? = null
    override fun thermoMeterString(): String? = null
    override fun initialize() {}
}

open class LogicGateRender(entity: SixNodeEntity, side: Direction, descriptor: SixNodeDescriptor) :
    SixNodeElementRender(entity, side, descriptor) {
    private val descriptor = descriptor as LogicGateDescriptor

    override fun draw() {
        super.draw()
        front.glRotateOnX()
        descriptor.draw()
    }

    override fun getCableRender(lrdu: LRDU?): CableRenderDescriptor? = when (lrdu) {
        front -> ElnDeviceRegistry.signalCableDescriptor.render
        front.inverse() -> if (descriptor.function.inputCount >= 1) ElnDeviceRegistry.signalCableDescriptor.render else null
        front.left() -> if (descriptor.function.inputCount >= 2) ElnDeviceRegistry.signalCableDescriptor.render else null
        front.right() -> if (descriptor.function.inputCount >= 3) ElnDeviceRegistry.signalCableDescriptor.render else null
        else -> null
    }
}


abstract class LogicFunction : INBTTReady {
    open val hasState = false
    abstract val inputCount: Int
    abstract val infos: String

    private fun Double.toDigital() = if (this <= 0.2) false
    else if (this >= 0.6) true
    else Math.random() > 0.5

    protected fun Double?.toDigitalString(): String = when {
        this == null -> "-"
        this >= 0.6 -> I18N.tr("ON")
        this <= 0.2 -> I18N.tr("OFF")
        else -> I18N.tr("UNDEF")
    }

    private fun Array<Double?>.toDigital(): List<Boolean?> = this.map { it?.toDigital() }

    open fun process(inputs: Array<Double?>): Boolean = process(inputs.toDigital())
    open fun process(inputs: List<Boolean?>): Boolean = false

    /** What input i (0 opposite the output, 1 left, 2 right) is for, as a player pointing at it reads it; null for a
     *  gate's only input (the generic "Signal input"). By default A, B, C, as the PAL's table and Jade's colours. */
    open fun inputLabel(i: Int): String? =
        if (inputCount < 2 || i >= inputCount) null else tr("Input %1$ (signal input)", "ABC"[i])

    open fun getWaila(inputs: Array<Double?>, output: Double): MutableMap<String, String> =
        mods.eln.compat.jade.ProbeLines.of()
            .headline("Inputs", (1..inputCount).map { "${AnalogFunction.inputColors[it - 1]}${inputs[it - 1].toDigitalString()}" }.joinToString(" "))
            .headline("Output", output.toDigitalString())

    override fun readFromNBT(nbt: CompoundTag?, str: String?) {}
    override fun writeToNBT(nbt: CompoundTag?, str: String?) {}
}

class Not : LogicFunction() {
    override val inputCount = 1
    override val infos = tr("Inverts a digital signal.")

    override fun process(inputs: List<Boolean?>): Boolean = !(inputs[0] ?: false)
}

open class And : LogicFunction() {
    override val inputCount = 3
    override val infos = tr("Outputs high when all connected inputs are high.")

    override fun process(inputs: List<Boolean?>): Boolean =
        (inputs[0] ?: true) && (inputs[1] ?: true) && (inputs[2] ?: true)
}

class Nand : And() {
    override val infos = tr("Inverted AND gate.")

    override fun process(inputs: List<Boolean?>): Boolean = !super.process(inputs);
}

open class Or : LogicFunction() {
    override val inputCount = 3
    override val infos = tr("Outputs high when any input is high.")

    override fun process(inputs: List<Boolean?>): Boolean =
        (inputs[0] ?: false) || (inputs[1] ?: false) || (inputs[2] ?: false)
}

class Nor : Or() {
    override val infos = tr("Inverted OR gate.")

    override fun process(inputs: List<Boolean?>): Boolean = !super.process(inputs)
}

open class Xor : LogicFunction() {
    override val inputCount = 3
    override val infos = tr("Outputs high when an odd number of inputs are high.")

    override fun process(inputs: List<Boolean?>): Boolean =
        (inputs[0] ?: false) xor (inputs[1] ?: false) xor (inputs[2] ?: false)
}

class XNor : Xor() {
    override val infos = tr("Inverted XOR gate.")

    override fun process(inputs: List<Boolean?>): Boolean = !super.process(inputs)
}

class SchmittTrigger : LogicFunction() {
    override val hasState = true
    override val inputCount = 1
    override val infos = tr("Hysteresis comparator: low \u2264 1 V, high \u2265 3 V.")
    private var state = false

    override fun process(inputs: Array<Double?>): Boolean {
        val input = inputs[0]
        if (input != null) {
            if (input <= 0.2) {
                state = false
            } else if (input >= 0.6) {
                state = true
            }
        }

        return state
    }

    override fun readFromNBT(nbt: CompoundTag?, str: String?) {
        state = nbt?.getBooleanOr(str + "state", false) ?: false
    }

    override fun writeToNBT(nbt: CompoundTag?, str: String?) {
        nbt?.putBoolean(str + "state", state)
    }
}

class Oscillator : LogicFunction() {
    override val hasState = true
    override val inputCount = 1
    override val infos = tr("Square-wave oscillator; input voltage sets frequency.")

    override fun inputLabel(i: Int): String? = if (i == 0) tr("Frequency (signal input)") else null
    private var ramp = 0.0
    private var state = false

    override fun process(inputs: Array<Double?>): Boolean {
        ramp += Math.pow(50.0, (inputs[0] ?: 0.0)) / 50
        if (ramp >= 1) {
            ramp = 0.0
            state = !state
        }
        return state
    }

    override fun getWaila(inputs: Array<Double?>, output: Double): MutableMap<String, String> =
        mods.eln.compat.jade.ProbeLines.of()
            .headline("Inputs", "${AnalogFunction.inputColors[0]} ${Utils.plotVolt("", inputs[0] ?: 0.0)}")
            .headline("Output", output.toDigitalString())

    override fun readFromNBT(nbt: CompoundTag?, str: String?) {
        ramp = nbt?.getDoubleOr(str + "ramp", 0.0) ?: 0.0
        state = nbt?.getBooleanOr(str + "state", false) ?: false
    }

    override fun writeToNBT(nbt: CompoundTag?, str: String?) {
        nbt?.putDouble(str + "ramp", ramp)
        nbt?.putBoolean(str + "state", state)
    }
}

abstract class TriggeredLogicFunction(private val triggerIndex: Int) : LogicFunction() {
    override final val hasState = true

    private var trigger = false
    private var state = false

    override final fun process(inputs: Array<Double?>): Boolean = super.process(inputs)

    override final fun process(inputs: List<Boolean?>): Boolean {
        val newTrigger = inputs.elementAtOrNull(triggerIndex) ?: false
        if (newTrigger != trigger) {
            if (newTrigger)
                state = onRisingEdge(inputs, state)
            else
                state = onFallingEdge(inputs, state)
            trigger = newTrigger
        }
        return state
    }

    open fun onRisingEdge(inputs: List<Boolean?>, state: Boolean): Boolean = state
    open fun onFallingEdge(inputs: List<Boolean?>, state: Boolean): Boolean = state

    override fun readFromNBT(nbt: CompoundTag?, str: String?) {
        trigger = nbt?.getBooleanOr(str + "trigger", false) ?: false
        state = nbt?.getBooleanOr(str + "state", false) ?: false
    }

    override fun writeToNBT(nbt: CompoundTag?, str: String?) {
        nbt?.putBoolean(str + "trigger", trigger)
        nbt?.putBoolean(str + "state", state)
    }
}

class DFlipFlop : TriggeredLogicFunction(1) {
    override val inputCount = 2
    override val infos = tr("Latches input D on a rising clock edge.")

    override fun onRisingEdge(inputs: List<Boolean?>, state: Boolean): Boolean = inputs[0] ?: false

    override fun inputLabel(i: Int): String? = when (i) {
        0 -> tr("Data (signal input)")
        1 -> tr("Clock (signal input)")
        else -> null
    }
}

class JKFlipFlop : TriggeredLogicFunction(0) {
    override val inputCount = 3
    override val infos = tr("JK flip-flop on rising clock edge: J sets, K resets, both toggle.")

    override fun inputLabel(i: Int): String? = when (i) {
        0 -> tr("Clock (signal input)")
        1 -> tr("J, set (signal input)")
        2 -> tr("K, reset (signal input)")
        else -> null
    }

    override fun onRisingEdge(inputs: List<Boolean?>, state: Boolean): Boolean =
        when (Pair(inputs[1] ?: true, inputs[2] ?: true)) {
            Pair(true, false) -> true
            Pair(false, true) -> false
            Pair(true, true) -> !state
            else -> state
        }
}

class PalDescriptor(name: String, obj: Obj3D?) : LogicGateDescriptor(name, obj, "PAL", Pal::class.java,
    PalElement::class.java, null) {}

class PalElement(node: SixNode, side: Direction, descriptor: SixNodeDescriptor) :
    LogicGateElement(node, side, descriptor) {
    companion object {
        val TruthTablePositionClickedEvent = 1
    }

    override fun hasGui(): Boolean = true

    override fun networkSerialize(stream: DataOutputStream?) {
        super.networkSerialize(stream)
        try {
            (function as Pal).truthTable.forEach { stream?.writeBoolean(it) }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    override fun networkUnserialize(stream: DataInputStream?) {
        super.networkUnserialize(stream)
        try {
            when (stream?.readByte()?.toInt()) {
                TruthTablePositionClickedEvent -> {
                    val position = stream.readInt()
                    if (position in 0..7) {
                        val truthTable = (function as Pal).truthTable
                        truthTable[position] = !truthTable[position]
                        needPublish()
                    }
                }
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }
}

class PalRender(entity: SixNodeEntity, side: Direction, descriptor: SixNodeDescriptor) :
    LogicGateRender(entity, side, descriptor) {
    val truthTable = Array(8, { false })

    override fun publishUnserialize(stream: DataInputStream?) {
        super.publishUnserialize(stream)
        try {
            for (i in 0..7) {
                truthTable[i] = stream?.readBoolean() ?: false
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }
}


// 26.x port: class PalGui removed (client; redone in P3/P4)


class Pal : LogicFunction() {
    // Its truth table is per chip: without this, LogicGateElement shared the descriptor's one instance, so every PAL in
    // the world had the same table (toggling one toggled all; on load the last chip read won). Found by the port26 selftest.
    override val hasState = true
    override val inputCount = 3
    override val infos = tr("Configurable 3-input combinational logic truth table.")
    val truthTable = Array(8, { false })

    private operator fun Boolean.times(factor: Int): Int = if (this) factor else 0

    private fun Array<Boolean>.toInt(): Int {
        val value = (0..this.count() - 1).filter { this[it] }.sumBy { 1.shl(it) }
        return value
    }

    private fun Array<Boolean>.fromInt(value: Int) {
        for (i in 0..this.count() - 1) {
            this[i] = (value and 1.shl(i)) != 0
        }
    }

    override fun process(inputs: List<Boolean?>): Boolean =
        truthTable[(inputs[0] ?: false) * 4 +
            (inputs[2] ?: false) * 2 +
            ((inputs[2] ?: false) xor (inputs[1] ?: false)) * 1]

    override fun readFromNBT(nbt: CompoundTag?, str: String?) {
        truthTable.fromInt(nbt?.getIntOr(str + "truthTable", 0) ?: 0)
    }

    override fun writeToNBT(nbt: CompoundTag?, str: String?) {
        nbt?.putInt(str + "truthTable", truthTable.toInt())
    }
}
