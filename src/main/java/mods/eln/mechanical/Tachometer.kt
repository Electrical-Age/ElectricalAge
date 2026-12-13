package mods.eln.mechanical

import mods.eln.Eln
import mods.eln.cable.CableRenderDescriptor
import mods.eln.cable.CableRenderType
import mods.eln.i18n.I18N
import mods.eln.misc.Direction
import mods.eln.misc.LRDU
import mods.eln.misc.LRDUMask
import mods.eln.misc.Obj3D
import mods.eln.network.ClientValues
import mods.eln.node.NodeBase
import mods.eln.node.transparent.TransparentNode
import mods.eln.node.transparent.TransparentNodeDescriptor
import mods.eln.node.transparent.TransparentNodeEntity
import mods.eln.sim.ElectricalLoad
import mods.eln.sim.IProcess
import mods.eln.sim.ThermalLoad
import mods.eln.sim.nbt.NbtElectricalGateOutput
import mods.eln.sim.nbt.NbtElectricalGateOutputProcess
import net.minecraft.world.entity.player.Player
import net.minecraft.nbt.CompoundTag
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.text.NumberFormat
import java.text.ParseException

class TachometerDescriptor(baseName: String, obj: Obj3D) : SimpleShaftDescriptor(baseName,
    TachometerElement::class, null) {
    override val obj = obj
    override val static = arrayOf(obj.getPart("main"))
    override val rotating = arrayOf(obj.getPart("rotor"))
    /** The dial's pointer: up at 0, turned about x (positive: clockwise seen from the front). */
    val needle = obj.getPart("needle")
}

open class TachometerElement(node: TransparentNode, desc_: TransparentNodeDescriptor) : SimpleShaftElement(node, desc_) {
    companion object {
        val SetRangeEventId = 1

        val DefaultMinRads = 0.0f
        val DefaultMaxRads = 1000f
    }

    override val shaftInertia = inertiaOf(0.02, 16000.0)
    private val outputGate = NbtElectricalGateOutput("rpmOutput")
    private val outputGateProcess = NbtElectricalGateOutputProcess("rpmOutputProcess", outputGate)
    private var minRads = DefaultMinRads
    private var maxRads = DefaultMaxRads
    private val outputGateSlowProcess = IProcess {
        outputGateProcess.setOutputNormalizedSafe((this.shaft.rads - minRads) / (maxRads - minRads))
    }

    init {
        electricalLoadList.add(outputGate)
        electricalComponentList.add(outputGateProcess)
        slowProcessList.add(outputGateSlowProcess)
    }

    override fun getElectricalLoad(side: Direction?, lrdu: LRDU?): ElectricalLoad? = outputGate

    override fun portLabel(side: Direction, lrdu: LRDU?, leftward: Int): String? =
        if (lrdu != null && (side == front || side == front.inverse)) I18N.tr("Speed (signal output)") else null

    override fun getThermalLoad(side: Direction?, lrdu: LRDU?): ThermalLoad? = null

    override fun getConnectionMask(side: Direction?, lrdu: LRDU?): Int = if (side == front || side == front.inverse) {
        NodeBase.maskElectricalOutputGate
    } else {
        0
    }

    override fun thermoMeterString(side: Direction?): String? = null

    override fun onBlockActivated(entityPlayer: Player?, side: Direction?, vx: Float, vy: Float,
                                  vz: Float): Boolean = false

    override fun networkSerialize(stream: DataOutputStream) {
        super.networkSerialize(stream)
        node.lrduCubeMask.getTranslate(Direction.YN).serialize(stream)
        stream.writeFloat(minRads)
        stream.writeFloat(maxRads)
    }

    override fun hasGui(): Boolean = true

    override fun networkUnserialize(stream: DataInputStream?): Byte {
        val type = super.networkUnserialize(stream)
        when (type.toInt()) {
            SetRangeEventId -> {
                // (typed in text boxes: any finite number)
                minRads = ClientValues.finite(stream?.readFloat() ?: DefaultMinRads, minRads)
                maxRads = ClientValues.finite(stream?.readFloat() ?: DefaultMaxRads, maxRads)
                needPublish()
                return unserializeNulldId
            }
        }
        return type
    }

    override fun readFromNBT(nbt: CompoundTag) {
        super.readFromNBT(nbt)
        minRads = nbt.getFloatOr("minRads", 0f)
        maxRads = nbt.getFloatOr("maxRads", 0f)
    }

    override fun writeToNBT(nbt: CompoundTag) {
        super.writeToNBT(nbt)
        nbt.putFloat("minRads", minRads)
        nbt.putFloat("maxRads", maxRads)
    }

    override fun getWaila(): Map<String, String> {
        val info = mods.eln.compat.jade.ProbeLines.of()
        info.headline(I18N.tr("Speed"), mods.eln.misc.Utils.plotRads("", shaft.rads))
        info.headline(I18N.tr("Output voltage"), mods.eln.misc.Utils.plotVolt("", outputGate.u))
        info.detail(I18N.tr("Range"), mods.eln.misc.Utils.plotRads("", minRads.toDouble()).trim() + " – " + mods.eln.misc.Utils.plotRads("", maxRads.toDouble()).trim())
        return info
    }
}

class TachometerRender(entity: TransparentNodeEntity, desc: TransparentNodeDescriptor) : ShaftRender(entity, desc) {
    override val cableRender: CableRenderDescriptor? = null
    private var renderPreProcess: CableRenderType? = null
    private val connections = LRDUMask()
    internal var minRads = TachometerElement.DefaultMinRads
    internal var maxRads = TachometerElement.DefaultMaxRads

    private val tdesc = desc as TachometerDescriptor

    override fun draw() {
        renderPreProcess = drawCable(Direction.YN, Eln.stdCableRenderSignal, connections, renderPreProcess)
        // the dial: 7:30 at its minimum, 4:30 at its maximum
        val frac = ((rads - minRads) / Math.max(1f, maxRads - minRads)).coerceIn(0.0, 1.0)
        draw { tdesc.needle?.draw((-135 + 270 * frac).toFloat(), 1f, 0f, 0f) }
    }

    override fun networkUnserialize(stream: DataInputStream) {
        super.networkUnserialize(stream)
        connections.deserialize(stream)
        minRads = stream.readFloat()
        maxRads = stream.readFloat()
    }

}


// 26.x port: class TachometerGui removed (client; redone in P3/P4)

