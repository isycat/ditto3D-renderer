package com.isycat.ditto3d.renderer

/**
 * Memory that belongs to someone else, such as a mesh library, and that the renderer reads without copying it first.
 *
 * It is read only during the call it is passed to.
 */
public expect class MemoryView {
    public val bytes: Long
}
