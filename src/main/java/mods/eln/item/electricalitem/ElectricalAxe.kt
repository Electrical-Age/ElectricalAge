package mods.eln.item.electricalitem


import mods.eln.compat.WorldCompat
import mods.eln.i18n.I18N.tr
import mods.eln.misc.TreeWalk
import mods.eln.sim.IProcess
import mods.eln.wiki.Data
import net.minecraft.world.level.block.Block
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import kotlin.collections.HashMap


class ElectricalAxe(name: String, strengthOn: Float, strengthOff: Float,
                    energyStorage: Double, energyPerBlock: Double, chargePower: Double)
    : ElectricalTool(name, strengthOn, strengthOff, energyStorage, energyPerBlock, chargePower) {

    override fun setParent(item: Item, damage: Int) {
        super.setParent(item, damage)
        Data.addPortable(newItemStack())
    }

    override fun addInformation(itemStack: ItemStack?, entityPlayer: Player?, list: MutableList<Any?>, par4: Boolean) {
        super.addInformation(itemStack, entityPlayer, list, par4)
        list.add(tr("Fells whole trees. Right-click to turn tree felling off or on."))
    }

    override fun getStrVsBlock(stack: ItemStack, block: Block?): Float {
        return when {
            // 1.12 materials WOOD, PLANTS, VINE -> 26.x: axe-mineable blocks, leaves, vines
            block != null && block.defaultBlockState().let { it.`is`(net.minecraft.tags.BlockTags.MINEABLE_WITH_AXE) || it.`is`(net.minecraft.tags.BlockTags.LEAVES) || it.`is`(net.minecraft.world.level.block.Blocks.VINE) } -> getStrength(stack)
            else -> super.getStrVsBlock(stack, block)
        }
    }

    override fun onItemRightClick(s: ItemStack, w: Level, p: Player?): ItemStack {
        if (!w.isClientSide()) {
            setCapitation(p, s, !getCapitation(s))
        }
        return s
    }

    private fun getCapitation(stack: ItemStack): Boolean {
        val nbt = getNbt(stack)
        if (!nbt.contains("capitation")) {
            editNbt(stack) { it.putBoolean("capitation", true) }
        }
        return nbt.getBooleanOr("capitation", true)
    }

    private fun setCapitation(p: Player?, stack: ItemStack, capitation: Boolean) {
        editNbt(stack) { it.putBoolean("capitation", capitation) }
        if (p != null) {
            p.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                if (capitation) tr("Tree felling: on") else tr("Tree felling: off")))
        }
    }

    override fun onBlockDestroyed(stack: ItemStack, w: Level, block: Block, x: Int, y: Int, z: Int, entity: LivingEntity): Boolean {
        return if (entity is Player && getCapitation(stack)) {
            TreeCapitation.addBlockSwapper(
                world = w,
                player = entity,
                tool = this,
                stack = stack,
                origCoords = BlockPos(x, y, z)
            )
            true
        } else {
            super.onBlockDestroyed(stack, w, block, x, y, z, entity)
        }
    }
}


/**
 * This code was copied from the Botania Terrasteel Axe, with permission from the Botania license.
 * It was converted to Kotlin, modified to fit the Eln environment, and some Botania-specific code removed.
 *
 * It still refers to Terrasteel, because it behaves like a terrasteel axe. And not...
 * TODO: While this method works, it's not very Eln-y. I'd prefer to drop the tree on the ground... then pop it again.
 *
 * The original code is here: https://github.com/Vazkii/Botania/blob/1.7.10-final/src/main/java/vazkii/botania/common/item/equipment/tool/terrasteel/ItemTerraAxe.java
 */
object TreeCapitation : IProcess {
    /**
     * The number of blocks per tick which the Terra Truncator will
     * collect.
     */
    const val BLOCK_SWAP_RATE = 10

    /**
     * Represents a map of dimension IDs to a set of all block swappers
     * active in that dimension.
     */
    private val blockSwappers: MutableMap<Int, List<BlockSwapper>> = HashMap()

    override fun process(time: Double) {
        for ((dim, swappers) in blockSwappers) {
            // Iterate through all of our swappers, removing any
            // which no longer need to tick.
            blockSwappers[dim] = swappers.filter { it.tick() }
        }
    }

