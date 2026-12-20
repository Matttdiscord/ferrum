package dev.ferrum.command;

import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

final class SodiumStatsTestHelper {
    private SodiumStatsTestHelper() {
    }

    static IntBuffer indexBuffer(int count) {
        ByteBuffer bytes = ByteBuffer.allocateDirect(Math.max(1, count) * 6 * 4).order(ByteOrder.nativeOrder());
        return bytes.asIntBuffer();
    }

    static Vector3f[] centroids(int count) {
        Vector3f[] result = new Vector3f[count];
        for (int i = 0; i < count; i++) {
            result[i] = new Vector3f(i % 13, i % 7, i * 0.25f);
        }
        return result;
    }

    static Vector3f camera() {
        return new Vector3f(0, 0, 0);
    }
}
