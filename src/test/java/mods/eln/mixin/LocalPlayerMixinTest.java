package mods.eln.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The client's mixins are optional, so one whose target changed goes missing without a word, and the crosshair would
 * stop at brushed outlines while the server's previews look past them (SightLine). The target is there, once, as
 * mixin/client/LocalPlayerMixin has it. (Tests run as a server: the mixin itself isn't applied.)
 */
public class LocalPlayerMixinTest {
    @Test
    public void theTargetIsThere() throws Exception {
        Class<?> k = Class.forName("net.minecraft.client.player.LocalPlayer", false, getClass().getClassLoader());
        List<Method> m = Arrays.stream(k.getDeclaredMethods()).filter(x -> x.getName().equals("raycastHitResult")).toList();
        assertEquals(1, m.size(), "" + m);
        assertEquals(HitResult.class, m.get(0).getReturnType());
        assertArrayEquals(new Class<?>[]{float.class, Entity.class}, m.get(0).getParameterTypes());
    }

    @Test
    public void itIsRegistered() throws Exception {
        try (var in = getClass().getResourceAsStream("/eln.client.mixins.json")) {
            var list = com.google.gson.JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("client");
            assertTrue(list.contains(new com.google.gson.JsonPrimitive("LocalPlayerMixin")), "" + list);
        }
    }
}
