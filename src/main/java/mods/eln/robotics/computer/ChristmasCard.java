package mods.eln.robotics.computer;

import mods.eln.robotics.computer.screen.Form;
import mods.eln.robotics.computer.screen.Scene;
import mods.eln.robotics.computer.screen.SceneCells;

import java.time.LocalDate;
import java.time.Month;
import java.util.Random;

/**
 * A Christmas card over the computer's screen (Baughn 2026-12-24: it should pop up with no user action; drawn by
 * AdventurAgent as a Dynamo program). Only the player's own game shows it, 24 to 26 December by its clock, on the first
 * computer opened each day; a key or a click puts it away. The computer knows nothing of it.
 */
final class ChristmasCard {
    /** Its size in cells, and the picture's dots to a cell. */
    static final int CW = 78, CH = 22, DX = 3, DY = 5;
    private static final int W = CW * DX, H = CH * DY;
    private static final int STEP_MS = 250;
    /** When this game last showed it. */
    private static LocalDate shown;
    private static Scene.Pixmap picture;

    private static final int[][] LAMPS = {{18, 9}, {17, 11}, {19, 12}, {16, 13}, {18, 14}, {20, 15}, {15, 16}, {17, 17}, {21, 17}, {19, 18}};
    private static final int[] COLOURS = {pen("red"), pen("yellow"), pen("lime"), pen("white")};

    private final Random random = new Random();
    /** Snow: each flake's cell, and whether it is a large one (falls every other step). */
    private final int[][] flakes = new int[26][2];
    private final boolean[] large = new boolean[flakes.length];
    private final long start = System.currentTimeMillis();
    private long steps;

    private ChristmasCard() {
        for (int i = 0; i < flakes.length; i++) {
            flakes[i][0] = random.nextInt(CW);
            flakes[i][1] = random.nextInt(CH - 1);
            large[i] = random.nextInt(3) == 0;
        }
    }

    /** The card, if this screen is one to show it on today; it then counts as shown. */
    static ChristmasCard take(Scene scene, LocalDate today) {
        if (!due(scene, today, shown)) return null;
        shown = today;
        return new ChristmasCard();
    }

    /** It wasn't seen after all: the next computer shows it. */
    static void giveBack() {
        shown = null;
    }

    /** Has the computer started: a window beside the console (0), which is there while it boots? */
    static boolean started(Scene scene) {
        return scene.windows.keySet().stream().anyMatch(id -> id != 0);
    }

    /** A machine's own full screen (a floppy's main.janet: an elevator's panel): it is there to be used, so no card. */
    static boolean panel(Scene scene) {
        return scene.windows.values().stream().anyMatch(w -> w.has("full"));
    }

    static boolean due(Scene scene, LocalDate today, LocalDate shown) {
        return today.getMonth() == Month.DECEMBER && today.getDayOfMonth() >= 24 && today.getDayOfMonth() <= 26 && !today.equals(shown)
            && !panel(scene);
    }

    /** What moves on it: a character at a cell. */
    interface Sprites {
        void put(int x, int y, String s, int colour);
    }

    void sprites(Sprites to) {
        for (long now = (System.currentTimeMillis() - start) / STEP_MS; steps < now; ) {
            if (now - steps > 8) steps = now - 8;   // (a game that stood still)
            fall();
        }
        to.put(18, 7, "*", pen("yellow"));   // (the star on the tree)
        for (int i = 0; i < LAMPS.length; i++) to.put(LAMPS[i][0], LAMPS[i][1], "o", COLOURS[(int) ((i + steps / 4) % COLOURS.length)]);
        for (int i = 0; i < flakes.length; i++) to.put(flakes[i][0], flakes[i][1], large[i] ? "*" : ".", COLOURS[3]);
    }

    void fall() {
        for (int i = 0; i < flakes.length; i++) {
            if (large[i] && steps % 2 != 0) continue;
            int[] f = flakes[i];
            f[0] = Math.floorMod(f[0] + random.nextInt(3) - 1, CW);
            if (++f[1] >= CH) {
                f[0] = random.nextInt(CW);
                f[1] = 0;
            }
        }
        steps++;
    }

    private static int pen(String name) {
        return SceneCells.colour(new Form.Keyword(name), 0xFFFFFFFF);
    }

    // ---- the picture

    private static final int SKY = 0, STAR = 4, MOON = 5, FAR = 6, SHADE = 7, SNOW = 8, SPRUCE = 9, SPRUCE_LIT = 10, WOOD = 11, DARK = 12,
        WINDOW = 13, RED = 14, SMOKE = 15;
    private static final int[] PALETTE = {0x0c1230, 0x141c44, 0x1f2a5c, 0x2f3c74, 0xc8d4f0, 0xf4ecc8, 0x3c4a80, 0xa8b8dc, 0xe8f0fc,
        0x123c28, 0x1f6038, 0x7a4c2c, 0x4a2c1c, 0xffd05c, 0xc83830, 0x8890a8};
    static final int NIGHT = 0xFF000000 | PALETTE[SKY];

    static Scene.Pixmap picture() {
        if (picture == null) picture = new Scene.Pixmap(W, H, new Painter().paint(), 0);
        return picture;
    }

    private static final class Painter {
        final int[] argb = new int[W * H];

        void dot(double dx, double dy, int c) {
            int x = (int) Math.floor(dx), y = (int) Math.floor(dy);
            if (x >= 0 && x < W && y >= 0 && y < H) argb[y * W + x] = 0xFF000000 | PALETTE[c];
        }

