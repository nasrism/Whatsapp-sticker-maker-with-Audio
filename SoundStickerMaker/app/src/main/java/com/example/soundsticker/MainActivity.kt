package com.example.soundsticker

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var listView: ListView
    private lateinit var empty: TextView
    private var packs: List<Pack> = emptyList()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val newBtn = Button(this).apply {
            text = "＋ New sticker pack"
            setOnClickListener { showCreateDialog() }
        }
        empty = TextView(this).apply {
            text = "No packs yet. Create one, add at least 3 stickers, then add it to WhatsApp.\n\n" +
                "Tap a sticker to hear its sound. Hold a sticker for more options.\n\n" +
                "Note: WhatsApp pack stickers are silent. Sounds play inside this app."
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }
        listView = ListView(this)
        root.addView(newBtn)
        root.addView(empty)
        root.addView(
            listView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        setContentView(root)

        listView.setOnItemClickListener { _, _, pos, _ ->
            startActivity(Intent(this, PackActivity::class.java).putExtra("id", packs[pos].id))
        }
        listView.setOnItemLongClickListener { _, _, pos, _ ->
            val p = packs[pos]
            AlertDialog.Builder(this)
                .setTitle("Delete \"${p.name}\"?")
                .setMessage("This removes the pack from this app. It does not remove it from WhatsApp.")
                .setPositiveButton("Delete") { _, _ ->
                    PackStore.delete(this, p.id)
                    refresh()
                }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        packs = PackStore.list(this)
        val labels = packs.map {
            "${it.name}\n${it.stickers.size} stickers · ${if (it.animated) "animated" else "static"}"
        }
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        empty.visibility = if (packs.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun showCreateDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        val name = EditText(this).apply { hint = "Pack name"; setSingleLine() }
        val publisher = EditText(this).apply { hint = "Publisher / your name"; setSingleLine() }
        val animated = CheckBox(this).apply { text = "Animated pack (made from videos)"; isChecked = true }
        box.addView(name)
        box.addView(publisher)
        box.addView(animated)

        AlertDialog.Builder(this)
            .setTitle("New sticker pack")
            .setView(box)
            .setPositiveButton("Create") { _, _ ->
                val n = name.text.toString().trim()
                val pub = publisher.text.toString().trim().ifEmpty { "Me" }
                if (n.isEmpty()) {
                    Toast.makeText(this, "Please enter a pack name", Toast.LENGTH_SHORT).show()
                } else {
                    val p = Pack(
                        id = "pack_" + System.currentTimeMillis(),
                        name = n.take(60),
                        publisher = pub.take(60),
                        tray = "",
                        version = 1,
                        animated = animated.isChecked,
                        stickers = mutableListOf()
                    )
                    PackStore.save(this, p)
                    refresh()
                    startActivity(Intent(this, PackActivity::class.java).putExtra("id", p.id))
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
