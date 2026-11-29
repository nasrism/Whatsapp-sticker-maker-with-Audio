package com.example.soundsticker

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/** Implements the WhatsApp third-party sticker pack ContentProvider contract. */
class StickerProvider : ContentProvider() {

    companion object {
        fun authority(ctx: Context): String = ctx.packageName + ".stickercontentprovider"

        private const val METADATA_ALL = 1
        private const val METADATA_ONE = 2
        private const val STICKERS = 3
        private const val ASSET = 4
    }

    private val matcher: UriMatcher by lazy {
        val auth = authority(context!!)
        UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(auth, "metadata", METADATA_ALL)
            addURI(auth, "metadata/*", METADATA_ONE)
            addURI(auth, "stickers/*", STICKERS)
            addURI(auth, "stickers_asset/*/*", ASSET)
        }
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        return when (matcher.match(uri)) {
            METADATA_ALL -> packsCursor(PackStore.list(ctx))
            METADATA_ONE -> packsCursor(listOfNotNull(PackStore.load(ctx, uri.lastPathSegment ?: "")))
            STICKERS -> stickersCursor(PackStore.load(ctx, uri.lastPathSegment ?: ""))
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
    }

    private fun packsCursor(packs: List<Pack>): Cursor {
        val c = MatrixCursor(
            arrayOf(
                "sticker_pack_identifier",
                "sticker_pack_name",
                "sticker_pack_publisher",
                "sticker_pack_icon",
                "android_play_store_link",
                "ios_app_download_link",
                "sticker_pack_publisher_email",
                "sticker_pack_publisher_website",
                "sticker_pack_privacy_policy_website",
                "sticker_pack_license_agreement_website",
                "image_data_version",
                "whatsapp_will_not_cache_stickers",
                "animated_sticker_pack"
            )
        )
        for (p in packs) {
            c.addRow(
                arrayOf<Any?>(
                    p.id, p.name, p.publisher, p.tray,
                    "", "", "", "", "", "",
                    p.version.toString(),
                    0,
                    if (p.animated) 1 else 0
                )
            )
        }
        return c
    }

    private fun stickersCursor(pack: Pack?): Cursor {
        val c = MatrixCursor(arrayOf("sticker_file_name", "sticker_emoji", "sticker_accessibility_text"))
        if (pack != null) {
            for (s in pack.stickers) {
                c.addRow(
                    arrayOf<Any?>(
                        s.file,
                        s.emojis.joinToString(","),
                        if (pack.animated) "Animated sticker" else "Sticker"
                    )
                )
            }
        }
        return c
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        val ctx = context ?: return null
        if (matcher.match(uri) != ASSET) throw FileNotFoundException("Unknown URI: $uri")
        val seg = uri.pathSegments
        val packDir = PackStore.dir(ctx, seg[1])
        val name = seg[2]
        if (!(name.endsWith(".webp") || name.endsWith(".png"))) throw FileNotFoundException(uri.toString())
        val f = File(packDir, name)
        if (!f.isFile || !f.canonicalPath.startsWith(packDir.canonicalPath + File.separator)) {
            throw FileNotFoundException(uri.toString())
        }
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        return AssetFileDescriptor(pfd, 0, f.length())
    }

    override fun getType(uri: Uri): String? {
        val auth = context?.let { authority(it) } ?: return null
        return when (matcher.match(uri)) {
            METADATA_ALL -> "vnd.android.cursor.dir/vnd.$auth.metadata"
            METADATA_ONE -> "vnd.android.cursor.item/vnd.$auth.metadata"
            STICKERS -> "vnd.android.cursor.dir/vnd.$auth.stickers"
            ASSET -> if ((uri.lastPathSegment ?: "").endsWith(".png")) "image/png" else "image/webp"
            else -> null
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?
    ): Int = throw UnsupportedOperationException()
}
