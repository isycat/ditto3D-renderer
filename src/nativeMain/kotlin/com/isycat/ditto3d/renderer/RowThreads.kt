package com.isycat.ditto3d.renderer

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker

/** Splits work on many texels between threads. They start with the first work that is worth it. */
@OptIn(ObsoleteWorkersApi::class)
internal class RowThreads : AutoCloseable {
    private var workers: List<Worker> = emptyList()

    /** Calls [work] with parts of the rows of [area], from a first row until a last one, and returns when all are done. */
    fun each(area: Area, work: (top: Int, bottom: Int) -> Unit) {
        val parts = (area.texels / TEXELS_WORTH_A_THREAD).coerceAtMost(minOf(THREADS, area.height).toLong()).toInt()
        if (parts < 2) return work(area.y, area.bottom)
        if (workers.isEmpty()) workers = List(THREADS - 1) { Worker.start(name = "texture levels $it") }

        fun row(part: Int) = area.y + (area.height.toLong() * part / parts).toInt()
        val others = (1 until parts).map { part ->
            workers[part - 1].execute(TransferMode.SAFE, { { work(row(part), row(part + 1)) } }) { it() }
        }
        work(area.y, row(1))
        others.forEach { it.result }
    }

    override fun close() {
        workers.forEach { it.requestTermination().result }
        workers = emptyList()
    }

    private companion object {
        const val TEXELS_WORTH_A_THREAD = 1L shl 16

        @OptIn(ExperimentalNativeApi::class)
        val THREADS = Platform.getAvailableProcessors().coerceIn(1, 8)
    }
}
