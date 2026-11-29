package com.example.soundsticker

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Builds an animated WebP by muxing single-frame lossy WebP files produced by
 * Bitmap.compress(). Implements the RIFF/VP8X/ANIM/ANMF layout of the WebP spec.
 */
object WebpAnim {

    private fun u16(o: ByteArrayOutputStream, v: Int) {
        o.write(v and 0xFF); o.write((v shr 8) and 0xFF)
    }

    private fun u24(o: ByteArrayOutputStream, v: Int) {
        o.write(v and 0xFF); o.write((v shr 8) and 0xFF); o.write((v shr 16) and 0xFF)
    }

    private fun u32(o: ByteArrayOutputStream, v: Int) {
        o.write(v and 0xFF); o.write((v shr 8) and 0xFF)
        o.write((v shr 16) and 0xFF); o.write((v shr 24) and 0xFF)
    }

    private fun readU32(b: ByteArray, p: Int): Int =
        (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or
            ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)

    private fun tag(b: ByteArray, p: Int): String = String(b, p, 4, Charsets.US_ASCII)

    private fun writeTag(o: ByteArrayOutputStream, t: String) = o.write(t.toByteArray(Charsets.US_ASCII))

    /** Returns the frame's image chunks (ALPH?, VP8/VP8L) and whether an alpha chunk exists. */
    private fun frameChunks(webp: ByteArray): Pair<ByteArray, Boolean> {
        if (webp.size < 20 || tag(webp, 0) != "RIFF" || tag(webp, 8) != "WEBP") {
            throw IOException("Encoder produced an invalid WebP frame")
        }
        val out = ByteArrayOutputStream()
        var hasAlpha = false
        var hasImage = false
        var pos = 12
        while (pos + 8 <= webp.size) {
            val t = tag(webp, pos)
            val len = readU32(webp, pos + 4)
            if (len < 0 || pos + 8 + len > webp.size) throw IOException("Corrupt WebP frame")
            if (t == "ALPH" || t == "VP8 " || t == "VP8L") {
                writeTag(out, t)
                u32(out, len)
                out.write(webp, pos + 8, len)
                if ((len and 1) == 1) out.write(0)
                if (t == "ALPH") hasAlpha = true else hasImage = true
            }
            pos += 8 + len + (len and 1)
        }
        if (!hasImage) throw IOException("No image data in WebP frame")
        return Pair(out.toByteArray(), hasAlpha)
    }

    fun mux(frames: List<ByteArray>, durationsMs: List<Int>, width: Int, height: Int): ByteArray {
        require(frames.isNotEmpty() && frames.size == durationsMs.size)
        val body = ByteArrayOutputStream()
        var anyAlpha = false

        val anmfs = ByteArrayOutputStream()
        for (i in frames.indices) {
            val (payload, alpha) = frameChunks(frames[i])
            if (alpha) anyAlpha = true
            val data = ByteArrayOutputStream()
            u24(data, 0)                 // frame X / 2
            u24(data, 0)                 // frame Y / 2
            u24(data, width - 1)
            u24(data, height - 1)
            u24(data, durationsMs[i])
            data.write(0x02)             // no blend, no dispose
            data.write(payload)
            val d = data.toByteArray()
            writeTag(anmfs, "ANMF")
            u32(anmfs, d.size)
            anmfs.write(d)
            if ((d.size and 1) == 1) anmfs.write(0)
        }

        // VP8X
        writeTag(body, "VP8X")
        u32(body, 10)
        body.write(0x02 or (if (anyAlpha) 0x10 else 0))
        u24(body, 0)
        u24(body, width - 1)
        u24(body, height - 1)

        // ANIM: background colour (transparent), loop forever
        writeTag(body, "ANIM")
        u32(body, 6)
        u32(body, 0)
        u16(body, 0)

        body.write(anmfs.toByteArray())

        val out = ByteArrayOutputStream()
        writeTag(out, "RIFF")
        u32(out, 4 + body.size())
        writeTag(out, "WEBP")
        out.write(body.toByteArray())
        return out.toByteArray()
    }
}
