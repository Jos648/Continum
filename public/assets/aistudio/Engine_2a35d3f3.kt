// Project Memory lokal mühərriki v2: AI, internet və xarici kitabxana yoxdur.
// java -jar engine.jar [--title=ad] [--out=prompt.txt] fayl1 [fayl2...]   |   --test
import java.io.File
import java.text.Normalizer
import java.util.Locale
import kotlin.system.exitProcess

enum class Role { USER, ASSISTANT }
enum class Type { GOAL, TASK, DECISION, ERROR, RISK }
enum class Status { PENDING, COMPLETED, CANCELLED }
enum class Confidence { HIGH, MEDIUM, LOW }
enum class Kind { CANCEL, REOPEN, NOT_DONE, CLEAN, REQUEST, DECISION, FUTURE, DONE, IMPERATIVE, ERROR, RISK, GOAL, TASK }

data class Message(val index: Int, val role: Role, val text: String)

data class Item(
    val type: Type,
    val text: String,
    val source: Int,
    val confidence: Confidence,
    var status: Status? = null,
    var updated: Int = source,
    var claimed: Boolean = false, // AI "etdim" deyib, istifadəçi təsdiqləməyib
    val history: MutableList<String> = mutableListOf(),
)

data class Memory(
    val items: List<Item>,
    val suggestions: List<Item>,
    val code: List<String>,
    val links: List<String>,
    val messages: List<Message>,
)

object Text {
    private val az = Locale.forLanguageTag("az")
    private val letters = mapOf('ə' to 'e', 'ı' to 'i', 'ö' to 'o', 'ü' to 'u', 'ğ' to 'g', 'ş' to 's', 'ç' to 'c', '’' to '\'')
    val codeBlock = Regex("```(\\w*)[ \\t]*\\n([\\s\\S]*?)```")

    fun fold(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFC).lowercase(az)
            .map { letters[it] ?: it }.joinToString("")

    // Əks bağlayıcı inkarın təsir dairəsini bitirir (NegEx-dəki "termination" prinsipi).
    fun clauses(value: String): List<String> =
        value.replace(codeBlock, "\n")
            .split(Regex("\\n+|(?<=[.!?;])\\s+|,\\s*(?=(?:amma|lakin|ancak|fakat|but|но)\\s)"))
            .map { it.trim() }
            .filter { it.length >= 3 }

    fun stems(value: String): Set<String> =
        fold(value).split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 }
            .map { it.take(5) }
            .toSet()

    // Fel və xidməti sözlər: tapşırığın mövzusunu göstərmir.
    private val generic = stems(
        "əlavə düzəlt yarat yoxla dəyiş hazır hazırla tamamlandı tamam işləmir işlədi işləyir lazım edildi edilməlidir " +
            "olundu etdim edək bitdi yazdım xəta səhv artıq indi deyil düzgün qərar verdik seçdik istifadə edəcəyik " +
            "sağ təşəkkür fix fixed add added done error bug works now this that with please decided use will " +
            "ekle düzelt hata kararı verdik kullanacağız",
    )

    fun content(value: String): Set<String> = stems(value) - generic
}

object Rules {
    // "*" istənilən şəkilçi deməkdir.
    private fun rule(words: String): Regex {
        val body = Text.fold(words).replace("*", "\\p{L}*")
        return Regex("(?<!\\p{L})(?:$body)(?!\\p{L})")
    }

