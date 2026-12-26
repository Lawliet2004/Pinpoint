package com.pinpoint.app.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class VectorMathTest {

    @Test
    fun truncateAndNormalizeProducesUnitVector() {
        val raw = floatArrayOf(3f, 4f, 10f, 20f)
        val truncated = VectorMath.truncateAndNormalize(raw, targetDim = 2)

        assertEquals(2, truncated.size)
        assertEquals(0.6f, truncated[0], 1e-5f)
        assertEquals(0.8f, truncated[1], 1e-5f)

        val norm = sqrt(truncated.sumOf { (it * it).toDouble() }).toFloat()
        assertEquals(1f, norm, 1e-5f)
    }

    @Test
    fun roundTripLittleEndianSerialization() {
        val original = floatArrayOf(-0.25f, 0.0f, 0.5f, 0.875f)
        val bytes = VectorMath.toLittleEndianBytes(original)
        val restored = VectorMath.fromLittleEndianBytes(bytes)

        assertEquals(original.size, restored.size)
        for (i in original.indices) {
            assertEquals(original[i], restored[i], 0f)
        }
    }

    @Test
    fun cosineSimilarityViaDotProductMatchesExpectedOrdering() {
        val a = VectorMath.truncateAndNormalize(floatArrayOf(1f, 0f, 0f), 3)
        val close = VectorMath.truncateAndNormalize(floatArrayOf(0.9f, 0.1f, 0f), 3)
        val orthogonal = VectorMath.truncateAndNormalize(floatArrayOf(0f, 1f, 0f), 3)

        assertTrue(VectorMath.dotProduct(a, close) > VectorMath.dotProduct(a, orthogonal))
        assertEquals(0f, VectorMath.dotProduct(a, orthogonal), 1e-5f)
    }
}
