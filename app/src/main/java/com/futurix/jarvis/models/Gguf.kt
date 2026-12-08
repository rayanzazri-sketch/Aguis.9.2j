package com.futurix.jarvis.models

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufInfo(val architecture: String?, val name: String?, val sizeLabel: String?,
                    val quantization: String?, val contextLength: Long?)

/** Streaming GGUF v2/v3 metadata reader (does not load tensors). */
object GgufReader {
    private val QUANT = mapOf(0 to "F32", 1 to "F16", 2 to "Q4_0", 3 to "Q4_1", 7 to "Q8_0", 8 to "Q5_0", 9 to "Q5_1",
        10 to "Q2_K", 11 to "Q3_K_S", 12 to "Q3_K_M", 13 to "Q3_K_L", 14 to "Q4_K_S", 15 to "Q4_K_M",
        16 to "Q5_K_S", 17 to "Q5_K_M", 18 to "Q6_K")

    fun read(input: InputStream): GgufInfo {
        val inp = BufferedInputStream(input, 1 shl 16)
        fun bytes(n: Int): ByteArray {
            val b = ByteArray(n); var o = 0
            while (o < n) { val r = inp.read(b, o, n - o); if (r < 0) throw IOException("Unexpected end of file"); o += r }
            return b
        }
        fun buf(n: Int) = ByteBuffer.wrap(bytes(n)).order(ByteOrder.LITTLE_ENDIAN)
        fun u32() = buf(4).int.toLong() and 0xFFFFFFFFL
        fun u64() = buf(8).long
        fun skip(n: Long) {
            var left = n
            while (left > 0) { val s = inp.skip(left); if (s <= 0) { if (inp.read() < 0) throw IOException("EOF"); left-- } else left -= s }
        }
        fun str(): String { val len = u64(); if (len !in 0..1_000_000) throw IOException("Bad string"); return String(bytes(len.toInt()), Charsets.UTF_8) }
        fun size(t: Int) = when (t) { 0, 1, 7 -> 1; 2, 3 -> 2; 4, 5, 6 -> 4; 10, 11, 12 -> 8; else -> throw IOException("Bad type $t") }
        fun skipValue(t: Int) {
            when (t) {
                8 -> skip(u64())
                9 -> { val et = u32().toInt(); val n = u64()
                    if (et == 8) for (i in 0 until n) skip(u64()) else skip(n * size(et)) }
                else -> skip(size(t).toLong())
            }
        }
        fun scalar(t: Int): Long = when (t) {
            0, 1, 7 -> bytes(1)[0].toLong() and 0xFF
            2, 3 -> buf(2).short.toLong() and 0xFFFF
            4, 5 -> u32()
            else -> u64()
        }
        if (String(bytes(4), Charsets.US_ASCII) != "GGUF") throw IOException("Not a GGUF file")
        val version = u32(); if (version !in 2..3) throw IOException("Unsupported GGUF version $version")
        u64(); val kv = u64()
        var arch: String? = null; var name: String? = null; var label: String? = null
        var ft: Long? = null; var ctx: Long? = null
        for (i in 0 until kv) {
            val key = str(); val t = u32().toInt()
            when {
                key == "general.architecture" && t == 8 -> arch = str()
                key == "general.name" && t == 8 -> name = str()
                key == "general.size_label" && t == 8 -> label = str()
                key == "general.file_type" && t in intArrayOf(4, 5) -> ft = scalar(t)
                key.endsWith(".context_length") && t in intArrayOf(4, 5, 10, 11) -> ctx = scalar(t)
                else -> skipValue(t)
            }
        }
        return GgufInfo(arch, name, label, ft?.let { QUANT[it.toInt()] ?: "type $it" }, ctx)
    }
}