    private val request = rule("bilərsən*|bilərsiniz*|can you|could you|misin|mısın|musun|можешь|можете|zəhmət olmasa")
    private val condition = rule("əgər|eger|eğer|if|если")
    private val cancel = rule("ləğv edildi|ləğv etdik|lazım deyil|iptal edildi|vazgeçtik|cancelled|canceled|отменено|отменили")
    private val reopen = rule("yenə işləmir|hələ də işləmir|yenidən xarab|hâlâ çalışmıyor|yine çalışmıyor|still not working|broken again|снова не работает|всё ещё не работает")
    private val notDone = rule(
        "hazır deyil|edilməyib|edilmədi|olunmayıb|tamamlanmayıb|bitməyib|düzəlməyib|*madım|*mədim|*mayıb|*məyib|*madıq|*mədik|" +
            "bilmirəm|hazır değil|yapılmadı|tamamlanmadı|not done|not ready|not yet|not fixed|not completed|not implemented|" +
            "isn't done|hasn't been|haven't|не готово|не сделано|не исправлено",
    )
    private val clean = rule("xəta yoxdur|səhv yoxdur|problem yoxdur|xəta vermir|hata yok|sorun yok|no errors|no error|no problem|нет ошибок")
    private val decision = rule("qərar verdik|qərara aldıq|razılaşdıq|seçdik|istifadə edəcəyik|karar verdik|kullanacağız|seçtik|we decided|we will use|let's use|going with|мы решили|будем использовать")
    private val future = rule("ediləcək|olunacaq|hazırlanacaq|edəcəyik|tamamlandıqdan sonra|yapılacak|yapacağız|will be|going to|будет сделано|сделаем")
    private val done = rule(
        "tamamlandı|tamamlanıb|tamamladım|hazırdır|düzəldildi|düzəltdim|düzəldi|edildi|olundu|əlavə etdim|bitdi|bitti|işlədi|" +
            "artıq işləyir|düzgün işləyir|problemsiz işləyir|çözüldü|eklendi|düzeltildi|yapıldı|artık çalışıyor|done|fixed|completed|" +
            "implemented|added|resolved|works now|now works|готово|сделано|исправлено|добавлено|выполнено|теперь работает",
    )
    private val imperative = rule("əlavə et|əlavə elə|elave ed|düzəlt|hazırla|yenilə|çıxar|sil|yaz|ekle|düzelt|güncelle|add|fix|implement|remove|update|добавь|исправь|создай")
    private val error = rule("xəta*|səhv*|işləmir|açılmır|alınmır|hata*|çalışmıyor|error|errors|bug|crash|failed|not working|doesn't work|does not work|can't|cannot|ошибк*|не работает")
    private val risk = rule("risk*|təhlükə*|tehlike*|опасн*|риск*")
    private val goal = rule("məqsəd*|hədəf*|amac*|amaç*|hedef*|goal|objective|цель")
    private val task = rule("lazım*|gərək|*malıdır|*məlidir|dəyiş|yarat|yoxla|istəyirəm|gerekiyor|yapılmalı|istiyorum|todo|need to|needs to|should|must|нужно|надо")
    private val doubt = rule("bəlkə|deyəsən|ola bilər|belki|galiba|maybe|might|perhaps|возможно|может быть")

    fun uncertain(clause: String) = doubt.containsMatchIn(Text.fold(clause))

    fun classify(clause: String): Kind? {
        val t = Text.fold(clause)
        fun has(r: Regex) = r.containsMatchIn(t)
        if (clause.endsWith("?")) return if (has(request)) Kind.REQUEST else null
        return when {
            has(condition) -> null
            has(cancel) -> Kind.CANCEL
            has(reopen) -> Kind.REOPEN
            has(notDone) -> Kind.NOT_DONE
            has(clean) -> Kind.CLEAN
            has(decision) -> Kind.DECISION
            has(future) -> Kind.FUTURE
            has(done) -> Kind.DONE
            has(imperative) -> Kind.IMPERATIVE
            has(error) -> Kind.ERROR
            has(risk) -> Kind.RISK
            has(goal) -> Kind.GOAL
            has(task) -> Kind.TASK
            has(request) -> Kind.REQUEST
            else -> null
        }
    }
}

// Kiçik JSON oxuyucu: xarici kitabxanasız ChatGPT və Claude ixracı üçün.
class Json(private val s: String) {
    private var i = 0
    private fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
    private fun eat(c: Char): Boolean {
        skip()
        if (i < s.length && s[i] == c) { i++; return true }
        return false
    }
    private fun expect(c: Char) = require(eat(c)) { "JSON xətası, mövqe $i" }

