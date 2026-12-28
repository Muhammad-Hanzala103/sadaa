package io.github.muhammadhanzala103.sadaa.engine

import java.io.IOException

/**
 * The Rust library in `engine/`. Every function throws [IOException] when something goes wrong.
 * A handle must be closed exactly once and never be used afterwards.
 */
object Native {
    init {
        System.loadLibrary("sadaa_engine")
    }

    fun interface Progress {
        /** Gets values from 0 to 1. Returning false stops the work. */
        fun onProgress(part: Float): Boolean
    }

    external fun opusVersion(): String

    /** Values that [recorderWrite] puts into its status array. */
    const val STATUS_SIZE = 7

    external fun recorderCreate(config: String, target: String, original: String?): Long
    external fun recorderWrite(handle: Long, samples: FloatArray, count: Int, status: FloatArray): Long
    external fun recorderBytes(handle: Long): Long
    external fun recorderSetFilters(handle: Long, filters: String)
    external fun recorderFinish(handle: Long, waveform: String): Long

    external fun repair(file: String): Long
    external fun analyze(file: String, waveform: String): Long
    external fun copyPart(source: String, target: String, startMs: Long, endMs: Long, title: String): Long
    external fun render(job: String, target: String, waveform: String, listener: Progress): Long

    external fun playerOpen(file: String): Long
    external fun playerChannels(handle: Long): Int
    external fun playerLengthMs(handle: Long): Long
    external fun playerPositionMs(handle: Long): Long
    external fun playerSeek(handle: Long, ms: Long)
    external fun playerSetFilters(handle: Long, filters: String)
    external fun playerRead(handle: Long, out: FloatArray): Int
    external fun playerClose(handle: Long)

    external fun shrinkWaveform(peaks: ByteArray, bars: Int, out: FloatArray): Boolean
}
