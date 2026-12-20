package dev.ferrum.cubic;

import dev.ferrum.nativebridge.FerrumNative;

import java.nio.ByteBuffer;

public final class CubicVisibility {
    public static final int GRID_DIM = 18;
    public static final int GRID_VOLUME = GRID_DIM * GRID_DIM * GRID_DIM;
    public static final int SECTION_VOLUME = 16 * 16 * 16;
    public static final int FACE_COUNT = 6;
    public static final int FACE_MASK = 0x3F;

    public static final int FACE_DOWN = 1 << 0;
    public static final int FACE_UP = 1 << 1;
    public static final int FACE_NORTH = 1 << 2;
    public static final int FACE_SOUTH = 1 << 3;
    public static final int FACE_WEST = 1 << 4;
    public static final int FACE_EAST = 1 << 5;

    private CubicVisibility() {
    }

    public static int gridIndex(int x, int y, int z) {
        return x + z * GRID_DIM + y * GRID_DIM * GRID_DIM;
    }

    public static int cellIndex(int x, int y, int z) {
        return x | (z << 4) | (y << 8);
    }

    public static int javaFaceMask(byte[] occupancy, byte[] out) {
        if (occupancy == null || out == null
                || occupancy.length < GRID_VOLUME || out.length < SECTION_VOLUME) {
            return -3;
        }
        int opaqueCount = 0;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int cx = x + 1;
                    int cy = y + 1;
                    int cz = z + 1;
                    int cell = cellIndex(x, y, z);
                    if (occupancy[gridIndex(cx, cy, cz)] == 0) {
                        out[cell] = 0;
                        continue;
                    }
                    opaqueCount++;
                    int mask = 0;
                    if (occupancy[gridIndex(cx, cy - 1, cz)] == 0) {
                        mask |= FACE_DOWN;
                    }
                    if (occupancy[gridIndex(cx, cy + 1, cz)] == 0) {
                        mask |= FACE_UP;
                    }
                    if (occupancy[gridIndex(cx, cy, cz - 1)] == 0) {
                        mask |= FACE_NORTH;
                    }
                    if (occupancy[gridIndex(cx, cy, cz + 1)] == 0) {
                        mask |= FACE_SOUTH;
                    }
                    if (occupancy[gridIndex(cx - 1, cy, cz)] == 0) {
                        mask |= FACE_WEST;
                    }
                    if (occupancy[gridIndex(cx + 1, cy, cz)] == 0) {
                        mask |= FACE_EAST;
                    }
                    out[cell] = (byte) mask;
                }
            }
        }
        return opaqueCount;
    }

    public static int nativeFaceMask(ByteBuffer occupancy, ByteBuffer out) {
        return FerrumNative.cubicFaceMask(occupancy, out);
    }
}
