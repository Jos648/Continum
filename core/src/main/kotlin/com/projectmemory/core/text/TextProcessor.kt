package com.projectmemory.core.text

import com.projectmemory.core.model.CodeBlock
import java.text.Normalizer
import java.util.Locale

/**
 * Pluggable stemming strategy.
 * Default is a lightweight, zero-dependency, non-GPL rule-based morphological suffix stripper
 * covering Azerbaijani, Turkish, English, and Russian inflectional forms.
 * External stemmers (e.g., Snowball) should only be plugged in after benchmark verification.
 */
interface StemStrategy {
    fun stem(foldedWord: String): String
}

object MorphologicalStemmer : StemStrategy {
    private val cyrillicRange = '\u0400'..'\u04FF'

    // Longest-first Russian inflectional suffixes (no GPL dictionary used).
    private val ruSuffixes = listOf(
        "иями", "ями", "ами", "его", "ого", "ему", "ому", "ими", "ыми",
        "ость", "ение", "ание", "ать", "ять", "ить", "еть", "уют",
        "ах", "ях", "ов", "ев", "ей", "ий", "ый", "ой", "ая", "яя",
        "ое", "ее", "ые", "ие", "ам", "ям", "ом", "ем", "ют", "ят",
        "ы", "и", "а", "я", "о", "е", "у", "ю"
    )

    // Longest-first Azerbaijani / Turkish inflectional suffixes (folded Latin).
    private val trAzSuffixes = listOf(
        "larimizdan", "lerimizden", "ilmelidir", "ilmalidir",
        "madilar", "mediler", "misiniz", "mayacaq", "meyecek",
        "larimiz", "lerimiz", "larina", "lerine", "larini", "lerini",
        "lardan", "lerden", "dirlar", "dirler", "malidir", "melidir",
        "ini", "uni", "nin", "nun", "dan", "den", "tan", "ten",
        "lar", "ler", "dir", "dur", "tir", "tur", "mis", "mus",
        "diq", "dik", "duq", "duk", "maq", "mek", "dim", "dum",
        "tim", "tum", "sin", "sun", "ni", "nu", "na", "ne",
        "da", "de", "ta", "te", "la", "le", "in", "un", "im", "um",
        "ya", "ye", "ib", "ub", "di", "du", "ti", "tu", "i", "u"
    )

    // English safe inflectional suffixes (checked before generic vowel stripping).
    private val enPreserveTail = listOf("ss", "us", "is")
    private val enIrregular = mapOf(
        "running" to "run",
        "stopped" to "stop",
        "dropped" to "drop",
        "planned" to "plan",
        "skipped" to "skip",
        "crashes" to "crash",
        "crashed" to "crash",
        "fixes" to "fix",
        "fixed" to "fix",
        "boxes" to "box",
        "classes" to "class",
        "passes" to "pass",
        "passed" to "pass",
        "failed" to "fail",
        "fails" to "fail",
        "added" to "add",
        "adds" to "add",
        "tests" to "test",
        "tested" to "test",
        "testing" to "test"
    )

    private fun isCyrillic(word: String): Boolean =
        word.any { it in cyrillicRange }

    override fun stem(foldedWord: String): String {
        if (foldedWord.length <= 3) return foldedWord
        enIrregular[foldedWord]?.let { return it }

        if (isCyrillic(foldedWord)) {
            for (suffix in ruSuffixes) {
                if (foldedWord.endsWith(suffix)) {
                    val minRoot = if (suffix.length == 1) 4 else 3
                    val candidateLen = foldedWord.length - suffix.length
                    if (candidateLen >= minRoot) {
                        return foldedWord.substring(0, candidateLen)
                    }
                }
            }
            return foldedWord
        }

        // Preserve short common Latin words that end in -s/-us/-ss/-is
        if (enPreserveTail.any { foldedWord.endsWith(it) }) {
            return foldedWord
        }

        // English suffixes
        when {
            foldedWord.length > 7 && foldedWord.endsWith("ings") -> return foldedWord.dropLast(4)
            foldedWord.length > 6 && foldedWord.endsWith("ing") -> return foldedWord.dropLast(3)
            foldedWord.length > 6 && foldedWord.endsWith("ies") -> return foldedWord.dropLast(3) + "y"
            foldedWord.length > 6 && foldedWord.endsWith("ied") -> return foldedWord.dropLast(3) + "y"
            foldedWord.length > 6 && foldedWord.endsWith("ment") -> return foldedWord.dropLast(4)
            foldedWord.length > 6 && foldedWord.endsWith("ness") -> return foldedWord.dropLast(4)
            foldedWord.length > 6 && foldedWord.endsWith("tion") -> return foldedWord.dropLast(4)
            foldedWord.length > 5 && foldedWord.endsWith("ers") -> return foldedWord.dropLast(1)
            foldedWord.length > 5 && foldedWord.endsWith("ses") -> return foldedWord.dropLast(2)
            foldedWord.length > 5 && foldedWord.endsWith("xes") -> return foldedWord.dropLast(2)
            foldedWord.length > 5 && foldedWord.endsWith("ches") -> return foldedWord.dropLast(2)
            foldedWord.length > 5 && foldedWord.endsWith("shes") -> return foldedWord.dropLast(2)
            foldedWord.length > 5 && foldedWord.endsWith("ed") -> {
                val base = foldedWord.dropLast(2)
                return if (base.length >= 3) base else foldedWord
            }
        }

        // Azerbaijani & Turkish inflectional suffixes (keep root >= 4 for 1-char suffixes to avoid mangling tech terms)
        for (suffix in trAzSuffixes) {
            if (foldedWord.endsWith(suffix)) {
                val candidateLen = foldedWord.length - suffix.length
                val minRoot = when {
                    suffix.length == 1 -> 5
                    suffix.length == 2 -> 4
                    else -> 3
                }
                if (candidateLen >= minRoot) {
                    return foldedWord.substring(0, candidateLen)
                }
            }
        }

        // Simple English plural -s (skip trailing 's' already checked above and tech names)
        if (foldedWord.length >= 5 && foldedWord.endsWith("s") && !foldedWord.endsWith("es")) {
            return foldedWord.dropLast(1)
        }
        return foldedWord
    }
}

