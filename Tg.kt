package mod.club

import android.content.Context
import android.os.Build
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ConcurrentHashMap

class Item(val chat: Long, var name: String, val text: String, val time: Long,
           var rules: String, var shot: String = "", val id: Long = 0, var sender: Long = 0)

class Summary(val id: Long, val title: String, val kind: String, val username: String,
              val members: Int, val online: Int, val role: String, val created: Long,
              val about: String, val lastDate: Long, val lastText: String,
              val admins: Int, val avatar: String?)

object Tg {
    private var client: Client? = null
    private lateinit var app: Context
    @Volatile var state = "Запуск…"
    @Volatile var step = ""
    @Volatile var version = 0
    @Volatile private var myId = 0L
    val groups = ConcurrentHashMap<Long, TdApi.Chat>()
    val members = ConcurrentHashMap<Long, Int>()
    val online = ConcurrentHashMap<Long, Int>()
    val about = ConcurrentHashMap<Long, String>()
    val avatars = ConcurrentHashMap<Long, String>()
    private val supers = ConcurrentHashMap<Long, TdApi.Supergroup>()
    private val basics = ConcurrentHashMap<Long, TdApi.BasicGroup>()
    private val detailed = ConcurrentHashMap.newKeySet<Long>()
    private val asked = ConcurrentHashMap.newKeySet<Long>()
    private const val HIDDEN = "Автор скрыт"
    val admins = ConcurrentHashMap<Long, Set<Long>>()
    private val titles = ConcurrentHashMap<Long, String>()
    private val users = ConcurrentHashMap<Long, String>()
    private val items = mutableListOf<Item>()
    private var loaded = false
    private val historied = ConcurrentHashMap.newKeySet<Long>()
    private const val HISTORY = 500

    fun prefs(c: Context) = c.getSharedPreferences("p", Context.MODE_PRIVATE)
    fun selected(c: Context): Set<Long> =
        prefs(c).getStringSet("chats", emptySet())!!.map { it.toLong() }.toSet()

    fun select(c: Context, ids: Set<Long>) {
        prefs(c).edit().putStringSet("chats", ids.map { it.toString() }.toSet()).apply()
        ids.forEach { open(it) }
        version++
    }

    fun snapshot(): List<Item> = synchronized(items) { items.toList() }

    @Synchronized fun start(c: Context) {
        app = c.applicationContext
        if (!loaded) { loaded = true; load() }
        if (client != null || prefs(app).getInt("apiId", 0) == 0) return
        System.loadLibrary("tdjni")
        client = Client.create({ u -> onUpdate(u) }, null, null)
    }

    private fun log() = File(app.filesDir, "log.json")

    private fun load() = try {
        val a = JSONArray(log().readText())
        synchronized(items) {
            for (i in 0 until a.length()) a.getJSONObject(i).let {
                items.add(Item(it.getLong("c"), it.getString("n"), it.getString("t"),
                    it.getLong("d"), it.getString("r"), it.getString("s"), it.optLong("i", 0), it.optLong("u", 0)))
            }
        }
        version++
    } catch (e: Exception) { }

    private fun store() {
        synchronized(items) {
            if (items.size > 6000) { items.sortBy { it.time }; while (items.size > 6000) items.removeAt(0) }
            val a = JSONArray()
            items.forEach { a.put(JSONObject().put("c", it.chat).put("n", it.name)
                .put("t", it.text).put("d", it.time).put("r", it.rules).put("s", it.shot).put("i", it.id).put("u", it.sender)) }
            log().writeText(a.toString())
        }
        version++
    }

    fun mark(i: Item) { i.rules = "Ручная отметка"; draw(i, "") }