    fun value(depth: Int = 0): Any? {
        require(depth < 200) { "JSON çox dərindir" }
        skip()
        require(i < s.length) { "JSON yarımçıqdır" }
        return when (s[i]) {
            '{' -> {
                i++
                val map = LinkedHashMap<String, Any?>()
                if (!eat('}')) {
                    do {
                        skip()
                        val key = string()
                        expect(':')
                        map[key] = value(depth + 1)
                    } while (eat(','))
                    expect('}')
                }
                map
            }
            '[' -> {
                i++
                val list = ArrayList<Any?>()
                if (!eat(']')) {
                    do { list.add(value(depth + 1)) } while (eat(','))
                    expect(']')
                }
                list
            }
            '"' -> string()
            else -> literal()
        }
    }

    private fun string(): String {
        require(i < s.length && s[i] == '"') { "JSON sətri gözlənilirdi, mövqe $i" }
        i++
        val out = StringBuilder()
        while (i < s.length && s[i] != '"') {
            var c = s[i++]
            if (c == '\\') {
                c = when (val e = s[i++]) {
                    'n' -> '\n'
                    't' -> '\t'
                    'r' -> '\r'
                    'b' -> '\b'
                    'f' -> '\u000C'
                    'u' -> { val code = s.substring(i, i + 4).toInt(16); i += 4; code.toChar() }
                    else -> e
                }
            }
            out.append(c)
        }
        require(i < s.length) { "JSON sətri bağlanmayıb" }
        i++
        return out.toString()
    }

    private fun literal(): Any? {
        val start = i
        while (i < s.length && s[i] !in ",]}" && !s[i].isWhitespace()) i++
        return when (val word = s.substring(start, i)) {
            "true" -> true
            "false" -> false
            "null" -> null
            else -> word.toDouble()
        }
    }
}

object ChatReader {
    private val header = Regex("^\\s*(?:#+\\s*)?\\**([\\p{L}\\p{M} ]{2,20}?)\\**\\s*:\\**\\s*(.*)$")
    private val users = setOf("user", "you", "you said", "human", "istifadeci", "kullanici", "пользователь")
    private val assistants = setOf("assistant", "asistent", "asistan", "ai", "chatgpt", "chatgpt said", "claude", "gemini", "suni intellekt", "ассистент")

    fun read(source: String, title: String? = null): List<Message> {
        val clean = source.removePrefix("\uFEFF").trim()
        if (clean.startsWith("{") || clean.startsWith("[")) {
            val parsed = runCatching { Json(clean).value() }.getOrNull()
            if (parsed != null) return fromJson(parsed, title)
        }
        return fromText(clean)
    }

    private fun Any?.field(key: String): Any? = (this as? Map<*, *>)?.get(key)

    private fun fromJson(root: Any, title: String?): List<Message> {
        val conversations = (root as? List<*> ?: listOf(root))
            .filter { c ->
                val name = (c.field("title") ?: c.field("name")) as? String ?: ""
                title == null || Text.fold(name).contains(Text.fold(title))
            }
            .sortedBy { c ->
                (c.field("create_time") as? Double)?.let { "%020.3f".format(Locale.ROOT, it) }
                    ?: c.field("created_at") as? String ?: ""
            }
        val pairs = mutableListOf<Pair<Role, String>>()
        for (c in conversations) {
            val mapping = c.field("mapping") as? Map<*, *>
            if (mapping != null) {
                // ChatGPT: yalnız ekranda görünən (cari) budaq.
                val chain = mutableListOf<Any?>()
                val seen = HashSet<String>()
                var id = c.field("current_node") as? String
                while (id != null && seen.add(id)) {
                    val node = mapping[id] ?: break
                    chain.add(node)
                    id = node.field("parent") as? String
                }
                chain.reverse()
                for (node in chain) {
                    val message = node.field("message")
                    val role = message.field("author").field("role") as? String
                    val parts = message.field("content").field("parts") as? List<*>
                    add(pairs, role, parts?.filterIsInstance<String>()?.joinToString("\n"))
                }
            } else {
                val list = c.field("chat_messages") as? List<*> ?: continue
                for (message in list) {
                    val blocks = (message.field("content") as? List<*>)
                        ?.filter { it.field("type") == "text" }
                        ?.mapNotNull { it.field("text") as? String }
                        ?.joinToString("\n")
                    val text = if (blocks.isNullOrBlank()) message.field("text") as? String else blocks
                    add(pairs, message.field("sender") as? String, text)
                }
            }
        }
        return pairs.mapIndexed { n, p -> Message(n + 1, p.first, p.second) }
    }

