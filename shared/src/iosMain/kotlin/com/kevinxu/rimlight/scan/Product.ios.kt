package com.kevinxu.rimlight.scan

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Accelerate.vDSP_mmul

/** Kotlin's own loops take several times as long here, as they check every single index. */
@OptIn(ExperimentalForeignApi::class)
internal actual val systemProduct: ((left: FloatArray, right: Array<FloatArray>, size: Int) -> Array<FloatArray>)? = { left, right, size ->
    val rows = left.size / right.size
    val columns = FloatArray(right.size * size)
    for (i in right.indices) right[i].copyInto(columns, i * size)
    val result = FloatArray(rows * size)
    left.usePinned { a ->
        columns.usePinned { b ->
            result.usePinned { c ->
                vDSP_mmul(a.addressOf(0), 1, b.addressOf(0), 1, c.addressOf(0), 1, rows.toULong(), size.toULong(), right.size.toULong())
            }
        }
    }
    Array(rows) { result.copyOfRange(it * size, (it + 1) * size) }
}