    private fun draw(i: Item, url: String) {
        try {
            val time = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date(i.time))
            val footer = listOf(time, url, "Копия, созданная приложением").filter { it.isNotBlank() }.joinToString("\n")
            i.shot = Shot.save(app, i.time, i.name, i.text, footer, i.rules).absolutePath
        } catch (e: Throwable) { state = "Ошибка картинки: $e" }
        store()
    }

    private fun result(r: Any?) { if (r is TdApi.Error) state = "Ошибка: ${r.message}" }

    fun input(value: String) {
        val v = value.trim()
        when (step) {
            "phone" -> client?.send(TdApi.SetAuthenticationPhoneNumber().apply { phoneNumber = v }) { result(it) }
            "code" -> client?.send(TdApi.CheckAuthenticationCode().apply { code = v }) { result(it) }
            "password" -> client?.send(TdApi.CheckAuthenticationPassword().apply { password = value }) { result(it) }
        }
    }

    private fun open(id: Long) {
        client?.send(TdApi.OpenChat().apply { chatId = id }) { result(it) }
        client?.send(TdApi.GetChatAdministrators().apply { chatId = id }) { r ->
            if (r is TdApi.ChatAdministrators) { admins[id] = r.administrators.map { it.userId }.toSet(); version++ }
        }
        fetchInfo(id)
        loadHistory(id)
    }

    private fun fetchInfo(id: Long) {
        val chat = groups[id] ?: return
        when (val t = chat.type) {
            is TdApi.ChatTypeSupergroup -> client?.send(TdApi.GetSupergroupFullInfo().apply { supergroupId = t.supergroupId }) { r ->
                if (r is TdApi.SupergroupFullInfo) { members[id] = r.memberCount; about[id] = r.description; version++ }
            }
            is TdApi.ChatTypeBasicGroup -> client?.send(TdApi.GetBasicGroupFullInfo().apply { basicGroupId = t.basicGroupId }) { r ->
                if (r is TdApi.BasicGroupFullInfo) { members[id] = r.members.size; about[id] = r.description; version++ }
            }
            else -> {}
        }
        if (avatars[id] == null) chat.photo?.let { photo ->
            client?.send(TdApi.DownloadFile().apply { fileId = photo.small.id; priority = 1; synchronous = true }) { r ->
                if (r is TdApi.File && r.local.path.isNotEmpty()) { avatars[id] = r.local.path; version++ }
            }
        }
    }

    /** Подгружает описание/участников/аватар для списка выбора (медленно, чтобы не ловить flood-wait). */
    fun details(ids: Collection<Long>) {
        val todo = ids.filter { detailed.add(it) }
        if (todo.isEmpty() || client == null) return
        Thread { for (id in todo) { fetchInfo(id); Thread.sleep(120) } }.start()
    }

    private fun roleOf(st: TdApi.ChatMemberStatus?) = when (st) {
        is TdApi.ChatMemberStatusCreator -> "владелец"
        is TdApi.ChatMemberStatusAdministrator -> "админ"
        is TdApi.ChatMemberStatusMember -> "участник"
        is TdApi.ChatMemberStatusRestricted -> "ограничен"
        else -> ""
    }

    private fun preview(m: TdApi.Message?): String {
        val t = when (val c = m?.content) {
            null -> ""
            is TdApi.MessageText -> c.text.text
            is TdApi.MessagePhoto -> "[Фото] " + c.caption.text
            is TdApi.MessageVideo -> "[Видео] " + c.caption.text
            is TdApi.MessageSticker -> "[Стикер]"
            is TdApi.MessageVoiceNote -> "[Голосовое]"
            else -> "[Сообщение]"
        }
        return t.replace('\n', ' ').trim().take(90)
    }

    /** Краткая сводка о группе: по ней легко отличить оригинал от клона. */
    fun summary(id: Long): Summary? {
        val chat = groups[id] ?: return null
        var kind = "Группа"; var user = ""; var mem = members[id] ?: 0; var role = ""; var created = 0L
        when (val t = chat.type) {
            is TdApi.ChatTypeSupergroup -> {
                val sg = supers[t.supergroupId]
                kind = if (sg?.isForum == true) "Форум" else "Супергруппа"
                if (sg != null) {
                    user = sg.usernames?.activeUsernames?.firstOrNull() ?: ""
                    if (mem == 0) mem = sg.memberCount
                    role = roleOf(sg.status); created = sg.date * 1000L
                }
            }
            is TdApi.ChatTypeBasicGroup -> {
                val bg = basics[t.basicGroupId]
                if (bg != null) { if (mem == 0) mem = bg.memberCount; role = roleOf(bg.status) }
            }
            else -> {}
        }
        val last = chat.lastMessage
        return Summary(id, chat.title, kind, user, mem, online[id] ?: 0, role, created, about[id] ?: "",
            (last?.date ?: 0) * 1000L, preview(last), admins[id]?.size ?: 0, avatars[id])
    }

    // Подтягиваем последние сообщения чата, чтобы в ленте были все, а не только новые
    private fun loadHistory(chatId: Long) {
        if (client == null || !historied.add(chatId)) return
        val acc = ArrayList<TdApi.Message>()
        val ids = HashSet<Long>()
        fun page(from: Long, attempt: Int) {
            client?.send(TdApi.GetChatHistory().apply {
                this.chatId = chatId; fromMessageId = from; offset = 0; limit = 100; onlyLocal = false
            }) { r ->
                if (r is TdApi.Messages) {
                    // при offset=0 сообщение from_message_id приходит снова — отсеиваем повторы
                    val fresh = r.messages.filterNotNull().filter { ids.add(it.id) }
                    acc.addAll(fresh)
                    when {
                        fresh.isNotEmpty() && acc.size < HISTORY -> page(fresh.last().id, 0)
                        fresh.isEmpty() && acc.size < HISTORY && attempt < 2 ->
                            Thread { Thread.sleep(1500); page(from, attempt + 1) }.start()
                        else -> finishHistory(acc)
                    }
                } else { result(r); finishHistory(acc) }
            }
        }
        page(0, 0)
    }

    private fun finishHistory(acc: List<TdApi.Message>) {
        acc.sortedWith(compareBy({ it.date }, { it.id })).forEach {
            try { message(it, true) } catch (e: Exception) { state = "Сбой истории: ${e.message}" }
        }
        store()
    }

    private fun userName(u: TdApi.User) = "${u.firstName} ${u.lastName}".trim().ifEmpty { "Без имени" }

    /** Имя автора пришло позже сообщения — обновляем уже добавленные записи. */
    private fun nameUser(id: Long, n: String) {
        users[id] = n
        var changed = false
        synchronized(items) {
            items.forEach {
                if (it.sender == id && it.name.startsWith(HIDDEN)) { it.name = n + it.name.removePrefix(HIDDEN); changed = true }
            }
        }
        if (changed) version++
    }

    private fun onUpdate(u: Any) {
        when (u) {
            is TdApi.UpdateAuthorizationState -> auth(u.authorizationState)
            is TdApi.UpdateUser -> nameUser(u.user.id, userName(u.user))
            is TdApi.UpdateSupergroup -> { supers[u.supergroup.id] = u.supergroup; version++ }
            is TdApi.UpdateBasicGroup -> { basics[u.basicGroup.id] = u.basicGroup; version++ }
            is TdApi.UpdateNewChat -> {
                titles[u.chat.id] = u.chat.title
                val t = u.chat.type
                if ((t is TdApi.ChatTypeSupergroup && !t.isChannel) || t is TdApi.ChatTypeBasicGroup)
                    groups[u.chat.id] = u.chat
            }
            is TdApi.UpdateChatTitle -> { titles[u.chatId] = u.title; groups[u.chatId]?.title = u.title; version++ }
            is TdApi.UpdateChatLastMessage -> groups[u.chatId]?.lastMessage = u.lastMessage
            is TdApi.UpdateChatOnlineMemberCount -> { online[u.chatId] = u.onlineMemberCount; version++ }
            is TdApi.UpdateNewMessage -> try { message(u.message) } catch (e: Exception) { state = "Сбой: ${e.message}" }
        }
    }

    private fun auth(s: TdApi.AuthorizationState) {
        step = ""
        when (s) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> client?.send(TdApi.SetTdlibParameters().apply {
                databaseDirectory = app.filesDir.path + "/td"
                filesDirectory = app.filesDir.path + "/tdfiles"
                useChatInfoDatabase = true
                useMessageDatabase = true
                apiId = prefs(app).getInt("apiId", 0)
                apiHash = prefs(app).getString("apiHash", "")!!
                systemLanguageCode = "ru"
                deviceModel = Build.MODEL
                systemVersion = Build.VERSION.RELEASE
                applicationVersion = "2.1"
            }) { result(it) }
            is TdApi.AuthorizationStateWaitPhoneNumber -> { step = "phone"; state = "Введи номер (+7…)" }
            is TdApi.AuthorizationStateWaitCode -> { step = "code"; state = "Введи код из Telegram" }
            is TdApi.AuthorizationStateWaitPassword -> { step = "password"; state = "Введи облачный пароль" }
            is TdApi.AuthorizationStateReady -> {
                state = "● Подключено"
                client?.send(TdApi.GetMe()) { r -> if (r is TdApi.User) myId = r.id }
                client?.send(TdApi.LoadChats().apply { chatList = TdApi.ChatListMain(); limit = 200 }) { }
                selected(app).forEach { id -> client?.send(TdApi.GetChat().apply { chatId = id }) { open(id) } }
            }
            is TdApi.AuthorizationStateClosed -> { client = null; state = "Сессия закрыта, перезапусти приложение" }
            else -> state = s.javaClass.simpleName
        }
        version++
    }

    private fun message(m: TdApi.Message, history: Boolean = false) {
        val p = prefs(app)
        val forward = m.forwardInfo
        val manual = myId != 0L && m.chatId == myId && forward != null
        if (!manual && m.chatId !in selected(app)) return
        val cid = if (manual) 0L else m.chatId
        if (synchronized(items) { items.any { it.chat == cid && it.id == m.id } }) return
        val kind = m.content.javaClass.simpleName
        if (kind.startsWith("MessageChat") || kind.endsWith("ChatCreate") || kind == "MessagePinMessage" ||
            kind.startsWith("MessageForumTopic") || kind.startsWith("MessageVideoChat")) return

        var formatted: TdApi.FormattedText? = null
        val label = when (val c = m.content) {
            is TdApi.MessageText -> { formatted = c.text; "" }
            is TdApi.MessagePhoto -> { formatted = c.caption; "[Фото] " }
            is TdApi.MessageVideo -> { formatted = c.caption; "[Видео] " }
            is TdApi.MessageAnimation -> { formatted = c.caption; "[GIF] " }
            is TdApi.MessageDocument -> { formatted = c.caption; "[Файл] " }
            is TdApi.MessageAudio -> { formatted = c.caption; "[Аудио] " }
            is TdApi.MessageVideoNote -> "[Кружок] "
            is TdApi.MessagePoll -> "[Опрос] "
            is TdApi.MessageSticker -> "[Стикер ${c.sticker.emoji}] "
            is TdApi.MessageVoiceNote -> "[Голосовое] "
            else -> "[Другое сообщение] "
        }
        val text = formatted?.text ?: ""
        val entities = formatted?.entities ?: emptyArray()
        val sender = when (val s = if (manual) null else m.senderId) {
            is TdApi.MessageSenderUser -> s.userId
            is TdApi.MessageSenderChat -> s.chatId
            else -> (forward?.origin as? TdApi.MessageOriginUser)?.senderUserId ?: 0L
        }
        val admin = admins[m.chatId]?.contains(sender) == true
        val skip = m.isOutgoing && !p.getBoolean("own", false)
        val found = when {
            manual -> listOf("Ручная отметка")
            skip -> emptyList()
            else -> Rules.check(sender + m.chatId, m.date, text,
                entities.any { it.type is TdApi.TextEntityTypeUrl || it.type is TdApi.TextEntityTypeTextUrl },
                entities.count { it.type is TdApi.TextEntityTypeMention || it.type is TdApi.TextEntityTypeMentionName },
                m.mediaAlbumId != 0L,
                p.getString("words", DEFAULT_WORDS)!!, p.getBoolean("cleaning", false) && !admin && !history)
        }
        val fwdName = (forward?.origin as? TdApi.MessageOriginHiddenUser)?.senderName
        val name = (users[sender] ?: titles[sender] ?: fwdName ?: HIDDEN) + if (admin) " · админ" else ""
        if (sender > 0L && users[sender] == null && asked.add(sender))
            client?.send(TdApi.GetUser().apply { userId = sender }) { r -> if (r is TdApi.User) nameUser(r.id, userName(r)) }
        val item = Item(if (manual) 0L else m.chatId, name, label + text,
            (if (manual) forward!!.date else m.date) * 1000L, found.joinToString("\n"), "", m.id, sender)
        synchronized(items) { items.add(item) }
        if (!history) store()
        if (found.isEmpty()) {
            if (!manual && !skip && !history && !admin && text.isNotBlank())
                Ai.review(app, text) { reason ->
                    item.rules = "ИИ: $reason"
                    client?.send(TdApi.GetMessageLink().apply { chatId = m.chatId; messageId = m.id }) { r ->
                        draw(item, if (r is TdApi.MessageLink) r.link else "")
                    }
                }
            return
        }
        if (manual) draw(item, "")
        else client?.send(TdApi.GetMessageLink().apply { chatId = m.chatId; messageId = m.id }) { r ->
            draw(item, if (r is TdApi.MessageLink) r.link else "")
        }
    }
}