    private fun add(out: MutableList<Pair<Role, String>>, sender: String?, text: String?) {
        val role = when (sender) {
            "user", "human" -> Role.USER
            "assistant" -> Role.ASSISTANT
            else -> return
        }
        if (!text.isNullOrBlank()) out.add(role to text.trim())
    }

    private fun fromText(source: String): List<Message> {
        val result = mutableListOf<Message>()
        var role = Role.USER
        val body = StringBuilder()
        var inCode = false
        fun flush() {
            val text = body.toString().trim()
            if (text.isNotEmpty()) result.add(Message(result.size + 1, role, text))
            body.setLength(0)
        }
        for (line in source.lines()) {
            val match = if (inCode) null else header.find(line)
            val name = match?.let { Text.fold(it.groupValues[1].trim()) }
            if (match != null && name != null && (name in users || name in assistants)) {
                flush()
                role = if (name in users) Role.USER else Role.ASSISTANT
                body.appendLine(match.groupValues[2])
            } else {
                body.appendLine(line)
            }
            if (line.trimStart().startsWith("```")) inCode = !inCode
        }
        flush()
        return result
    }
}

object Engine {
    private val checkbox = Regex("^[-*]?\\s*\\[([ xX])]\\s*(.+)$")
    private val bullet = Regex("^(?:[-*•>#]+|\\d+[.)])\\s*")
    private val link = Regex("https?://[^\\s)\\]>\"'`]+")
    private val secret = Regex("(?:sk-|AIza|gsk_|nvapi-|ghp_)[A-Za-z0-9_\\-]{10,}")
    private val agreement = Regex("^(?:beli|he|oldu|raziyam|ele edek|yes|ok|okay|sure|agreed|evet|olur|tamam|да|согласен)[\\s,.!]*(?:ele edek|edek|olsun|do it|go ahead|let's do it|yapalim)?[\\s.!]*$")
    private val replacedBefore = Regex("^(.*?)\\s(?:evezine|yerine)\\s")
    private val replacedAfter = Regex("(?:instead of|вместо)\\s+(.*)$")

    private class State {
        val items = mutableListOf<Item>()
        val suggestions = mutableListOf<Item>()
    }

    fun analyze(messages: List<Message>): Memory {
        val state = State()
        val code = LinkedHashSet<String>()
        val links = LinkedHashSet<String>()
        for (m in messages) {
            val safe = secret.replace(m.text, "[gizlədildi]")
            Text.codeBlock.findAll(safe).forEach { code.add(it.value) }
            link.findAll(safe).forEach { links.add(it.value.trimEnd('.', ',', ';', ':')) }
            if (m.role == Role.ASSISTANT) {
                state.suggestions.clear()
            } else if (state.suggestions.isNotEmpty() && agreement.matches(Text.fold(safe.trim()))) {
                // Təklif + razılıq = qərar.
                state.suggestions.forEach { add(state.items, it.copy(confidence = Confidence.MEDIUM, updated = m.index)) }
                state.suggestions.clear()
                continue
            }
            Text.clauses(safe).forEach { process(state, m, it) }
            if (m.role == Role.USER) state.suggestions.clear()
        }
        return Memory(state.items, state.suggestions, code.toList(), links.toList(), messages)
    }