        void row(double x0, double x1, double y, int c) {
            for (int x = (int) Math.floor(x0); x < (int) Math.floor(x1); x++) dot(x, y, c);
        }

        void rect(double x, double y, double w, double h, int c) {
            for (int j = 0; j < h; j++) row(x, x + w, y + j, c);
        }

        void sky() {
            Random random = new Random(24);
            for (int y = 0; y < H; y++) {
                double band = y / 24.0;
                int b = Math.min(3, (int) band);
                row(0, W, y, SKY + b);
                if (b < 3 && band - b > 0.5) for (int x = y % 2; x < W; x += 2) dot(x, y, SKY + b + 1);
            }
            for (int i = 0; i < 70; i++) dot(random.nextInt(W), 25 + random.nextInt(40), STAR);
            for (int j = -9; j < 10; j++) {
                double w = Math.sqrt(90 - j * j);
                row(214 - w, 214 + w, 18 + j, MOON);
            }
        }

        void hill(double base, double a, double k, double p, int c, int edge) {
            for (int x = 0; x < W; x++) {
                int y = (int) Math.floor(base + a * Math.sin(p + x * k) + 0.4 * a * Math.sin(x * k * 2.7));
                for (int j = y; j < H; j++) dot(x, j, c);
                dot(x, y, edge);
            }
        }

        void spruce(int cx, int foot, int tiers) {
            rect(cx - 2, foot - 5, 5, 6, DARK);
            for (int i = 0; i < tiers; i++) {
                int top = foot - 5 - 9 * (i + 1) - 3, half = 3 * (tiers - i) + 3;
                for (int j = 0; j < 12; j++) {
                    double w = half * (j + 1) / 12.0;
                    row(cx - w, cx + w + 1, top + j, SPRUCE);
                    row(cx - w, cx - 0.2 * w, top + j, SPRUCE_LIT);
                    if (j > 9) row(cx - w, cx - 0.55 * w, top + j, SNOW);
                }
            }
        }

        void cottage(int x, int y) {
            rect(x, y, 44, 20, WOOD);
            for (int j = 3; j < 20; j += 4) row(x, x + 44, y + j, DARK);
            rect(x + 31, y - 18, 6, 10, DARK);
            for (int j = 0; j < 14; j++) row(x - 4 + j, x + 48 - j, y - j, j < 11 ? SNOW : SHADE);
            row(x - 4, x + 48, y + 1, SHADE);
            for (int wx : new int[]{5, 31}) {
                rect(x + wx, y + 5, 8, 8, WINDOW);
                rect(x + wx + 4, y + 5, 1, 8, DARK);
                row(x + wx, x + wx + 8, y + 9, DARK);
            }
            rect(x + 18, y + 6, 8, 14, RED);
            dot(x + 24, y + 13, WINDOW);
        }

        void powerLine() {
            rect(222, 52, 2, 40, DARK);
            rect(217, 55, 12, 1, DARK);
            for (int x = 142; x < 222; x++) {
                double f = (x - 142) / 80.0;
                dot(x, 72 - 16 * f + 36 * f * (1 - f), DARK);
            }
        }

        /** Letters 5 by 7, doubled: each number is a row, its bits the dots from the left. */
        void banner(String s, int x, int y) {
            for (int i = 0; i < s.length(); i++) {
                int[] rows = switch (s.charAt(i)) {
                    case 'M' -> new int[]{17, 27, 21, 21, 17, 17, 17};
                    case 'E' -> new int[]{31, 16, 16, 30, 16, 16, 31};
                    case 'R' -> new int[]{30, 17, 17, 30, 20, 18, 17};
                    case 'Y' -> new int[]{17, 17, 10, 4, 4, 4, 4};
                    case 'C' -> new int[]{14, 17, 16, 16, 16, 17, 14};
                    case 'H' -> new int[]{17, 17, 17, 31, 17, 17, 17};
                    case 'I' -> new int[]{14, 4, 4, 4, 4, 4, 14};
                    case 'S' -> new int[]{15, 16, 16, 14, 1, 1, 30};
                    case 'T' -> new int[]{31, 4, 4, 4, 4, 4, 4};
                    case 'A' -> new int[]{14, 17, 17, 31, 17, 17, 17};
                    default -> new int[7];
                };
                for (int j = 0; j < 7; j++)
                    for (int b = 0; b < 5; b++) if ((rows[j] >> 4 - b & 1) != 0) rect(x + 12 * i + 2 * b, y + 2 * j, 2, 2, STAR);
            }
        }

        int[] paint() {
            sky();
            hill(70, 8, 0.03, 0.6, FAR, SHADE);
            hill(88, 4, 0.025, 2, SHADE, SNOW);
            powerLine();
            cottage(120, 74);
            for (int[] s : new int[][]{{153, 52, 4}, {155, 49, 5}, {158, 46, 6}, {162, 43, 5}, {167, 41, 4}}) rect(s[0], s[1], s[2], 2, SMOKE);
            spruce(14, 92, 3);
            spruce(100, 90, 3);
            spruce(186, 94, 4);
            hill(100, 2, 0.05, 0, SNOW, SNOW);
            spruce(54, 102, 6);
            banner("MERRY CHRISTMAS", 8, 8);
            return argb;
        }
    }
}
