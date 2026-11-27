package mod.club

const val DEFAULT_WORDS = """Оскорбление: дурак, дура, тупой, тупая, идиот, дебил, заткнись
Совет без спроса (проверить): советую, тебе надо, лучше бы
Оскорбление условий (проверить): ужасные условия, кошмарные условия, живодер
Тест: проверка123"""

object Rules {
    private val history = HashMap<Long, ArrayDeque<Pair<Int, String>>>()
    private val link = Regex("(https?://|t\\.me/|www\\.)", RegexOption.IGNORE_CASE)

    fun check(sender: Long, date: Int, text: String, links: Boolean, mentions: Int,
              album: Boolean, words: String, cleaning: Boolean): List<String> {
        val found = mutableListOf<String>()
        if (cleaning) found += "Сообщение во время чистки — варн"
        if (links || link.containsMatchIn(text)) found += "Пиар/реклама (проверить разрешение) — варн/бан"
        if (mentions >= 5) found += "Массовые отметки — варн"
        if (!album) {
            val q = history.getOrPut(sender) { ArrayDeque() }
            q.addLast(date to text)
            while (q.isNotEmpty() && date - q.first().first > 60) q.removeFirst()
            val fast = q.count { date - it.first <= 10 }
            val same = if (text.isBlank()) 0 else q.count { it.second == text }
            // ровно на пороге, чтобы не сохранять каждое следующее сообщение
            if (fast == 6 || same == 3) found += "Спам/флуд — мут 1 час/варн"
        }
        val low = text.lowercase().replace('ё', 'е')
        for (line in words.lines()) {
            val name = line.substringBefore(':')
            val hit = line.substringAfter(':', "").split(',')
                .map { it.trim().lowercase().replace('ё', 'е') }
                .firstOrNull { it.isNotEmpty() && Regex("(?<![\\p{L}])" + Regex.escape(it) + "(?![\\p{L}])").containsMatchIn(low) }
            if (hit != null) found += "$name: «$hit»"
        }
        return found
    }
}
