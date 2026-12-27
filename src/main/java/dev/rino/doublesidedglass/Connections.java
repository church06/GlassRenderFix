package dev.rino.doublesidedglass;

import java.util.stream.IntStream;

/** Texture space, clockwise, starting at the top edge. A set bit means remove this rim pixel. */
final class Connections {
    static final int TOP = 1, RIGHT = 4, BOTTOM = 16, LEFT = 64;
    static final int[] VARIANTS = IntStream.range(1, 256).filter(i -> normalize(i, true) == i).toArray();

    private Connections() {}

    /** A corner only joins when both sides join, and optionally the diagonal joins too. */
    static int normalize(int neighbors, boolean checkCorners) {
        int sides = neighbors & 0x55;
        int adjacent = ((sides << 1) & ((sides >> 1) | (sides << 7)));
        return sides | (adjacent & (checkCorners ? neighbors : 0xff));
    }

    static int rim(int x, int y, int n) {
        if (y == 0) return x == 0 ? 128 : x == n - 1 ? 2 : TOP;
        if (y == n - 1) return x == 0 ? 32 : x == n - 1 ? 8 : BOTTOM;
        return x == 0 ? LEFT : x == n - 1 ? RIGHT : 0;
    }
}
