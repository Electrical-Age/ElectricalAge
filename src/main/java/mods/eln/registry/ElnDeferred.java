package mods.eln.registry;

import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * 1.21.1 backport: NeoForge 21.1's block and item registers with 26.x's overloads, whose properties are a function of
 * fresh properties (26.x pre-fills them with the registry key; 1.21.1 doesn't need it).
 */
public final class ElnDeferred {
    private ElnDeferred() {
    }

    public static final class Blocks extends DeferredRegister.Blocks {
        public Blocks(String namespace) {
            super(namespace);
        }

        public <B extends Block> DeferredBlock<B> registerBlock(String name, Function<BlockBehaviour.Properties, ? extends B> func,
                                                                UnaryOperator<BlockBehaviour.Properties> props) {
            return registerBlock(name, func, props.apply(BlockBehaviour.Properties.of()));
        }

        public DeferredBlock<Block> registerSimpleBlock(String name, UnaryOperator<BlockBehaviour.Properties> props) {
            return registerSimpleBlock(name, props.apply(BlockBehaviour.Properties.of()));
        }
    }

    public static final class Items extends DeferredRegister.Items {
        public Items(String namespace) {
            super(namespace);
        }

        public <I extends Item> DeferredItem<I> registerItem(String name, Function<Item.Properties, ? extends I> func,
                                                             UnaryOperator<Item.Properties> props) {
            return registerItem(name, func, props.apply(new Item.Properties()));
        }

        public DeferredItem<Item> registerSimpleItem(String name, UnaryOperator<Item.Properties> props) {
            return registerSimpleItem(name, props.apply(new Item.Properties()));
        }
    }
}
