package com.example.soundsticker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Sticker(
    val file: String,
    val thumb: String,
    val emojis: List<String>,
    val audio: String?
)

data class Pack(
    val id: String,
    var name: String,
    var publisher: String,
    var tray: String,
    var version: Int,
    val animated: Boolean,
    val stickers: MutableList<Sticker>
)

object PackStore {
    private val lock = Any()

    fun root(ctx: Context): File =
        File(ctx.applicationContext.filesDir, "packs").also { it.mkdirs() }

    fun dir(ctx: Context, id: String): File = File(root(ctx), id)

    fun list(ctx: Context): List<Pack> = synchronized(lock) {
        (root(ctx).listFiles() ?: emptyArray<File>())
            .filter { it.isDirectory }
            .mapNotNull { loadLocked(ctx, it.name) }
            .sortedBy { it.id }
    }

    fun load(ctx: Context, id: String): Pack? = synchronized(lock) { loadLocked(ctx, id) }

    fun save(ctx: Context, p: Pack) = synchronized(lock) { saveLocked(ctx, p) }

    /** Atomically load, modify, bump version and save. Returns the updated pack. */
    fun update(ctx: Context, id: String, block: (Pack) -> Unit): Pack? = synchronized(lock) {
        val p = loadLocked(ctx, id) ?: return null
        block(p)
        p.version++
        saveLocked(ctx, p)
        p
    }

    fun delete(ctx: Context, id: String) = synchronized(lock) {
        dir(ctx, id).deleteRecursively()
    }

    private fun loadLocked(ctx: Context, id: String): Pack? {
        val f = File(dir(ctx, id), "pack.json")
        if (!f.isFile) return null
        return try {
            val o = JSONObject(f.readText())
            val arr = o.getJSONArray("stickers")
            val list = mutableListOf<Sticker>()
            for (i in 0 until arr.length()) {
                val s = arr.getJSONObject(i)
                val em = s.getJSONArray("emojis")
                val emojis = (0 until em.length()).map { em.getString(it) }
                list.add(
                    Sticker(
                        s.getString("file"),
                        s.getString("thumb"),
                        emojis,
                        if (s.isNull("audio")) null else s.getString("audio")
                    )
                )
            }
            Pack(
                o.getString("id"),
                o.getString("name"),
                o.getString("publisher"),
                o.optString("tray", ""),
                o.optInt("version", 1),
                o.getBoolean("animated"),
                list
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun saveLocked(ctx: Context, p: Pack) {
        val d = dir(ctx, p.id)
        d.mkdirs()
        val o = JSONObject()
        o.put("id", p.id)
        o.put("name", p.name)
        o.put("publisher", p.publisher)
        o.put("tray", p.tray)
        o.put("version", p.version)
        o.put("animated", p.animated)
        val arr = JSONArray()
        for (s in p.stickers) {
            val so = JSONObject()
            so.put("file", s.file)
            so.put("thumb", s.thumb)
            so.put("emojis", JSONArray(s.emojis))
            so.put("audio", s.audio ?: JSONObject.NULL)
            arr.put(so)
        }
        o.put("stickers", arr)
        val tmp = File(d, "pack.json.tmp")
        tmp.writeText(o.toString())
        val dest = File(d, "pack.json")
        if (!tmp.renameTo(dest)) {
            dest.delete()
            tmp.renameTo(dest)
        }
    }
}
