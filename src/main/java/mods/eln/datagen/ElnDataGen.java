package mods.eln.datagen;

import net.minecraft.data.DataGenerator;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.data.event.GatherDataEvent;

/**
 * NeoForge datagen (P5): `gradlew runData` writes src/generated/resources (committed, a resources dir).
 * Datagen owns lang, item tags, models, recipes and their advancements; script/gen_ore_data.py owns the ore loot
 * tables, worldgen and the mineable block tag (one owner per file).
 */
public final class ElnDataGen {
    private ElnDataGen() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(GatherDataEvent.class, ElnDataGen::gather);
    }

    static void gather(GatherDataEvent event) {
        DataGenerator gen = event.getGenerator();
        var out = gen.getPackOutput();
        gen.addProvider(event.includeClient(), new ElnLang(out));
        gen.addProvider(event.includeClient(), new ElnModels(out));
        gen.addProvider(event.includeServer(), new ElnItemTags(out, event.getLookupProvider(), event.getExistingFileHelper()));
        gen.addProvider(event.includeServer(), new ElnRecipeProvider(out, event.getLookupProvider()));
    }
}
