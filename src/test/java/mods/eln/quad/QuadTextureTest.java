package mods.eln.quad;

import org.erisia.cad.tex.Sheet;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** The committed quadcopter texture is what QuadTexture paints. */
public class QuadTextureTest {
    static final Path PNG = Path.of(System.getProperty("eln.resources", "src/main/resources"), "assets/eln/textures/entity/quadcopter.png");

    @Test
    void theCommittedTextureIsPainted() throws Exception {
        int[] committed = Sheet.readPng(PNG, new int[2]);
        assertArrayEquals(QuadTexture.paint().argb, committed, "quadcopter.png is stale: run ./gradlew quadTexture");
    }
}