object Text {
    private val az: Locale = Locale.forLanguageTag("az")
    private val letters = mapOf(
        'ə' to 'e', 'ı' to 'i', 'ö' to 'o', 'ü' to 'u',
        'ğ' to 'g', 'ş' to 's', 'ç' to 'c', '’' to '\''
    )

    @Volatile
    var stemStrategy: StemStrategy = MorphologicalStemmer

    // Supports language tags like c++, c#, objective-c, vb.net, f#, pl/sql, optional indentation,
    // tilde fences (~~~), and both LF & CRLF endings.
    val codeBlock: Regex = Regex(
        "(```|~~~)[ \\t]*([A-Za-z0-9_+.#\\-/]*)[ \\t]*\\r?\\n([\\s\\S]*?)\\1"
    )
    private val unclosedFence: Regex = Regex(
        "(?:```|~~~)[ \\t]*[A-Za-z0-9_+.#\\-/]*[ \\t]*\\r?\\n[\\s\\S]*$"
    )
    private val clauseSplit: Regex = Regex(
        "\\n+|(?<=[.!?;])\\s+|,\\s*(?=(?i:amma|lakin|ancak|fakat|but|но|однако)\\s)"
    )
    private val nonWord: Regex = Regex("[^\\p{L}\\p{N}]+")

    fun normalizeNewlines(value: String): String =
        value.replace("\r\n", "\n").replace('\r', '\n')

    fun fold(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFC)
            .lowercase(az)
            .map { letters[it] ?: it }
            .joinToString("")

    fun extractCodeBlocks(value: String, sourceMessage: Int): List<CodeBlock> {
        val normalized = normalizeNewlines(value)
        return codeBlock.findAll(normalized).map { match ->
            CodeBlock(
                language = match.groupValues[2].trim().lowercase(Locale.ROOT),
                raw = match.value,
                sourceMessage = sourceMessage
            )
        }.toList()
    }

    fun stripCodeBlocks(value: String): String {
        val normalized = normalizeNewlines(value)
        val withoutClosed = normalized.replace(codeBlock, "\n")
        return withoutClosed.replace(unclosedFence, "\n")
    }

    // Opposite conjunctions terminate negation scope (NegEx termination principle).
    fun clauses(value: String): List<String> =
        stripCodeBlocks(value)
            .split(clauseSplit)
            .map { it.trim() }
            .filter { it.length >= 3 }

    fun stems(value: String): Set<String> =
        fold(value).split(nonWord)
            .filter { it.length >= 3 }
            .map { stemStrategy.stem(it) }
            .filter { it.length >= 2 }
            .toSet()

    // Generic verbs, stop-words, and filler words that do not identify a task's or decision's topic.
    private val generic: Set<String> = stems(
        // Azerbaijani (with & without ə)
        "əlavə elave düzəlt duzelt düzəldilməlidir duzeldilmelidir düzəltdim duzeltdim düzəldi duzeldi " +
            "yarat yoxla dəyiş deyis hazır hazir hazırla hazirla hazırdır hazirdir tamamlandı tamamlandi " +
            "tamamlanıb tamamlanib tamam bitdi işləmir islemir işlədi isledi işləyir isleyir lazım lazim " +
            "edildi edilməlidir edilmelidir olundu etdim etdik edək edek yazdım yazdim xəta xeta səhv sehv " +
            "artıq artiq indi deyil düzgün duzgun qərar qerar verdik seçdik secdik istifadə istifade " +
            "edəcəyik edeceyik edecik işlədəcəyik isledeceyik keçdik kecdik əvəz evez əvəzinə evezine " +
            "yerinə yerine imtina sağ sag təşəkkür tesekkur ki ilə ile üçün ucun bu və ve " +
            // Turkish
            "ekle eklendi düzelt duzeltildi hata sorun kararı karari kullanacağız kullanacagiz " +
            "kullanıyoruz kullaniyoruz seçtik sectik geçtik gectik yerine değiştir değiştirdik " +
            "yapıldı yapildi yapılacak yapilacak gerekiyor lazım bitti çözüldü cozuldu hazır " +
            // English
            "fix fixed add added done error errors bug bugs works work working now this that with " +
            "from into over rather than instead please decided decide decision use used using will " +
            "switch switched replace replaced migrate migrated move moved drop dropped change changed " +
            "prefer chose picked let going the and for are was were has have been not " +
            // Russian
            "добавить добавь добавлено исправить исправь исправлено починить починил готово сделано " +
            "выполнено завершено работает ошибка ошибки баг проблема сбой решили решение выбрали " +
            "будем использовать перешли переходим заменили заменим вместо отказались пользу " +
            "больше используем для чтобы это или на из от"
    )

    fun content(value: String): Set<String> = stems(value) - generic
}