    private fun process(state: State, m: Message, raw: String) {
        val items = state.items
        val user = m.role == Role.USER
        val box = checkbox.find(raw)
        val text = (box?.groupValues?.get(2) ?: raw.replace(bullet, "")).replace("**", "").trim().take(300)
        if (text.length < 3) return
        if (box != null) {
            val checked = box.groupValues[1].isNotBlank()
            val item = Item(Type.TASK, text, m.index, Confidence.HIGH, Status.PENDING)
            if (!user) { if (!checked) state.suggestions.add(item) }
            else if (checked) close(items, m, text, Status.COMPLETED, Confidence.HIGH)
            else add(items, item)
            return
        }
        val kind = Rules.classify(text) ?: return
        val unsure = Rules.uncertain(text)
        val level = if (user && !unsure) Confidence.MEDIUM else Confidence.LOW
        when (kind) {
            Kind.CANCEL -> if (user) close(items, m, text, Status.CANCELLED, level)
            Kind.DONE ->
                if (user) close(items, m, text, Status.COMPLETED, level)
                else match(open(items), text)?.let { it.claimed = true }
            Kind.CLEAN ->
                if (user) match(open(items).filter { it.type == Type.ERROR }, text)?.let { change(it, Status.COMPLETED, m.index) }
            Kind.REOPEN -> {
                val old = match(items.filter { it.status == Status.COMPLETED }, text)
                if (old != null) change(old, Status.PENDING, m.index)
                else add(items, Item(Type.ERROR, text, m.index, level, Status.PENDING))
            }
            Kind.NOT_DONE, Kind.FUTURE, Kind.REQUEST, Kind.IMPERATIVE, Kind.TASK -> {
                val item = Item(Type.TASK, text, m.index, level, Status.PENDING)
                if (user) add(items, item) else state.suggestions.add(item)
            }
            Kind.DECISION -> {
                val item = Item(Type.DECISION, text, m.index, level)
                if (!user) state.suggestions.add(item)
                else if (!unsure) {
                    replaceOld(items, text, m.index)
                    add(items, item)
                }
            }
            Kind.ERROR -> add(items, Item(Type.ERROR, text, m.index, level, Status.PENDING))
            Kind.RISK -> add(items, Item(Type.RISK, text, m.index, level, Status.PENDING))
            Kind.GOAL -> if (user) add(items, Item(Type.GOAL, text, m.index, level))
        }
    }

    private fun open(items: List<Item>) =
        items.filter { it.status == Status.PENDING && (it.type == Type.TASK || it.type == Type.ERROR) }

    // Eyni dərəcədə uyğun iki namizəd varsa, avtomatik bağlamır.
    private fun match(candidates: List<Item>, text: String): Item? {
        val wanted = Text.content(text)
        val scored = candidates.map { item ->
            val own = Text.content(item.text)
            val shared = own.intersect(wanted).size
            item to if (shared > 0) shared.toDouble() / own.union(wanted).size else 0.0
        }.filter { it.second >= 0.5 }.sortedByDescending { it.second }
        if (scored.size > 1 && scored[0].second == scored[1].second) return null
        return scored.firstOrNull()?.first
    }

    private fun close(items: MutableList<Item>, m: Message, text: String, status: Status, level: Confidence) {
        val candidates = open(items)
        val vague = Text.content(text).isEmpty()
        // "Düzəldi" kimi qısa cümlə: yalnız bir aydın namizəd varsa bağlanır.
        val found = if (vague) candidates.singleOrNull { it.claimed } ?: candidates.singleOrNull()
        else match(candidates, text)
        if (found != null) change(found, status, m.index)
        else if (!vague) add(items, Item(Type.TASK, text, m.index, Confidence.LOW.takeIf { level != Confidence.HIGH } ?: level, status))
    }

