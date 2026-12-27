package com.iannox.kibo

/** Pictures of one size that follow each other every [stepMs], as opaque colors. */
internal class Frames(val width: Int, val height: Int, val stepMs: Int, val pixels: List<IntArray>)
