package com.kevinxu.rimlight.scan

import kotlin.test.Test
import kotlin.test.assertEquals

class ProductTest {
    @Test
    fun theSystemMultipliesAsALoopDoes() {
        val multiply = systemProduct ?: return
        val left = FloatArray(4 * 3) { (it * 7 % 11) - 5f }
        val right = Array(3) { row -> FloatArray(5) { (row * 5 + it) * 0.25f - 1 } }
        val result = multiply(left, right, 5)
        assertEquals(4, result.size)
        for (m in 0 until 4) for (n in 0 until 5) {
            assertEquals((0 until 3).sumOf { (left[m * 3 + it] * right[it][n]).toDouble() }.toFloat(), result[m][n], 1e-5f, "at $m, $n")
        }
    }
}
