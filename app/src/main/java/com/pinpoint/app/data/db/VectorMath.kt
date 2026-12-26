package com.pinpoint.app.data.db

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

object VectorMath {

    /**
     * Matryoshka Representation Learning (MRL) truncation MUST be followed by L2 renormalization
     * so inner product equals cosine similarity on the truncated subspace.
     */
    fun truncateAndNormalize(vector: FloatArray, targetDim: Int): FloatArray {
        val dim = minOf(targetDim, vector.size)
        val out = FloatArray(dim)
        var sumSq = 0.0
        for (i in 0 until dim) {
            val v = vector[i]
            out[i] = v
            sumSq += v * v
        }
        val norm = sqrt(sumSq).toFloat()
        if (norm > 1e-12f) {
            val inv = 1f / norm
            for (i in 0 until dim) out[i] *= inv
        }
        return out
    }

    /** Dot product on already L2-normalized vectors equals cosine similarity. */
    fun dotProduct(a: FloatArray, b: FloatArray): Float {
        val n = minOf(a.size, b.size)
        var sum = 0f
        for (i in 0 until n) sum += a[i] * b[i]
        return sum
    }

    fun toLittleEndianBytes(vector: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in vector) buf.putFloat(v)
        return buf.array()
    }

    fun fromLittleEndianBytes(bytes: ByteArray): FloatArray {
        val count = bytes.size / 4
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count) { buf.getFloat() }
    }
}
