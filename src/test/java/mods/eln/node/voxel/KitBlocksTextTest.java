package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Kit lengths read one way everywhere (consolidation 2026-12-12 D6): KitItem.blocksNumber and blocksText. */
class KitBlocksTextTest {
    @Test
    void lengthsReadTheSameWay() {
        assertEquals("0", KitItem.blocksNumber(0));
        assertEquals("1", KitItem.blocksNumber(16));
        assertEquals("1.5", KitItem.blocksNumber(24));
        assertEquals("2.25", KitItem.blocksNumber(36));
        assertEquals("0.06", KitItem.blocksNumber(1));
        assertEquals("1 block", KitItem.blocksText(16));
        assertEquals("0 blocks", KitItem.blocksText(0));
        assertEquals("7.5 blocks", KitItem.blocksText(120));
    }

    @Test
    void aDecimalPointWhateverTheLocale() {
        Locale was = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals("2.25 blocks", KitItem.blocksText(36));
        } finally {
            Locale.setDefault(was);
        }
    }
}
