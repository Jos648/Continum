package com.projectmemory.core.engine

import com.projectmemory.core.model.CodeBlock
import com.projectmemory.core.model.Confidence
import com.projectmemory.core.model.ImportWarning
import com.projectmemory.core.model.Item
import com.projectmemory.core.model.Kind
import com.projectmemory.core.model.Memory
import com.projectmemory.core.model.Message
import com.projectmemory.core.model.Role
import com.projectmemory.core.model.Status
import com.projectmemory.core.model.Type
import com.projectmemory.core.rules.Rules
import com.projectmemory.core.text.Text

object Engine {
    private val checkbox = Regex("^[-*]?\\s*\\[([ xX])]\\s*(.+)$")
    private val bullet = Regex("^(?:[-*•>#]+|\\d+[.)])\\s*")
    private val link = Regex("https?://[^\\s)\\]>\"'`]+")
    private val secret = Regex(
        "(?:sk-|AIza|gsk_|nvapi-|ghp_|glpat-|AKIA)[A-Za-z0-9_\\-]{10,}|" +
            "xox[baprs]-[A-Za-z0-9\\-]{10,}|" +
            "Bearer\\s+[A-Za-z0-9._\\-]{20,}"
    )
    private val agreement = Regex(
        "^(?:beli|he|oldu|raziyam|ele edek|yes|ok|okay|sure|agreed|evet|olur|tamam|да|согласен|хорошо)" +
            "[\\s,.!]*(?:ele edek|edek|olsun|do it|go ahead|let's do it|yapalim)?[\\s.!]*$"
    )
    // Multilingual decision replacement patterns (Weakness #7).
    private val replacedBefore = Regex("^(.*?)\\s+(?:evezine|yerine)\\b")
    private val replacedAfter = Regex("(?:instead of|rather than|вместо)\\s+(.+?)(?:\\s+(?:use|will|we|let's|будем|возьмём|возьмем|istifade|kullan|,|\\.)|$)")
    private val replacedFromTo = Regex(
        "(?:switched|migrated|moved|transitioned)\\s+from\\s+(.+?)\\s+to\\s+|" +
            "(?:replaced|replace)\\s+(.+?)\\s+with\\s+|" +
            "(?:dropped|drop)\\s+(.+?)\\s+(?:for|in favor of|and used?)\\s+|" +
            "(?:no longer using|no longer use)\\s+(.+?)(?:[,.;]|$)|" +
            "(?:перешли|переходим)\\s+с\\s+(.+?)\\s+на\\s+|" +
            "(?:заменили|заменим)\\s+(.+?)\\s+на\\s+|" +
            "(?:отказались от|больше не используем)\\s+(.+?)(?:\\s+в пользу|[,.;]|$)|" +
            "(?:^|[,;]\\s*)([\\p{L}\\p{N}_-]+)(?:-?(?:den|dan|ten|tan|dən|'den|'dan|'ten|'tan))\\s+[\\p{L}\\p{N}_-]+(?:-?(?:a|e|ya|ye|'a|'e|'ya|'ye))\\s+(?:kecdik|gectik)|" +
            "(?:^|[,;]\\s*)([\\p{L}\\p{N}_-]+)(?:-?(?:i|ni|u|nu|'i|'u))\\s+.+?\\s+(?:evez etdik|degistirdik)|" +
            "(?:^|[,;]\\s*)([\\p{L}\\p{N}_-]+)(?:-?(?:den|dan|ten|tan|'den|'dan|'ten|'tan))\\s+(?:imtina etdik|vazgectik|vazgecip)|" +
            "(?:artik|artiq)\\s+([\\p{L}\\p{N}_-]+)\\s+(?:degil|deyil|istifade etmirik|kullanmiyoruz)"
    )
    private val digits = Regex("\\d+")

    private class State {
        val items = mutableListOf<Item>()
        val suggestions = mutableListOf<Item>()
    }