    private fun replaceOld(items: List<Item>, text: String, message: Int) {
        val folded = Text.fold(text)
        val before = replacedBefore.find(folded)?.groupValues?.get(1)?.split(" ")?.takeLast(2)
        val after = replacedAfter.find(folded)?.groupValues?.get(1)?.split(" ")?.take(2)
        val old = Text.content((before ?: after ?: return).joinToString(" "))
        items.filter { it.type == Type.DECISION && it.status == null && Text.content(it.text).any { w -> w in old } }
            .forEach { change(it, Status.CANCELLED, message) }
    }

    private fun change(item: Item, status: Status, message: Int) {
        item.history.add("${item.status} -> $status (mesaj $message)")
        item.status = status
        item.updated = message
        item.claimed = false
    }

    private fun same(a: String, b: String): Boolean {
        if (Text.fold(a).trimEnd('.', '!') == Text.fold(b).trimEnd('.', '!')) return true
        val digits = Regex("\\d+")
        if (digits.findAll(a).map { it.value }.toList() != digits.findAll(b).map { it.value }.toList()) return false
        val x = Text.stems(a)
        val y = Text.stems(b)
        return x.isNotEmpty() && x.intersect(y).size.toDouble() / x.union(y).size >= 0.8
    }

    private fun add(items: MutableList<Item>, item: Item) {
        val old = items.find { it.type == item.type && same(it.text, item.text) }
        if (old == null) {
            items.add(item)
            return
        }
        val status = item.status
        if (status != null && status != old.status) change(old, status, item.updated)
    }

    fun prompt(memory: Memory, lastCount: Int = 12): String = buildString {
        fun section(title: String, lines: List<String>) {
            if (lines.isEmpty()) return
            appendLine("\n## $title")
            lines.forEach { appendLine("- $it") }
        }
        fun line(it: Item) = "${it.text} [mesaj ${it.updated}, ${it.confidence}]"
        fun pick(type: Type, status: Status?) =
            memory.items.filter { it.type == type && it.status == status && !it.claimed }.map { line(it) }

        appendLine("Aşağıdakı layihəni qaldığı yerdən davam etdir. LOW və təsdiqlənməmiş qeydləri istifadəçi ilə dəqiqləşdir.")
        val goals = pick(Type.GOAL, null).ifEmpty {
            listOfNotNull(memory.messages.firstOrNull { it.role == Role.USER }?.text?.let { secret.replace(it, "[gizlədildi]").take(300) })
        }
        section("Məqsəd", goals)
        section("Açıq tapşırıqlar", pick(Type.TASK, Status.PENDING))
        section("AI tamamlandığını deyir, təsdiqlənməyib", memory.items.filter { it.claimed }.map { line(it) })
        section("Açıq xətalar", pick(Type.ERROR, Status.PENDING))
        section("Qərarlar", pick(Type.DECISION, null))
        section("Dəyişdirilmiş qərarlar", pick(Type.DECISION, Status.CANCELLED))
        section("AI təklifləri (təsdiqlənməyib)", memory.suggestions.takeLast(5).map { it.text })
        section("Risklər", pick(Type.RISK, Status.PENDING))
        section("Tamamlanan", pick(Type.TASK, Status.COMPLETED) + pick(Type.ERROR, Status.COMPLETED))
        section("Ləğv edilən", pick(Type.TASK, Status.CANCELLED) + pick(Type.ERROR, Status.CANCELLED))
        section("Linklər", memory.links.takeLast(20))
        if (memory.code.isNotEmpty()) {
            appendLine("\n## Son kod")
            memory.code.takeLast(3).forEach { appendLine(it.take(3000)) }
        }
        appendLine("\n## Son mesajlar")
        memory.messages.takeLast(lastCount).forEach {
            appendLine("${it.role}: ${secret.replace(it.text, "[gizlədildi]").takeLast(1500)}")
        }
    }
}

