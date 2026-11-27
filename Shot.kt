package mod.club

import android.content.Context
import android.graphics.*
import android.text.*
import java.io.File

object Shot {
    fun save(c: Context, id: Long, name: String, body: String, footer: String, rules: String = ""): File {
        fun layout(s: String, size: Float, color: Int, bold: Boolean = false): StaticLayout {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color
                if (bold) typeface = Typeface.DEFAULT_BOLD
            }
            return StaticLayout.Builder.obtain(s, 0, s.length, p, 960).build()
        }
        val bad = rules.isNotBlank()
        val parts = mutableListOf(layout(name, 42f, 0xFF2A7AB8.toInt(), true),
            layout(body.ifEmpty { "—" }, 40f, Color.BLACK))
        if (bad) parts += layout(rules.lines().filter { it.isNotBlank() }.joinToString("\n") { "⚠ $it" },
            34f, 0xFFC62828.toInt(), true)
        parts += layout(footer, 30f, 0xFF666666.toInt())
        val h = parts.sumOf { it.height + 24 } + 96
        val bmp = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(0xFFCFE3C8.toInt())
        cv.drawRoundRect(24f, 24f, 1056f, h - 24f, 32f, 32f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (bad) 0xFFFFE3E3.toInt() else Color.WHITE })
        if (bad) cv.drawRoundRect(24f, 24f, 1056f, h - 24f, 32f, 32f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 6f; color = 0xFFC62828.toInt()
        })
        cv.translate(60f, 60f)
        for (l in parts) { l.draw(cv); cv.translate(0f, l.height + 24f) }
        val dir = File(c.filesDir, "shots").apply { mkdirs() }
        val f = File(dir, "${System.currentTimeMillis()}_$id.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }
}
