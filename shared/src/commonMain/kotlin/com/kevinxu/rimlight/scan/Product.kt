package com.kevinxu.rimlight.scan

/**
 * Multiplies matrices: the left one has all its rows one after another, the right one is a list of rows with as many
 * values each as the last parameter says, and so is the result. Null where the system has nothing that beats a loop.
 */
internal expect val systemProduct: ((left: FloatArray, right: Array<FloatArray>, size: Int) -> Array<FloatArray>)?
