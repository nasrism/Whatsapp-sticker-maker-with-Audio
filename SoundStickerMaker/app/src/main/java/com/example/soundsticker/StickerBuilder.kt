package com.example.soundsticker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.IOException

object StickerBuilder {
    const val SIZE = 512
    private const val MAX_ANIMATED_BYTES = 490_000   // WhatsApp limit: 500 KB
    private const val MAX_STATIC_BYTES = 98_000      // WhatsApp limit: 100 KB
    private const val FPS = 8
    private const val MAX_CLIP_MS = 6000L

    class Built(val bytes: ByteArray, val thumb: Bitmap)

    @Suppress("DEPRECATION")
    private fun webp(b: Bitmap, quality: Int): ByteArray {
        val bos = ByteArrayOutputStream()
        val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
        else Bitmap.CompressFormat.WEBP
        b.compress(fmt, quality, bos)
        return bos.toByteArray()
    }

    private fun decodeSampled(ctx: Context, uri: Uri, target: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        (ctx.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open image")).use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > target * 2 || bounds.outHeight / sample > target * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return (ctx.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open image")).use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: throw IOException("Could not read this image")
    }

    fun fromImage(ctx: Context, uri: Uri): Built {
        val src = decodeSampled(ctx, uri, SIZE)
        val canvasBmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        try {
            val scale = minOf(SIZE.toFloat() / src.width, SIZE.toFloat() / src.height)
            val w = src.width * scale
            val h = src.height * scale
            val left = (SIZE - w) / 2f
            val top = (SIZE - h) / 2f
            Canvas(canvasBmp).drawBitmap(
                src, null, RectF(left, top, left + w, top + h),
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
        } finally {
            src.recycle()
        }
        for (q in intArrayOf(90, 80, 70, 60, 50, 40, 30)) {
            val bytes = webp(canvasBmp, q)
            if (bytes.size <= MAX_STATIC_BYTES) {
                val thumb = Bitmap.createScaledBitmap(canvasBmp, 128, 128, true)
                canvasBmp.recycle()
                return Built(bytes, thumb)
            }
        }
        canvasBmp.recycle()
        throw IOException("Image is too complex to fit WhatsApp's 100 KB limit.")
    }

    fun fromVideo(ctx: Context, uri: Uri): Built {
        val frames = ArrayList<Bitmap>()
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: throw IOException("Cannot read video length")
            val clipMs = minOf(durMs, MAX_CLIP_MS)
            val count = maxOf(1, (clipMs * FPS / 1000).toInt())
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            for (i in 0 until count) {
                val tUs = i * 1_000_000L / FPS
                val raw = r.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST) ?: continue
                try {
                    val side = minOf(raw.width, raw.height)
                    val left = (raw.width - side) / 2
                    val top = (raw.height - side) / 2
                    val frame = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
                    frame.setHasAlpha(false)
                    Canvas(frame).drawBitmap(
                        raw, Rect(left, top, left + side, top + side), Rect(0, 0, SIZE, SIZE), paint
                    )
                    frames.add(frame)
                } finally {
                    raw.recycle()
                }
            }
            if (frames.size < 2) throw IOException("Video is too short or unreadable (need at least 0.5 s).")

            val frameMs = 1000 / FPS
            val attempts = listOf(1 to 80, 1 to 65, 1 to 50, 2 to 65, 2 to 50, 2 to 35, 3 to 40, 3 to 25)
            for ((step, quality) in attempts) {
                val idx = (0 until frames.size step step).toList()
                if (idx.size < 2) continue
                val encoded = idx.map { webp(frames[it], quality) }
                val out = WebpAnim.mux(encoded, idx.map { step * frameMs }, SIZE, SIZE)
                if (out.size <= MAX_ANIMATED_BYTES) {
                    val thumb = Bitmap.createScaledBitmap(frames[0], 128, 128, true)
                    return Built(out, thumb)
                }
            }
            throw IOException("Clip is too detailed to fit WhatsApp's 500 KB limit. Try a shorter or simpler video.")
        } finally {
            try { r.release() } catch (e: Exception) {}
            for (f in frames) f.recycle()
        }
    }
}
