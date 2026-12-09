package mods.eln.client.gui;

/** The game font's string widths for tests without a client: its ascii page's advances, 6 font pixels a glyph but
 *  these (read off assets/minecraft/textures/font/ascii.png; the space is 4). */
public final class FontWidths {
    private FontWidths() {
    }

    public static int of(String t) {
        int w = 0;
        for (char c : t.toCharArray()) w += switch (c) {
            case ' ', 'I', 't' -> 4;
            case ',', '.', 'i' -> 2;
            case 'f', 'k', '²' -> 5;
            case 'l' -> 3;
            default -> 6;
        };
        return w;
    }
}
