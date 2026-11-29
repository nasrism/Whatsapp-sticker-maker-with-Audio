package com.example.soundsticker

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

class PackActivity : AppCompatActivity() {

    private lateinit var pack: Pack
    private lateinit var status: TextView
    private lateinit var adapter: StickerAdapter
    private val exec = Executors.newSingleThreadExecutor()
    private var player: MediaPlayer? = null
    private var pendingAudioIdx = -1
    private var busy: AlertDialog? = null

    private val pickMedia =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) addSticker(uri)
        }

    private val pickAudio =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) attachAudio(uri)
        }

    private val waLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val err = res.data?.getStringExtra("validation_error")
            if (err != null) {
                showMessage("WhatsApp rejected the pack:\n$err")
            } else if (res.resultCode == RESULT_OK) {
                toast("Sticker pack added to WhatsApp!")
            }
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id")
        val loaded = if (id != null) PackStore.load(this, id) else null
        if (loaded == null) {
            finish()
            return
        }
        pack = loaded
        pendingAudioIdx = savedInstanceState?.getInt("pendingAudioIdx", -1) ?: -1
        title = pack.name

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        status = TextView(this).apply { setPadding(dp(4), dp(4), dp(4), dp(8)) }
        val addBtn = Button(this).apply {
            text = if (pack.animated) "＋ Add sticker from video" else "＋ Add sticker from image"
            setOnClickListener {
                pickMedia.launch(if (pack.animated) "video/*" else "image/*")
            }
        }
        val waBtn = Button(this).apply {
            text = "Add pack to WhatsApp"
            setOnClickListener { addToWhatsApp() }
        }
        val list = ListView(this)
        adapter = StickerAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ ->
            val s = pack.stickers[pos]
            if (s.audio != null) playSound(s) else showStickerMenu(pos)
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            showStickerMenu(pos)
            true
        }
        root.addView(status)
        root.addView(addBtn)
        root.addView(waBtn)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("pendingAudioIdx", pendingAudioIdx)
    }

    override fun onDestroy() {
        super.onDestroy()
        player?.release()
        player = null
        busy?.dismiss()
        busy = null
        exec.shutdown()
    }

    private fun refresh() {
        status.text = "${pack.stickers.size} stickers (WhatsApp needs 3 to 30) · " +
            (if (pack.animated) "animated" else "static") +
            "\nTap a sticker with a 🔊 to hear it · hold for options"
        adapter.notifyDataSetChanged()
    }

    // ---------- adding stickers ----------

    private fun addSticker(uri: Uri) {
        val snap = pack
        if (snap.stickers.size >= 30) {
            toast("A pack can hold at most 30 stickers.")
            return
        }
        showBusy("Converting… this can take up to a minute")
        val app = applicationContext
        exec.execute {
            try {
                val built = if (snap.animated) StickerBuilder.fromVideo(app, uri)
                else StickerBuilder.fromImage(app, uri)
                val dir = PackStore.dir(app, snap.id)
                val base = "s" + System.currentTimeMillis()
                File(dir, "$base.webp").writeBytes(built.bytes)
                File(dir, "${base}_t.png").outputStream().use {
                    built.thumb.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                val trayFile = File(dir, "tray.png")
                if (!trayFile.exists()) {
                    val tray = Bitmap.createScaledBitmap(built.thumb, 96, 96, true)
                    trayFile.outputStream().use { tray.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    tray.recycle()
                }
                built.thumb.recycle()
                val updated = PackStore.update(app, snap.id) { p ->
                    p.stickers.add(Sticker("$base.webp", "${base}_t.png", listOf("😀"), null))
                    if (p.tray.isEmpty()) p.tray = "tray.png"
                }
                runOnUiThread {
                    hideBusy()
                    if (updated != null) pack = updated
                    refresh()
                }
            } catch (t: Throwable) {
                val msg = if (t is OutOfMemoryError) "Not enough memory. Try a shorter video."
                else (t.message ?: t.javaClass.simpleName)
                runOnUiThread {
                    hideBusy()
                    showMessage("Could not add sticker:\n$msg")
                }
            }
        }
    }

    // ---------- sticker menu ----------

    private fun showStickerMenu(pos: Int) {
        if (pos !in pack.stickers.indices) return
        val s = pack.stickers[pos]
        val items = ArrayList<String>()
        items.add("Edit emojis")
        if (s.audio != null) {
            items.add("Play sound")
            items.add("Replace sound")
            items.add("Remove sound")
        } else {
            items.add("Attach sound")
        }
        items.add("Delete sticker")
        AlertDialog.Builder(this)
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    "Edit emojis" -> editEmojis(pos)
                    "Play sound" -> playSound(s)
                    "Replace sound", "Attach sound" -> {
                        pendingAudioIdx = pos
                        pickAudio.launch("audio/*")
                    }
                    "Remove sound" -> removeSound(s)
                    "Delete sticker" -> deleteSticker(s)
                }
            }
            .show()
    }

    private fun editEmojis(pos: Int) {
        val s = pack.stickers[pos]
        val input = EditText(this).apply {
            setText(s.emojis.joinToString(" "))
            hint = "1 to 3 emojis separated by spaces"
        }
        val box = LinearLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle("Emojis (1 to 3, separated by spaces)")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val list = input.text.toString().split(Regex("[\\s,]+")).filter { it.isNotBlank() }.take(3)
                if (list.isEmpty()) {
                    toast("Enter at least one emoji")
                } else {
                    val updated = PackStore.update(this, pack.id) { p ->
                        val i = p.stickers.indexOfFirst { it.file == s.file }
                        if (i >= 0) p.stickers[i] = p.stickers[i].copy(emojis = list)
                    }
                    if (updated != null) pack = updated
                    refresh()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteSticker(s: Sticker) {
        val dir = PackStore.dir(this, pack.id)
        val updated = PackStore.update(this, pack.id) { p ->
            p.stickers.removeAll { it.file == s.file }
        }
        File(dir, s.file).delete()
        File(dir, s.thumb).delete()
        s.audio?.let { File(dir, it).delete() }
        if (updated != null) pack = updated
        refresh()
    }

    private fun removeSound(s: Sticker) {
        val dir = PackStore.dir(this, pack.id)
        val updated = PackStore.update(this, pack.id) { p ->
            val i = p.stickers.indexOfFirst { it.file == s.file }
            if (i >= 0) p.stickers[i] = p.stickers[i].copy(audio = null)
        }
        s.audio?.let { File(dir, it).delete() }
        if (updated != null) pack = updated
        refresh()
    }

    // ---------- audio ----------

    private fun attachAudio(uri: Uri) {
        val idx = pendingAudioIdx
        val snap = pack
        if (idx !in snap.stickers.indices) return
        val targetFile = snap.stickers[idx].file
        val app = applicationContext
        showBusy("Saving sound…")
        exec.execute {
            try {
                val dir = PackStore.dir(app, snap.id)
                val name = "a" + System.currentTimeMillis() + ".audio"
                val ins = app.contentResolver.openInputStream(uri) ?: throw IOException("Cannot read audio file")
                ins.use { i -> File(dir, name).outputStream().use { o -> i.copyTo(o) } }
                var oldAudio: String? = null
                val updated = PackStore.update(app, snap.id) { p ->
                    val i = p.stickers.indexOfFirst { it.file == targetFile }
                    if (i >= 0) {
                        oldAudio = p.stickers[i].audio
                        p.stickers[i] = p.stickers[i].copy(audio = name)
                    }
                }
                oldAudio?.let { File(dir, it).delete() }
                runOnUiThread {
                    hideBusy()
                    if (updated != null) pack = updated
                    refresh()
                }
            } catch (t: Throwable) {
                runOnUiThread {
                    hideBusy()
                    showMessage("Could not save sound:\n${t.message ?: t.javaClass.simpleName}")
                }
            }
        }
    }

    private fun playSound(s: Sticker) {
        val a = s.audio ?: return
        val f = File(PackStore.dir(this, pack.id), a)
        if (!f.isFile) {
            toast("Sound file missing")
            return
        }
        player?.release()
        player = null
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setDataSource(f.path)
            mp.setOnPreparedListener { it.start() }
            mp.setOnCompletionListener {
                it.release()
                if (player === it) player = null
            }
            mp.setOnErrorListener { m, _, _ ->
                m.release()
                if (player === m) player = null
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            player?.release()
            player = null
            toast("Cannot play this audio file")
        }
    }

    // ---------- WhatsApp ----------

    private fun addToWhatsApp() {
        val p = pack
        if (p.stickers.size < 3) {
            showMessage("WhatsApp requires at least 3 stickers in a pack. You have ${p.stickers.size}.")
            return
        }
        if (p.stickers.size > 30) {
            showMessage("WhatsApp allows at most 30 stickers per pack.")
            return
        }
        val authority = StickerProvider.authority(this)
        val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK")
        intent.putExtra("sticker_pack_id", p.id)
        intent.putExtra("sticker_pack_authority", authority)
        intent.putExtra("sticker_pack_name", p.name)
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            intent.setPackage(pkg)
            if (intent.resolveActivity(packageManager) != null) {
                try {
                    waLauncher.launch(intent)
                    return
                } catch (e: ActivityNotFoundException) {
                }
            }
        }
        showMessage("WhatsApp was not found, or your version does not support third-party sticker packs. Install or update WhatsApp and try again.")
    }

    // ---------- helpers ----------

    private fun showBusy(msg: String) {
        hideBusy()
        busy = AlertDialog.Builder(this).setMessage(msg).setCancelable(false).create()
        busy?.show()
    }

    private fun hideBusy() {
        busy?.dismiss()
        busy = null
    }

    private fun showMessage(msg: String) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show()
    }

    private inner class StickerAdapter : BaseAdapter() {
        override fun getCount() = pack.stickers.size
        override fun getItem(position: Int): Any = pack.stickers[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val s = pack.stickers[position]
            val ctx = this@PackActivity
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }
            val img = ImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
                scaleType = ImageView.ScaleType.FIT_CENTER
                val bmp = BitmapFactory.decodeFile(File(PackStore.dir(ctx, pack.id), s.thumb).path)
                if (bmp != null) setImageBitmap(bmp)
            }
            val tv = TextView(ctx).apply {
                text = s.emojis.joinToString(" ") + if (s.audio != null) "   🔊 sound attached" else "   (no sound)"
                textSize = 16f
                setPadding(dp(12), 0, 0, 0)
            }
            row.addView(img)
            row.addView(tv)
            return row
        }
    }
}
