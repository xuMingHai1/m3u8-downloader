// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

// 所有任务共用一个计数器。在解压、解密前计数，包含重试时重复接收的字节。
internal class TransferMeter(private var lastSample: Long = System.nanoTime()) {
    private val received = AtomicLong()
    private var sampledBytes = 0L
    val totalBytes: Long get() = received.get()

    fun track(input: InputStream): InputStream = object : FilterInputStream(input) {
        override fun read(): Int = super.read().also { if (it >= 0) received.incrementAndGet() }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, length).also { if (it > 0) received.addAndGet(it.toLong()) }
    }

    // 由底栏单独采样，用实际间隔修正界面调度延迟。
    fun sampleBitsPerSecond(now: Long = System.nanoTime()): Double {
        val elapsed = now - lastSample
        if (elapsed <= 0) return 0.0
        lastSample = now
        val total = totalBytes
        val bytes = total - sampledBytes
        sampledBytes = total
        return bytes * 8e9 / elapsed
    }
}