private fun selfTest() {
    var failed = 0
    fun check(name: String, ok: Boolean) {
        println("${if (ok) "PASS" else "FAIL"} | $name")
        if (!ok) failed++
    }
    fun run(chat: String) = Engine.analyze(ChatReader.read(chat)).items

    val closed = run("İstifadəçi: Claude parseri düzəldilməlidir.\nİstifadəçi: Claude parserini düzəltdim.")
    check("tapşırıq sonradan tamamlanır", closed.size == 1 && closed[0].status == Status.COMPLETED)
    check("inkar", run("User: Login səhifəsi hazır deyil.").singleOrNull()?.status == Status.PENDING)
    check("şəkilçi inkarı", run("User: Hələ PDF oxumanı əlavə etmədim.").singleOrNull()?.status == Status.PENDING)
    check("sual fakt deyil", run("User: Login hazırdır?").isEmpty())
    check("nəzakətli istək", run("User: Login əlavə edə bilərsən?").singleOrNull()?.type == Type.TASK)
    check("ə-siz yazı", run("User: Qerar verdik SQLite istifade edeceyik.").singleOrNull()?.type == Type.DECISION)
    check("AI təklifi qərar deyil", run("Assistant: We will use Firebase.").isEmpty())
    check("razılıq təklifi qərar edir", run("Assistant: We will use Room.\nUser: bəli, elə edək").singleOrNull()?.type == Type.DECISION)
    val claim = run("User: Login səhifəsini əlavə et.\nAssistant: Login səhifəsi əlavə edildi.")
    check("AI iddiası tapşırığı bağlamır", claim.singleOrNull()?.claimed == true && claim[0].status == Status.PENDING)
    val replaced = run("User: SQLite istifadə edəcəyik.\nUser: SQLite əvəzinə Room istifadə edəcəyik.")
    check("qərar dəyişir", replaced.count { it.status == null } == 1)
    check("rus dili", run("User: PDF не работает.").singleOrNull()?.type == Type.ERROR)
    check("xəta yoxdur", run("User: Xəta yoxdur.").isEmpty())
    val gpt = """{"current_node":"c","mapping":{
        "a":{"parent":null,"message":{"author":{"role":"user"},"content":{"parts":["salam"]}}},
        "b":{"parent":"a","message":{"author":{"role":"assistant"},"content":{"parts":["old"]}}},
        "c":{"parent":"a","message":{"author":{"role":"assistant"},"content":{"parts":["new"]}}}}}"""
    check("ChatGPT cari budaq", ChatReader.read(gpt).map { it.text } == listOf("salam", "new"))
    val claude = """[{"name":"A","chat_messages":[{"sender":"human","text":"salam"},
        {"sender":"assistant","content":[{"type":"text","text":"hi"}]}]}]"""
    check("Claude ixracı", ChatReader.read(claude).map { it.role } == listOf(Role.USER, Role.ASSISTANT))
    println("Uğursuz: $failed")
    if (failed > 0) exitProcess(1)
}

fun main(args: Array<String>) {
    if ("--test" in args) return selfTest()
    val title = args.firstOrNull { it.startsWith("--title=") }?.substringAfter("=")
    val output = args.firstOrNull { it.startsWith("--out=") }?.substringAfter("=")
    val files = args.filterNot { it.startsWith("--") }.map { File(it) }
    if (files.isEmpty() || files.any { !it.isFile }) {
        println("İstifadə: java -jar engine.jar [--title=ad] [--out=prompt.txt] fayl...")
        exitProcess(2)
    }
    val messages = files.flatMap { ChatReader.read(it.readText(), title) }
        .mapIndexed { n, m -> m.copy(index = n + 1) }
    if (messages.isEmpty()) {
        println("Mesaj tapılmadı: format və ya --title adını yoxlayın.")
        exitProcess(3)
    }
    val result = Engine.prompt(Engine.analyze(messages))
    if (output == null) println(result) else File(output).writeText(result)
}