    /**
     * Adds a new block swapper to the provided world as the provided player.
     * Block swappers are only added on the server, and a marker instance
     * which is not actually ticked but contains the proper passed in
     * information will be returned to the client.
     *
     * @param world The world to add the swapper to.
     * @param player The player who is responsible for this swapper.
     * @param tool The electrical tool which caused this swapper.
     * @param origCoords The original coordinates the swapper should start at.
     * @return The created block swapper.
     */
    fun addBlockSwapper(world: Level, player: Player, tool: ElectricalTool, origCoords: BlockPos, stack: ItemStack) {
        val swapper = BlockSwapper(world, player, tool, origCoords, stack)

        // Block swapper registration should only occur on the server
        if (world.isClientSide())
            return

        // A machine's fake player (Integrated Tunnels' Player Simulator, a deployer) holds the axe only for this click:
        // it puts the stack back into its inventory or chest right after. Fell the whole tree now, while the stack is
        // still in its hand, instead of drawing energy from a stack someone else owns over the next ticks (Baughn
        // 2026-11-13: a Player Simulator's axe vanished from the chest it was kept in).
        if (player is net.neoforged.neoforge.common.util.FakePlayer) {
            while (swapper.tick()) {
            }
            return
        }

        val dim = mods.eln.misc.Dimensions.id(world)
        blockSwappers[dim] = blockSwappers[dim]?.plus(swapper) ?: listOf(swapper)
    }

    /** One tree being felled (TreeWalk: which blocks, in which order). */
    private class BlockSwapper(
        private val world: Level,
        private val player: Player,
        private val tool: ElectricalTool,
        origin: BlockPos,
        val stack: ItemStack) {

        private val tree = TreeWalk.from(origin, Int.MIN_VALUE)

        /** Cuts BLOCK_SWAP_RATE further blocks; false: it is done. */
        fun tick(): Boolean {
            // A player who put the axe away (or swapped it) stops the felling: the stack is no longer theirs to drain
            // (a fake player's swapper runs to the end within its click, addBlockSwapper)
            if (player !is net.neoforged.neoforge.common.util.FakePlayer && player.mainHandItem !== stack)
                return false
            for (i in 0 until BLOCK_SWAP_RATE) {
                val at = tree.next(world) ?: return false
                removeBlockWithDrops(player = player, tool = tool, stack = stack, world = world, x = at.x, y = at.y, z = at.z)
            }
            return true
        }
    }
}

/**
 * The bits below, however, are from ToolCommons.java. Mostly. Maybe about half, by now.
 */
fun removeBlockWithDrops(player: Player, tool: ElectricalTool, stack: ItemStack, world: Level, x: Int, y: Int, z: Int) {
    if (world.isClientSide() || !WorldCompat.blockExists(world, x, y, z))
        return

    val pos = BlockPos(x, y, z)
    val state = world.getBlockState(pos)
    val block = state.block

    // the extra blocks of a 3x3 or a felled tree ask as a player's break does (claims, spawn protection, adventure
    // mode): only the block the player dug went through those checks, so the rest dug into claims (review 2026-12-02)
    if (player is net.minecraft.server.level.ServerPlayer) {
        if (!world.mayInteract(player, pos) || player.blockActionRestricted(world, pos, player.gameMode.gameModeForPlayer)) return
        if (net.neoforged.neoforge.common.CommonHooks.fireBlockBreak(world, player.gameMode.gameModeForPlayer, player, pos, state).isCanceled) return
    }

    if (!state.isAir && state.getDestroyProgress(player, world, pos) > 0) {
        if (!state.canHarvestBlock(world, pos, player))
            return

        if (!player.isCreative) {
            val energy = tool.getEnergy(stack)
            tool.subtractEnergyForBlockBreak(stack, block)
            val newEnergy = tool.getEnergy(stack)
            if (newEnergy > 0 && newEnergy < energy) {
                // 1.12 onBlockHarvested / removedByPlayer / onPlayerDestroy / harvestBlock; not gameMode.destroyBlock,
                // which would call the tool's mineBlock again (the drill's 3x3 would cascade)
                val te = world.getBlockEntity(pos)
                val localState = block.playerWillDestroy(world, pos, world.getBlockState(pos), player)
                if (localState.onDestroyedByPlayer(world, pos, player, stack, true, world.getFluidState(pos))) {
                    block.destroy(world, pos, localState)
                    if (world is net.minecraft.server.level.ServerLevel && player is net.minecraft.server.level.ServerPlayer)
                        block.playerDestroy(world, player, pos, localState, te, stack)
                }
            }
        } else {
            WorldCompat.setBlockToAir(world, x, y, z)
        }
    }
}
