package mods.eln.item.electricalitem

import mods.eln.i18n.I18N.tr
import mods.eln.misc.Utils
import mods.eln.wiki.Data
import net.minecraft.world.level.block.Block
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level

/**
 * The Portable Electrical Mining Drill. Client: the bit spins up while it digs (the attack key held on a block, with
 * charge) and runs down after (DrillSpin), with a whirring grind.
 */
class ElectricalPickaxe(name: String, strengthOn: Float, strengthOff: Float,
                        energyStorage: Double, energyPerBlock: Double, chargePower: Double) : ElectricalTool(name, strengthOn, strengthOff, energyStorage, energyPerBlock, chargePower) {
    override fun addInformation(itemStack: ItemStack?, entityPlayer: Player?, list: MutableList<Any?>, par4: Boolean) {
        super.addInformation(itemStack, entityPlayer, list, par4)
        list.add(tr("Mines a 3x3 square. Right-click to switch between 3x3 and 1x1."))
    }

    /** The model (board #44: the hand drill, made with the model library): parts main and bit (it turns about x). */
    var obj: mods.eln.misc.Obj3D? = null

    override fun hasItemDraw() = obj?.getPart("main") != null

    override fun itemDrawParent() = "eln:item/device_obj"

    /** Drawn with its bit turned by its holder's spin (DrillSpin: digging turns it). */
    override fun drawItem(stack: ItemStack, entity: Boolean) {
        val o = obj ?: return
        o.getPart("main")?.draw()
        o.getPart("bit")?.draw(if (entity) 0f else spinAngles[stack] ?: 0f, 1f, 0f, 0f)
    }

    /** Energy enough to dig a block at full strength. */
    fun canDig(stack: ItemStack) = getEnergy(stack) >= getEnergyPerBlock()

    override fun setParent(item: Item, damage: Int) {
        super.setParent(item, damage)
        Data.addPortable(newItemStack())
    }

    override fun getStrVsBlock(stack: ItemStack, block: Block?): Float {
        return when {
            // 1.12 materials IRON, GLASS, ANVIL, ROCK -> 26.x: pickaxe-mineable blocks and glass
            // and shovel-mineable ones (its 1.12 list of dirt, grass, sand... missed podzol, coarse and rooted dirt, mud,
            // red sand, soul soil and paths, so it dug those at hand speed and its 3x3 left them standing; Baughn 2026-12-15)
            block != null && block.defaultBlockState().let {
                it.`is`(net.minecraft.tags.BlockTags.MINEABLE_WITH_PICKAXE) || it.`is`(net.minecraft.tags.BlockTags.MINEABLE_WITH_SHOVEL)
                    || it.`is`(net.neoforged.neoforge.common.Tags.Blocks.GLASS_BLOCKS)
            } -> getStrength(stack)
            else -> super.getStrVsBlock(stack, block)
        }
    }

    override fun onItemRightClick(s: ItemStack, w: Level, p: Player?): ItemStack {
        if (!w.isClientSide()) {
            setConservative(p, s, !getConservative(s))
        }
        return s
    }

    private fun getConservative(s: ItemStack) =
        getNbt(s).getBooleanOr("conservative", false)

    private fun setConservative(p: Player?, s: ItemStack, state: Boolean) {
        editNbt(s) { it.putBoolean("conservative", state) }
        if (p != null) {
            p.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                if (state) tr("Mining mode: 1x1") else tr("Mining mode: 3x3")))
        }
    }

    /**
     * 3x3 mode (Lashtear 2026-12-02: as other mods' mining hammers): the 3 x 3 square one block deep about the block dug,
     * across the face it was dug from, so a tunnel goes 3 wide and 3 tall a block at a time, and a shaft 3 x 3 a block
     * down (or up) at a time. It was a world-aligned 3 x 2 x 3 box: two layers deep when digging down. The face is the one
     * last clicked on that block (DrillFaces), else the axis the player looks along most.
     */
    override fun onBlockDestroyed(stack: ItemStack, w: Level, block: Block, x: Int, y: Int, z: Int, entity: LivingEntity): Boolean {
        val ok = super.onBlockDestroyed(stack, w, block, x, y, z, entity)
        if (entity !is Player) return ok
        if (!ok) return ok
        if (!getConservative(stack)) {
            val axis = DrillFaces.axis(entity, net.minecraft.core.BlockPos(x, y, z))
            for (a in (-1..1)) {
                for (b in (-1..1)) {
                    if (a == 0 && b == 0) continue
                    val (i, j, k) = when (axis) {
                        net.minecraft.core.Direction.Axis.X -> Triple(x, y + a, z + b)
                        net.minecraft.core.Direction.Axis.Y -> Triple(x + a, y, z + b)
                        else -> Triple(x + a, y + b, z)
                    }
                    removeBlockWithDrops(entity, this, stack, w, i, j, k)
                }
            }
        }
        return ok
    }
}

/** Client: each held drill's bit angle (degrees), by the stack in its player's hand, set each frame by DrillSpin. */
@JvmField
val spinAngles = java.util.IdentityHashMap<ItemStack, Float>()
