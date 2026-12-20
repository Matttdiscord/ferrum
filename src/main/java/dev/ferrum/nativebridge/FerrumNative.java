package dev.ferrum.nativebridge;

import java.nio.ByteBuffer;

public final class FerrumNative {
    private FerrumNative() {
    }

    public static native String nativeVersion();

    // biomes: 12^3 shorts, bias: 12^3 * 3 shorts, uniform: 12^3 bytes
    public static native int biomeSnapshot(ByteBuffer biomes, ByteBuffer bias, ByteBuffer uniform,
                                           int blockX, int blockY, int blockZ,
                                           int minX, int minY, int minZ,
                                           int maxX, int maxY, int maxZ,
                                           int blendRadius);

    public static native int biomeFillSlice(int relY, ByteBuffer palette, ByteBuffer out);

    // centroids: count * 3 floats, out: count sorted quad indices
    public static native int translucentSort(ByteBuffer centroids, int count,
                                             float camX, float camY, float camZ,
                                             ByteBuffer out);

    // occupancy: 18^3 bytes, out: 16^3 face masks
    public static native int cubicFaceMask(ByteBuffer occupancy, ByteBuffer out);

    public static native long smoothLightFace(int centerBase, int centerPos,
                                              int side0, int side1, int side2, int side3,
                                              int corner02, int corner03, int corner12, int corner13,
                                              int directionOrdinal, float shade, ByteBuffer out);
}