    fun analyze(
        messages: List<Message>,
        warnings: List<ImportWarning> = emptyList()
    ): Memory {
        val state = State()
        val codeRaw = LinkedHashSet<String>()
        val codeBlocks = mutableListOf<CodeBlock>()
        val links = LinkedHashSet<String>()
        var maskedCount = 0

        for (m in messages) {
            val matches = secret.findAll(m.text).count()
            maskedCount += matches
            val safe = if (matches > 0) secret.replace(m.text, "[gizlədildi]") else m.text

            val extractedBlocks = Text.extractCodeBlocks(safe, m.index)
            extractedBlocks.forEach { block ->
                if (codeRaw.add(block.raw)) {
                    codeBlocks.add(block)
                }
            }
            link.findAll(safe).forEach { links.add(it.value.trimEnd('.', ',', ';', ':')) }

            if (m.role == Role.ASSISTANT) {
                state.suggestions.clear()
            } else if (m.role == Role.USER &&
                state.suggestions.isNotEmpty() &&
                agreement.matches(Text.fold(safe.trim()))
            ) {
                // Assistant suggestion + explicit USER agreement = confirmed decision.
                state.suggestions.forEach {
                    add(
                        state.items,
                        it.copy(
                            confidence = Confidence.MEDIUM,
                            updated = m.index,
                            history = it.history.toMutableList()
                        )
                    )
                }
                state.suggestions.clear()
                continue
            }

            Text.clauses(safe).forEach { process(state, m, it) }
            if (m.role == Role.USER) state.suggestions.clear()
        }

        return Memory(
            items = state.items,
            suggestions = state.suggestions,
            code = codeRaw.toList(),
            links = links.toList(),
            messages = messages,
            codeBlocks = codeBlocks,
            warnings = warnings,
            maskedSecretCount = maskedCount
        )
    }

    /**
     * Merges a fresh analysis result into previously stored items WITHOUT overwriting
     * user manual edits, user confirmations, user status changes, or user deletions.
     */
    fun mergePreservingEdits(existing: List<Item>, incoming: List<Item>): List<Item> {
        val result = mutableListOf<Item>()
        val existingByKey = existing.associateBy { it.id }.toMutableMap()

        for (next in incoming) {
            val prev = existingByKey.remove(next.id)
                ?: existingByKey.values.find { it.type == next.type && same(it.text, next.text) }
                    ?.also { existingByKey.remove(it.id) }

            if (prev == null) {
                result.add(next)
            } else if (prev.isUserEdited || prev.isUserConfirmed || prev.isDeletedByUser) {
                // Preserve user authority unconditionally across re-imports.
                result.add(prev)
            } else {
                result.add(next)
            }
        }
        // Keep any remaining user-created/edited/deleted tombstones.
        existingByKey.values.forEach { result.add(it) }
        return result
    }

