package mod.club

import android.app.*
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.*
import android.widget.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

private class Palette(
    val dark: Boolean, val bg: Int, val surface: Int, val text: Int, val sub: Int,
    val accent: Int, val accentBg: Int, val danger: Int, val dangerBg: Int, val line: Int
)

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var pal: Palette
    private lateinit var status: TextView
    private lateinit var dot: View
    private lateinit var cards: LinearLayout
    private lateinit var chips: LinearLayout
    private lateinit var empty: TextView
    private lateinit var listView: ListView
    private var loginCard: View? = null
    private var keysCard: View? = null
    private var inputField: EditText? = null
    private var lastStep = "-"
    private var shown = listOf<Item>()
    private var seen = -1
    private var filter: Long? = null
    private var onlyBad = false
    private var query = ""
    private val btn = 0xFF2E7D5B.toInt()
    private val avatarColors = intArrayOf(0xFF5C6BC0.toInt(), 0xFF26A69A.toInt(), 0xFFEF6C00.toInt(),
        0xFF8E24AA.toInt(), 0xFF3949AB.toInt(), 0xFF00897B.toInt(), 0xFFD81B60.toInt(), 0xFF6D4C41.toInt())
    private val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val full = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())
    private val dayFmt = SimpleDateFormat("d MMMM yyyy", Locale("ru"))
    private val shortFmt = SimpleDateFormat("dd.MM.yy", Locale.getDefault())

    // ---------- helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(color: Int, r: Int = 16, stroke: Int = 0, sw: Int = 1) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat()
        if (stroke != 0) setStroke(dp(sw), stroke)
    }
    private fun tv(s: CharSequence, size: Float = 14f, color: Int = pal.text, bold: Boolean = false) =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private fun dlg() = AlertDialog.Builder(this,
        if (pal.dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert)

    private fun avatar(name: String, size: Int, path: String? = null): View {
        val color = avatarColors[(name.hashCode() and 0x7fffffff) % avatarColors.size]
        val box = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            clipToOutline = true
        }
        val ch = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
        box.addView(tv(ch, size * 0.42f, Color.WHITE, true).apply { gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(-1, -1))
        path?.let { BitmapFactory.decodeFile(it) }?.let { bmp ->
            box.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(bmp)
            }, FrameLayout.LayoutParams(-1, -1))
        }
        return box
    }

    private fun field(h: String) = EditText(this).apply {
        hint = h; setHintTextColor(pal.sub); setTextColor(pal.text); textSize = 15f
        background = shape(pal.bg, 12, pal.line, 1)
        setPadding(dp(14), dp(12), dp(14), dp(12)); isSingleLine = true
    }

    private fun primary(t: String, f: () -> Unit) = tv(t, 15f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; background = shape(btn, 12)
        setPadding(dp(16), dp(12), dp(16), dp(12)); setOnClickListener { f() }
    }

    private fun panel(vararg views: View) = column().apply {
        background = shape(pal.surface, 16, pal.line, 1)
        elevation = dp(1).toFloat()
        setPadding(dp(14), dp(14), dp(14), dp(14))
        views.forEach { addView(it, lp(-1, -2).apply { topMargin = dp(6) }) }
    }

    // ---------- сообщения ----------
    private fun dayKey(t: Long) = (t + TimeZone.getDefault().getOffset(t)) / 86_400_000L
    private fun dayLabel(t: Long): String {
        val today = dayKey(System.currentTimeMillis())
        return when (dayKey(t)) { today -> "Сегодня"; today - 1 -> "Вчера"; else -> dayFmt.format(Date(t)) }
    }
    private fun chatColor(id: Long) = avatarColors[(id.hashCode() and 0x7fffffff) % avatarColors.size]
    private fun num(n: Int) = if (n <= 0) "?" else String.format(Locale.US, "%,d", n).replace(',', ' ')

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
            val m = shown[i]
            val bad = m.rules.isNotEmpty()
            val prev = shown.getOrNull(i - 1)
            val chat = if (m.chat == 0L) "Избранное" else Tg.groups[m.chat]?.title ?: ""
            val wrap = column().apply { setPadding(dp(12), dp(4), dp(12), dp(4)) }

            if (prev == null || dayKey(prev.time) != dayKey(m.time)) {
                wrap.addView(tv(dayLabel(m.time), 12f, pal.sub, true).apply {
                    gravity = Gravity.CENTER; background = shape(pal.surface, 12, pal.line, 1)
                    setPadding(dp(12), dp(3), dp(12), dp(3))
                }, lp(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8); bottomMargin = dp(6) })
            }

            val card = row().apply {
                gravity = Gravity.TOP
                background = if (bad) shape(pal.dangerBg, 16, pal.danger, 2) else shape(pal.surface, 16, pal.line, 1)
                elevation = dp(1).toFloat()
                clipToOutline = true
            }
            if (bad) card.addView(View(this@MainActivity).apply { setBackgroundColor(pal.danger) }, lp(dp(6), -1))
            val body = column().apply { setPadding(dp(12), dp(10), dp(12), dp(12)) }
            val head = row()
            head.addView(avatar(m.name, 36), lp(dp(36), dp(36)).apply { marginEnd = dp(10) })
            val who = column()
            who.addView(tv(m.name, 14f, if (bad) pal.danger else pal.text, true).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            who.addView(tv(chat, 11f, if (bad) pal.danger else chatColor(m.chat), true).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            head.addView(who, lp(0, -2, 1f))
            head.addView(tv(fmt.format(Date(m.time)), 12f, pal.sub).apply { setPadding(dp(8), 0, 0, 0) })
            body.addView(head)
            body.addView(tv(m.text.ifEmpty { "—" }, 15f, pal.text).apply {
                maxLines = 20; ellipsize = TextUtils.TruncateAt.END
            }, lp(-1, -2).apply { topMargin = dp(8) })
            if (bad) for (line in m.rules.lines().filter { it.isNotBlank() }) {
                body.addView(tv("⚠ $line", 12f, Color.WHITE, true).apply {
                    background = shape(pal.danger, 8)
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                }, lp(-2, -2).apply { topMargin = dp(8) })
            }
            if (m.shot.isNotEmpty()) body.addView(tv("📷 Скриншот сохранён", 11f, pal.sub),
                lp(-2, -2).apply { topMargin = dp(6) })
            card.addView(body, lp(0, -2, 1f))
            wrap.addView(card, lp(-1, -2))
            return wrap
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val s = Tg.state
            status.text = s.removePrefix("● ")
            val c = when {
                s.startsWith("●") -> pal.accent
                s.startsWith("Ошибка") || s.startsWith("Сбой") -> pal.danger
                else -> 0xFFF9A825.toInt()
            }
            (dot.background as GradientDrawable).setColor(c)
            loginCard?.visibility = if (Tg.step.isEmpty()) View.GONE else View.VISIBLE
            if (Tg.step != lastStep) { lastStep = Tg.step; configureInput() }
            if (seen != Tg.version) { seen = Tg.version; render() }
            ui.postDelayed(this, 1000)
        }
    }

    private fun configureInput() {
        val f = inputField ?: return
        val (h, type) = when (Tg.step) {
            "phone" -> "Номер телефона, +7…" to InputType.TYPE_CLASS_PHONE
            "code" -> "Код из Telegram" to InputType.TYPE_CLASS_NUMBER
            else -> "Облачный пароль" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        }
        f.hint = h; f.inputType = type; f.isSingleLine = true
    }

    private fun render() { renderChats(); renderList() }

    private fun chip(label: String, on: Boolean, danger: Boolean, f: () -> Unit) =
        tv(label, 13f, if (on) (if (danger) Color.WHITE else pal.accent) else pal.sub, true).apply {
            background = shape(if (on) (if (danger) pal.danger else pal.accentBg) else pal.surface, 20,
                if (on) 0 else pal.line, 1)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { f() }
        }

    private fun renderList() {
        val all = Tg.snapshot()
        val base = all.filter { filter == null || it.chat == filter }
        val q = query.trim().lowercase()
        shown = base.filter {
            (!onlyBad || it.rules.isNotEmpty()) &&
                (q.isEmpty() || it.text.lowercase().contains(q) || it.name.lowercase().contains(q))
        }.sortedBy { it.time }
        adapter.notifyDataSetChanged()
        chips.removeAllViews()
        chips.addView(chip("Все · ${base.size}", !onlyBad, false) { onlyBad = false; renderList() },
            lp(-2, -2).apply { marginEnd = dp(8) })
        chips.addView(chip("Нарушения · ${base.count { it.rules.isNotEmpty() }}", onlyBad, true) { onlyBad = true; renderList() },
            lp(-2, -2).apply { marginEnd = dp(8) })
        empty.text = when {
            Tg.selected(this).isEmpty() -> "Выбери группы для проверки —\nнажми «＋ Выбрать группы» выше"
            onlyBad -> "Нарушений пока нет 🎉"
            else -> "Сообщений пока нет"
        }
    }

    private fun scrollDown() = listView.post { listView.setSelection(maxOf(0, shown.size - 1)) }

    private fun renderChats() {
        val all = Tg.snapshot()
        cards.removeAllViews()
        fun card(view: View) = cards.addView(view, LinearLayout.LayoutParams(-2, -1).apply { marginEnd = dp(8) })
        for (id in Tg.selected(this)) {
            val s = Tg.summary(id)
            val sel = filter == id
            val bad = all.count { it.chat == id && it.rules.isNotEmpty() }
            card(row().apply {
                setPadding(dp(12), dp(10), dp(14), dp(10))
                background = shape(if (sel) pal.accentBg else pal.surface, 16, if (sel) pal.accent else pal.line, if (sel) 2 else 1)
                elevation = dp(1).toFloat()
                addView(avatar(s?.title ?: "?", 46, s?.avatar), lp(dp(46), dp(46)).apply { marginEnd = dp(10) })
                addView(column().apply {
                    addView(tv(s?.title ?: "Загрузка…", 14f, pal.text, true).apply {
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(170)
                    })
                    addView(tv(if (s == null) "" else s.kind + (if (s.username.isNotEmpty()) " · @${s.username}" else ""), 12f, pal.sub).apply {
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(170)
                    })
                    addView(tv("👥 ${num(s?.members ?: 0)} · 🟢 ${if ((s?.online ?: 0) > 0) s!!.online.toString() else "…"}", 12f, pal.sub))
                    addView(tv(if (bad > 0) "⚠ Нарушений: $bad" else "Нарушений: 0", 12f, if (bad > 0) pal.danger else pal.sub, bad > 0))
                })
                setOnClickListener { filter = if (filter == id) null else id; render(); scrollDown() }
                setOnLongClickListener {
                    dlg().setTitle(s?.title)
                        .setMessage(s?.about?.ifEmpty { null } ?: "Нет описания")
                        .setPositiveButton("Закрыть", null).show()
                    true
                }
            })
        }
        card(tv("＋ Выбрать\nгруппы", 14f, pal.accent, true).apply {
            gravity = Gravity.CENTER
            background = shape(pal.accentBg, 16)
            setPadding(dp(20), dp(10), dp(20), dp(10)); setOnClickListener { choose() }
        })
    }

    // ---------- диалоги ----------
    private fun groupCard(s: Summary, on: Boolean, tap: () -> Unit): View {
        val box = row().apply {
            gravity = Gravity.TOP
            background = shape(if (on) pal.accentBg else pal.surface, 16, if (on) pal.accent else pal.line, if (on) 2 else 1)
            setPadding(dp(12), dp(12), dp(12), dp(12)); setOnClickListener { tap() }
        }
        box.addView(avatar(s.title, 52, s.avatar), lp(dp(52), dp(52)).apply { marginEnd = dp(12) })
        val col = column()
        col.addView(tv(s.title, 15f, pal.text, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        col.addView(tv(s.kind + " · " + (if (s.username.isNotEmpty()) "@${s.username}" else "приватная, без @username"),
            12f, pal.accent, true), lp(-2, -2).apply { topMargin = dp(2) })
        col.addView(tv("👥 ${num(s.members)} участников" + (if (s.online > 0) "  ·  🟢 ${s.online} в сети" else ""),
            13f, pal.text), lp(-2, -2).apply { topMargin = dp(4) })
        val meta = listOfNotNull(
            if (s.role.isNotEmpty()) "Вы: ${s.role}" else null,
            if (s.created > 0) "создана ${shortFmt.format(Date(s.created))}" else null)
        if (meta.isNotEmpty()) col.addView(tv(meta.joinToString(" · "), 12f, pal.sub), lp(-2, -2).apply { topMargin = dp(2) })
        col.addView(tv(if (s.about.isNotEmpty()) s.about else "Описание не указано", 12f, pal.sub).apply {
            maxLines = 3; ellipsize = TextUtils.TruncateAt.END
            if (s.about.isEmpty()) setTypeface(typeface, Typeface.ITALIC)
        }, lp(-1, -2).apply { topMargin = dp(4) })
        if (s.lastDate > 0) col.addView(tv("💬 ${shortFmt.format(Date(s.lastDate))} ${fmt.format(Date(s.lastDate))}" +
            (if (s.lastText.isNotEmpty()) " — ${s.lastText}" else ""), 12f, pal.text).apply {
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }, lp(-1, -2).apply { topMargin = dp(6) })
        box.addView(col, lp(0, -2, 1f))
        box.addView(tv(if (on) "✓" else "", 16f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (on) setColor(pal.accent) else { setColor(Color.TRANSPARENT); setStroke(dp(2), pal.line) }
            }
        }, lp(dp(26), dp(26)).apply { marginStart = dp(8) })
        return box
    }

    private fun choose() {
        val picked = Tg.selected(this).toMutableSet()
        val initial = picked.toSet()
        var q = ""
        var drawnVersion = -1
        Tg.details(Tg.groups.keys)

        val d = Dialog(this, if (pal.dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        val root = column().apply { setBackgroundColor(pal.bg) }
        root.addView(tv("Выбор групп", 22f, pal.text, true).apply { setPadding(dp(16), dp(16), dp(16), dp(2)) })
        root.addView(tv("Сверяй участников, @username, описание и последнее сообщение — так оригинал не спутать с клоном.",
            12f, pal.sub).apply { setPadding(dp(16), 0, dp(16), dp(8)) })
        val search = EditText(this).apply {
            hint = "🔍 Название, @username, описание"; setHintTextColor(pal.sub); setTextColor(pal.text); textSize = 14f
            background = shape(pal.surface, 20, pal.line, 1); isSingleLine = true
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        root.addView(search, lp(-1, -2).apply { setMargins(dp(12), 0, dp(12), dp(8)) })
        val list = column().apply { setPadding(dp(12), dp(2), dp(12), dp(12)) }
        root.addView(ScrollView(this).apply { addView(list) }, lp(-1, 0, 1f))
        val done = primary("Готово") {}
        fun rebuild() {
            drawnVersion = Tg.version
            list.removeAllViews()
            val ql = q.trim().lowercase()
            val items = Tg.groups.keys.mapNotNull { Tg.summary(it) }
                .filter { ql.isEmpty() || it.title.lowercase().contains(ql) || it.username.lowercase().contains(ql) ||
                    it.about.lowercase().contains(ql) }
                .sortedWith(compareByDescending<Summary> { it.id in initial }.thenByDescending { it.lastDate })
            if (items.isEmpty()) list.addView(tv(if (Tg.groups.isEmpty()) "Группы ещё загружаются…" else "Ничего не найдено",
                14f, pal.sub).apply { gravity = Gravity.CENTER; setPadding(0, dp(24), 0, 0) })
            for (s in items) list.addView(groupCard(s, s.id in picked) {
                if (!picked.add(s.id)) picked.remove(s.id)
                rebuild()
            }, lp(-1, -2).apply { topMargin = dp(8) })
            done.text = "Готово · выбрано ${picked.size}"
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { q = s?.toString() ?: ""; rebuild() }
        })
        done.setOnClickListener { filter = null; Tg.select(this, picked); d.dismiss() }
        root.addView(done, lp(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(4)) })
        root.addView(tv("Отмена", 14f, pal.sub, true).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(12)); setOnClickListener { d.dismiss() }
        })

        // описания и число участников подгружаются по мере прихода — обновляем список
        val refresh = object : Runnable {
            override fun run() { if (drawnVersion != Tg.version) rebuild(); ui.postDelayed(this, 800) }
        }
        d.setOnDismissListener { ui.removeCallbacks(refresh) }
        d.setContentView(root)
        rebuild()
        d.show()
        d.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            statusBarColor = pal.bg; navigationBarColor = pal.bg
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        ui.postDelayed(refresh, 800)
    }

    private fun settings() {
        val p = Tg.prefs(this)
        fun mark(k: String) = if (p.getBoolean(k, false)) "вкл" else "выкл"
        fun flip(k: String) = p.edit().putBoolean(k, !p.getBoolean(k, false)).apply()
        dlg().setTitle("Настройки").setItems(arrayOf("Идёт чистка: ${mark("cleaning")}",
            "Проверять мои сообщения: ${mark("own")}", "Список слов",
            "ИИ-проверка: ${mark("aiOn")}", "ИИ: выбрать Gemini / DeepSeek и ключ", "ИИ: правила чата", "Батарея")) { _, i ->
            when (i) {
                0 -> flip("cleaning")
                1 -> flip("own")
                2 -> {
                    val e = EditText(this).apply {
                        setText(p.getString("words", DEFAULT_WORDS)); setTextColor(pal.text)
                        setPadding(dp(20), dp(12), dp(20), dp(12))
                    }
                    dlg().setTitle("Правило: слово, слово").setView(e)
                        .setPositiveButton("Сохранить") { _, _ -> p.edit().putString("words", e.text.toString()).apply() }
                        .setNegativeButton("Отмена", null).show()
                }
                3 -> if (p.getBoolean("aiOn", false)) flip("aiOn") else aiSetup()
                4 -> aiSetup()
                5 -> {
                    val e = EditText(this).apply {
                        setText(p.getString("aiRules", DEFAULT_AI_RULES)); setTextColor(pal.text)
                        setPadding(dp(20), dp(12), dp(20), dp(12))
                    }
                    dlg().setTitle("Что считать нарушением (для ИИ)").setView(e)
                        .setPositiveButton("Сохранить") { _, _ -> p.edit().putString("aiRules", e.text.toString()).apply() }
                        .setNegativeButton("Отмена", null).show()
                }
                else -> startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }.show()
    }

    private fun aiSetup() {
        val p = Tg.prefs(this)
        val names = arrayOf("Google Gemini", "DeepSeek")
        val ids = arrayOf("gemini", "deepseek")
        dlg().setTitle("Какой ИИ использовать").setItems(names) { _, i ->
            val id = ids[i]
            val key = field("API-ключ").apply { setText(p.getString("aiKey_$id", "")) }
            val model = field("Модель").apply { setText(p.getString("aiModel_$id", "")!!.ifBlank { Ai.defaultModel(id) }) }
            val box = column().apply {
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(key, lp(-1, -2))
                addView(model, lp(-1, -2).apply { topMargin = dp(8) })
            }
            dlg().setTitle(names[i]).setView(box)
                .setPositiveButton("Сохранить и включить") { _, _ ->
                    val k = key.text.toString().trim()
                    p.edit().putString("aiProvider", id).putString("aiKey_$id", k)
                        .putString("aiModel_$id", model.text.toString().trim().ifEmpty { Ai.defaultModel(id) })
                        .putBoolean("aiOn", k.isNotEmpty()).apply()
                }
                .setNegativeButton("Отмена", null).show()
        }.show()
    }

    private fun showShot(m: Item) {
        val bmp = BitmapFactory.decodeFile(m.shot) ?: return
        val img = ImageView(this).apply { setImageBitmap(bmp); adjustViewBounds = true }
        dlg().setView(ScrollView(this).apply { addView(img) }).setPositiveButton("Закрыть", null).show()
    }

    private fun open(m: Item) {
        val chat = if (m.chat == 0L) "Избранное" else Tg.groups[m.chat]?.title ?: ""
        val box = column().apply { setPadding(dp(20), dp(8), dp(20), dp(4)) }
        box.addView(tv("$chat · ${full.format(Date(m.time))}", 12f, pal.sub))
        box.addView(tv(m.text.ifEmpty { "—" }, 16f, pal.text), lp(-1, -2).apply { topMargin = dp(10) })
        for (line in m.rules.lines().filter { it.isNotBlank() })
            box.addView(tv("⚠ $line", 13f, pal.danger, true), lp(-1, -2).apply { topMargin = dp(8) })
        val b = dlg().setTitle(m.name).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Закрыть", null)
        if (m.rules.isEmpty()) b.setNegativeButton("Отметить нарушением") { _, _ -> Thread { Tg.mark(m) }.start() }
        if (m.shot.isNotEmpty() && File(m.shot).exists()) b.setNeutralButton("Скриншот") { _, _ -> showShot(m) }
        b.show()
    }

    // ---------- экран ----------
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        pal = if (night) Palette(true, 0xFF0F1418.toInt(), 0xFF1A2128.toInt(), 0xFFE8EDF1.toInt(), 0xFF93A0AB.toInt(),
            0xFF5FD3A0.toInt(), 0xFF1F3A2E.toInt(), 0xFFFF6B6B.toInt(), 0xFF4A2228.toInt(), 0xFF28323A.toInt())
        else Palette(false, 0xFFF3F6F8.toInt(), 0xFFFFFFFF.toInt(), 0xFF1B2530.toInt(), 0xFF6B7785.toInt(),
            0xFF2E7D5B.toInt(), 0xFFDDF1E6.toInt(), 0xFFC62828.toInt(), 0xFFFFDADA.toInt(), 0xFFE3E8EC.toInt())
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bg
        if (!pal.dark) {
            var flags = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= 27) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = flags
        }

        val p = Tg.prefs(this)
        val root = column().apply { setBackgroundColor(pal.bg) }

        // шапка
        val header = row().apply { setPadding(dp(16), dp(12), dp(12), dp(8)) }
        val titles = column()
        titles.addView(tv("Пернатый модер", 24f, pal.text, true))
        dot = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(pal.sub) } }
        status = tv("", 13f, pal.sub)
        titles.addView(row().apply {
            addView(dot, lp(dp(8), dp(8)).apply { marginEnd = dp(6) })
            addView(status)
        }, lp(-2, -2).apply { topMargin = dp(2) })
        header.addView(titles, lp(0, -2, 1f))
        header.addView(tv("⚙", 22f, pal.text).apply {
            gravity = Gravity.CENTER; background = shape(pal.surface, 22, pal.line, 1)
            setOnClickListener { settings() }
        }, lp(dp(44), dp(44)))
        root.addView(header)

        // ключи / вход
        if (p.getInt("apiId", 0) == 0) {
            val id = field("api_id").apply { inputType = InputType.TYPE_CLASS_NUMBER }
            val hash = field("api_hash")
            keysCard = panel(tv("Ключи Telegram API", 16f, pal.text, true),
                tv("Получи api_id и api_hash на my.telegram.org → API development tools", 12f, pal.sub),
                id, hash, primary("Сохранить ключи") {
                    p.edit().putInt("apiId", id.text.toString().trim().toIntOrNull() ?: 0)
                        .putString("apiHash", hash.text.toString().trim()).apply()
                    recreate()
                })
            root.addView(keysCard, lp(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(4)) })
        } else {
            val input = field("Номер / код / пароль")
            inputField = input
            loginCard = panel(tv("Вход в Telegram", 16f, pal.text, true), input,
                primary("Отправить") { Tg.input(input.text.toString()); input.text.clear() }).apply {
                visibility = View.GONE
            }
            root.addView(loginCard, lp(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(4)) })
        }

        // группы
        cards = LinearLayout(this).apply { setPadding(dp(12), dp(6), dp(12), dp(6)) }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(cards)
        })

        // фильтры и поиск
        chips = row()
        val search = EditText(this).apply {
            hint = "🔍 Поиск"; setHintTextColor(pal.sub); setTextColor(pal.text); textSize = 14f
            background = shape(pal.surface, 20, pal.line, 1); isSingleLine = true
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query = s?.toString() ?: ""; renderList() }
            })
        }
        root.addView(row().apply {
            setPadding(dp(12), dp(4), dp(12), dp(6))
            addView(chips, lp(-2, -2))
            addView(search, lp(0, -2, 1f))
        })

        // лента
        val list = ListView(this).apply {
            listView = this
            divider = null; dividerHeight = 0; isStackFromBottom = true
            transcriptMode = ListView.TRANSCRIPT_MODE_NORMAL
            clipToPadding = false; setPadding(0, dp(4), 0, dp(12))
            selector = ColorDrawable(Color.TRANSPARENT)
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, i, _ -> open(shown[i]) }
        empty = tv("", 15f, pal.sub).apply { gravity = Gravity.CENTER }
        list.emptyView = empty
        root.addView(FrameLayout(this).apply {
            addView(list, FrameLayout.LayoutParams(-1, -1))
            addView(empty, FrameLayout.LayoutParams(-1, -1))
        }, lp(-1, 0, 1f))

        setContentView(root)
        Tg.start(this)
        if (p.getInt("apiId", 0) != 0) startForegroundService(Intent(this, WatchService::class.java))
    }

    override fun onResume() { super.onResume(); seen = -1; ui.post(tick) }
    override fun onPause() { super.onPause(); ui.removeCallbacks(tick) }
}
