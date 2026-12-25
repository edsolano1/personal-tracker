package com.edsolano.tracker.widget

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Base64
import com.edsolano.tracker.R
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

/** Dark glass with white words on a dark wallpaper, white glass with dark words on a light one. */
class WidgetLook(val light: Boolean) {
    val glass = if (light) R.drawable.widget_bg_light else R.drawable.widget_bg_dark
    val card = if (light) 0xFFFFFFFF.toInt() else 0xFF1A1F1C.toInt()
    val ink = if (light) 0xFF15201A.toInt() else 0xFFFFFFFF.toInt()
    val muted = if (light) 0xFF5D6A62.toInt() else 0xFFB4BFB8.toInt()
    val plus = if (light) 0xFF1F6E48.toInt() else 0xFF7BDCA6.toInt()
    val minus = if (light) 0xFFB3261E.toInt() else 0xFFFF9C92.toInt()

    companion object {
        fun of(c: Context) = WidgetLook(
            runCatching {
                val hints = WallpaperManager.getInstance(c).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.colorHints ?: 0
                hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            }.getOrDefault(false),
        )
    }
}

/** The stores' pictures, kept on the phone by store name. The page sends most of them; the bank's come from its picture host. */
object WidgetPics {
    private const val SIDE = 96
    private const val HOST = ".plaid.com"

    private fun file(c: Context, name: String) =
        File(File(c.filesDir, "store-pics").apply { mkdirs() }, "%08x.png".format(name.lowercase().hashCode()))

    /** Keeps the pictures that came with the page's last few. [changed] runs when a new one lands. */
    fun save(c: Context, list: JSONArray, changed: () -> Unit) {
        val fetch = mutableListOf<Pair<File, String>>()
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            val f = file(c, o.getString("m"))
            val pic = o.optString("pic")
            when {
                pic.startsWith("data:image/png;base64,") -> runCatching {
                    val b = Base64.decode(pic.substringAfter(','), Base64.DEFAULT)
                    if (!f.exists() || !f.readBytes().contentEquals(b)) f.writeBytes(b)
                }
                pic.startsWith("https://") && !f.exists() -> fetch += f to pic
            }
        }
        trim(c)
        if (fetch.isEmpty()) return
        thread(name = "store-pics") {
            val got = fetch.count { (f, url) -> runCatching { download(f, url) }.getOrDefault(false) }
            if (got > 0) changed()
        }
    }

    /** Only the last few stores matter, so the folder stays small. */
    private fun trim(c: Context) {
        File(c.filesDir, "store-pics").listFiles()?.sortedByDescending { it.lastModified() }?.drop(60)?.forEach { it.delete() }
    }

    private fun download(f: File, url: String): Boolean {
        val u = URL(url)
        if (!u.host.endsWith(HOST)) return false
        val con = (u.openConnection() as HttpsURLConnection).apply { connectTimeout = 8000; readTimeout = 8000; instanceFollowRedirects = false }
        try {
            if (con.responseCode != 200 || con.contentLength > 600_000) return false
            val raw = BitmapFactory.decodeStream(con.inputStream) ?: return false
            val out = ByteArrayOutputStream()
            Bitmap.createScaledBitmap(raw, SIDE, SIDE, true).compress(Bitmap.CompressFormat.PNG, 100, out)
            f.writeBytes(out.toByteArray())
            return true
        } finally {
            con.disconnect()
        }
    }

    private val TILES = intArrayOf(0xFF1F6E48.toInt(), 0xFF3E6FD8.toInt(), 0xFF7A4FC9.toInt(), 0xFFC2387A.toInt(), 0xFF127A86.toInt(), 0xFF8A560C.toInt())

    /** A rounded square: the store's picture, or its first letter when there isn't one. */
    fun tile(c: Context, name: String): Bitmap {
        val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val r = SIDE * .29f
        val pic = file(c, name).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        if (pic != null) {
            p.color = 0xFFFFFFFF.toInt()
            canvas.drawRoundRect(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), r, r, p)
            p.shader = BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(SIDE / pic.width.toFloat(), SIDE / pic.height.toFloat()) })
            }
            canvas.drawRoundRect(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), r, r, p)
        } else {
            p.color = TILES[Math.floorMod(name.lowercase().hashCode(), TILES.size)]
            canvas.drawRoundRect(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), r, r, p)
            p.color = 0xFFFFFFFF.toInt()
            p.textSize = SIDE * .5f
            p.textAlign = Paint.Align.CENTER
            p.typeface = Typeface.create(Typeface.DEFAULT, 700, false)
            canvas.drawText(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "$", SIDE / 2f, SIDE / 2f - (p.ascent() + p.descent()) / 2, p)
        }
        return out
    }
}
