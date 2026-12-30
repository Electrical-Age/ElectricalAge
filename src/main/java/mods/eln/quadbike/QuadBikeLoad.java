package mods.eln.quadbike;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.Map;

/**
 * What a picked-up quad bike keeps on its item (component eln:quad_bike): its fuel (mB by species key), how fouled its
 * engine is, its modules by place, and which of them are switched off (a bit per place). Its paint is where every vehicle's is (RiddenVehicle.putPaint).
 */
public record QuadBikeLoad(Map<String, Double> fuel, double foul, ItemContainerContents modules, int off) {
    public QuadBikeLoad {
        fuel = Map.copyOf(fuel);
    }

    public static final QuadBikeLoad NONE = new QuadBikeLoad(Map.of(), 0, ItemContainerContents.EMPTY, 0);

    public static final Codec<QuadBikeLoad> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).optionalFieldOf("fuel", Map.of()).forGetter(QuadBikeLoad::fuel),
        Codec.DOUBLE.optionalFieldOf("foul", 0.0).forGetter(QuadBikeLoad::foul),
        ItemContainerContents.CODEC.optionalFieldOf("modules", ItemContainerContents.EMPTY).forGetter(QuadBikeLoad::modules),
        Codec.INT.optionalFieldOf("off", 0).forGetter(QuadBikeLoad::off)
    ).apply(i, QuadBikeLoad::new));

    private static final StreamCodec<io.netty.buffer.ByteBuf, Map<String, Double>> FUEL_STREAM =
        ByteBufCodecs.<io.netty.buffer.ByteBuf, String, Double, Map<String, Double>>map(java.util.HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.DOUBLE);

    public static final StreamCodec<RegistryFriendlyByteBuf, QuadBikeLoad> STREAM_CODEC = StreamCodec.composite(
        FUEL_STREAM, QuadBikeLoad::fuel,
        ByteBufCodecs.DOUBLE, QuadBikeLoad::foul,
        ItemContainerContents.STREAM_CODEC, QuadBikeLoad::modules,
        ByteBufCodecs.VAR_INT, QuadBikeLoad::off,
        QuadBikeLoad::new);

    /** mB of fuel, all species. */
    public double fuelMb() {
        double sum = 0;
        for (double v : fuel.values()) sum += v;
        return sum;
    }
}