    private fun process(state: State, m: Message, raw: String) {
        val items = state.items
        val user = m.role == Role.USER
        val assistant = m.role == Role.ASSISTANT
        val unknown = m.role == Role.UNKNOWN

        val box = checkbox.find(raw)
        val text = (box?.groupValues?.get(2) ?: raw.replace(bullet, ""))
            .replace("**", "")
            .trim()
            .take(300)
        if (text.length < 3) return

        if (box != null) {
            val checked = box.groupValues[1].isNotBlank()
            val conf = if (unknown) Confidence.LOW else Confidence.HIGH
            val item = Item(Type.TASK, text, m.index, conf, Status.PENDING)
            when {
                unknown -> if (!checked) state.suggestions.add(item)
                assistant -> if (!checked) state.suggestions.add(item)
                checked -> close(items, m, text, Status.COMPLETED, Confidence.HIGH)
                else -> add(items, item)
            }
            return
        }

        val kind = Rules.classify(text) ?: return
        val unsure = Rules.uncertain(text)
        val level = if (user && !unsure) Confidence.MEDIUM else Confidence.LOW

        when (kind) {
            Kind.CANCEL -> if (user) close(items, m, text, Status.CANCELLED, level)
            Kind.DONE ->
                when {
                    user -> close(items, m, text, Status.COMPLETED, level)
                    assistant -> match(open(items), text)?.let { it.claimed = true }
                    // UNKNOWN role must never close or claim a user task.
                }
            Kind.CLEAN ->
                if (user) {
                    match(open(items).filter { it.type == Type.ERROR }, text)
                        ?.let { change(it, Status.COMPLETED, m.index) }
                }
            Kind.REOPEN -> {
                if (user) {
                    val old = match(items.filter { it.status == Status.COMPLETED }, text)
                    if (old != null) change(old, Status.PENDING, m.index)
                    else add(items, Item(Type.ERROR, text, m.index, level, Status.PENDING))
                } else {
                    state.suggestions.add(Item(Type.ERROR, text, m.index, Confidence.LOW, Status.PENDING))
                }
            }
            Kind.IN_PROGRESS -> {
                if (user) {
                    val existing = match(open(items).filter { it.type == Type.TASK }, text)
                    if (existing != null) change(existing, Status.IN_PROGRESS, m.index)
                    else add(items, Item(Type.TASK, text, m.index, level, Status.IN_PROGRESS))
                } else {
                    state.suggestions.add(Item(Type.TASK, text, m.index, Confidence.LOW, Status.IN_PROGRESS))
                }
            }
            Kind.BLOCKED -> {
                if (user) {
                    val existing = match(open(items).filter { it.type == Type.TASK }, text)
                    if (existing != null) change(existing, Status.BLOCKED, m.index)
                    else add(items, Item(Type.TASK, text, m.index, level, Status.BLOCKED))
                } else {
                    state.suggestions.add(Item(Type.TASK, text, m.index, Confidence.LOW, Status.BLOCKED))
                }
            }
            Kind.NOT_DONE, Kind.FUTURE, Kind.REQUEST, Kind.IMPERATIVE, Kind.TASK -> {
                val item = Item(Type.TASK, text, m.index, level, Status.PENDING)
                if (user) add(items, item) else state.suggestions.add(item)
            }
            Kind.DECISION -> {
                val item = Item(Type.DECISION, text, m.index, level)
                if (!user) {
                    state.suggestions.add(item)
                } else if (!unsure) {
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
        items.filter {
            !it.isDeletedByUser &&
                (it.status == Status.PENDING || it.status == Status.IN_PROGRESS || it.status == Status.BLOCKED) &&
                (it.type == Type.TASK || it.type == Type.ERROR)
        }

    // Do not auto-close when two candidates tie with the exact same similarity score.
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

    private fun close(
        items: MutableList<Item>,
        m: Message,
        text: String,
        status: Status,
        level: Confidence
    ) {
        val candidates = open(items)
        val vague = Text.content(text).isEmpty()
        val found = if (vague) candidates.singleOrNull { it.claimed } ?: candidates.singleOrNull()
        else match(candidates, text)
        if (found != null) change(found, status, m.index)
        else if (!vague) {
            val resolvedLevel = if (level == Confidence.HIGH) Confidence.HIGH else Confidence.LOW
            add(items, Item(Type.TASK, text, m.index, resolvedLevel, status))
        }
    }

    private fun extractReplacedTargets(folded: String): Set<String> {
        val collected = LinkedHashSet<String>()
        replacedBefore.find(folded)?.groupValues?.get(1)
            ?.split(Regex("\\s+"))
            ?.takeLast(2)
            ?.joinToString(" ")
            ?.let { collected.addAll(Text.content(it)) }
        replacedAfter.find(folded)?.groupValues?.get(1)
            ?.split(Regex("\\s+"))
            ?.take(2)
            ?.joinToString(" ")
            ?.let { collected.addAll(Text.content(it)) }
        for (match in replacedFromTo.findAll(folded)) {
            val captured = match.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: continue
            collected.addAll(Text.content(captured.split(Regex("\\s+")).take(2).joinToString(" ")))
        }
        return collected
    }

    private fun replaceOld(items: List<Item>, text: String, message: Int) {
        val old = extractReplacedTargets(Text.fold(text))
        if (old.isEmpty()) return
        items.filter {
            !it.isDeletedByUser &&
                it.type == Type.DECISION &&
                it.status == null &&
                Text.content(it.text).any { w -> w in old }
        }.forEach { change(it, Status.CANCELLED, message) }
    }

    private fun change(item: Item, status: Status, message: Int) {
        item.history.add("${item.status} -> $status (mesaj $message)")
        item.status = status
        item.updated = message
        item.claimed = false
    }

    private fun same(a: String, b: String): Boolean {
        if (Text.fold(a).trimEnd('.', '!') == Text.fold(b).trimEnd('.', '!')) return true
        if (digits.findAll(a).map { it.value }.toList() != digits.findAll(b).map { it.value }.toList()) {
            return false
        }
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

    fun maskSecrets(value: String): String = secret.replace(value, "[gizlədildi]")

    fun countSecrets(messages: List<Message>): Int =
        messages.sumOf { secret.findAll(it.text).count() }

    fun prompt(
        memory: Memory,
        lastCount: Int = 12,
        maxTotalChars: Int = 24_000
    ): String {
        val visibleItems = memory.items.filterNot { it.isDeletedByUser }
        var completedLimit = 50
        var messageCount = lastCount.coerceAtLeast(0)

        fun render(): String = buildString {
            fun section(title: String, lines: List<String>) {
                if (lines.isEmpty()) return
                appendLine("\n## $title")
                lines.forEach { appendLine("- $it") }
            }

            fun line(it: Item): String {
                val flags = buildList {
                    add("mesaj ${it.updated}")
                    add(it.confidence.name)
                    if (it.isUserEdited) add("əl ilə düzəldilib")
                    if (it.isUserConfirmed) add("təsdiqlənib")
                }.joinToString(", ")
                return "${it.text} [$flags]"
            }

            fun pick(type: Type, status: Status?) =
                visibleItems.filter { it.type == type && it.status == status && !it.claimed }.map { line(it) }

            appendLine("Aşağıdakı layihəni qaldığı yerdən davam etdir. LOW, UNKNOWN və təsdiqlənməmiş qeydləri istifadəçi ilə dəqiqləşdir.")
            if (memory.maskedSecretCount > 0) {
                appendLine("Qeyd: ${memory.maskedSecretCount} ədəd açara bənzər sətir avtomatik [gizlədildi].")
            }

            val goals = pick(Type.GOAL, null).ifEmpty {
                listOfNotNull(
                    memory.messages.firstOrNull { it.role == Role.USER }?.text
                        ?.let { maskSecrets(it).take(300) }
                )
            }
            section("Məqsəd", goals)
            section(
                "Açıq tapşırıqlar",
                pick(Type.TASK, Status.PENDING) +
                    pick(Type.TASK, Status.IN_PROGRESS) +
                    pick(Type.TASK, Status.BLOCKED)
            )
            section(
                "AI tamamlandığını deyir, təsdiqlənməyib",
                visibleItems.filter { it.claimed }.map { line(it) }
            )
            section("Açıq xətalar", pick(Type.ERROR, Status.PENDING))
            section("Qərarlar", pick(Type.DECISION, null))
            section("Dəyişdirilmiş qərarlar", pick(Type.DECISION, Status.CANCELLED))
            section(
                "Təsdiqlənməmiş təkliflər / namizədlər",
                memory.suggestions.takeLast(8).map { "${it.text} [${it.confidence}]" }
            )
            section("Risklər", pick(Type.RISK, Status.PENDING))
            val completed = (pick(Type.TASK, Status.COMPLETED) + pick(Type.ERROR, Status.COMPLETED))
                .takeLast(completedLimit)
            section("Tamamlanan", completed)
            section("Ləğv edilən", pick(Type.TASK, Status.CANCELLED) + pick(Type.ERROR, Status.CANCELLED))
            section("Linklər", memory.links.takeLast(20))

            if (memory.code.isNotEmpty()) {
                appendLine("\n## Son kod")
                memory.code.takeLast(3).forEach { appendLine(it.take(3000)) }
            }

            if (messageCount > 0 && memory.messages.isNotEmpty()) {
                appendLine("\n## Son mesajlar")
                memory.messages.takeLast(messageCount).forEach {
                    appendLine("${it.role}: ${maskSecrets(it.text).takeLast(1500)}")
                }
            }
        }

        var output = render()
        // When over budget, trim oldest completed items first, then oldest messages.
        while (output.length > maxTotalChars && completedLimit > 0) {
            completedLimit = (completedLimit / 2).let { if (it < 3) 0 else it }
            output = render()
        }
        while (output.length > maxTotalChars && messageCount > 0) {
            messageCount = (messageCount - 2).coerceAtLeast(0)
            output = render()
        }
        return output
    }
}
