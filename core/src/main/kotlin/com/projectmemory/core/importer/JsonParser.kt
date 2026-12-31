package com.projectmemory.core.importer

/**
 * Minimal zero-dependency JSON parser for ChatGPT and Claude exports.
 * Hardened against truncated escapes, bad unicode digits, invalid numbers,
 * deep nesting, and trailing garbage.
 */
class Json(private val s: String) {
    private var i = 0

    private fun skip() {
        while (i < s.length && s[i].isWhitespace()) i++
    }

    private fun eat(c: Char): Boolean {
        skip()
        if (i < s.length && s[i] == c) {
            i++
            return true
        }
        return false
    }

    private fun expect(c: Char) {
        require(eat(c)) { "JSON xətası: '$c' gözlənilirdi, mövqe $i" }
    }

    fun parseRoot(): Any? {
        val result = value(0)
        skip()
        require(i == s.length) { "JSON sonunda gözlənilməz simvol, mövqe $i" }
        return result
    }

    fun value(depth: Int = 0): Any? {
        require(depth < MAX_DEPTH) { "JSON çox dərindir (limit $MAX_DEPTH)" }
        skip()
        require(i < s.length) { "JSON yarımçıqdır, mövqe $i" }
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
                    do {
                        list.add(value(depth + 1))
                    } while (eat(','))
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
                require(i < s.length) { "JSON escape yarımçıqdır, mövqe $i" }
                c = when (val e = s[i++]) {
                    '"' -> '"'
                    '\\' -> '\\'
                    '/' -> '/'
                    'n' -> '\n'
                    't' -> '\t'
                    'r' -> '\r'
                    'b' -> '\b'
                    'f' -> '\u000C'
                    'u' -> {
                        require(i + 4 <= s.length) { "JSON unicode escape yarımçıqdır, mövqe $i" }
                        val hex = s.substring(i, i + 4)
                        val code = hex.toIntOrNull(16)
                            ?: throw IllegalArgumentException("Yanlış unicode escape '\\u$hex', mövqe $i")
                        i += 4
                        code.toChar()
                    }
                    else -> throw IllegalArgumentException("Naməlum JSON escape '\\$e', mövqe $i")
                }
            } else {
                require(c.code >= 0x20) { "JSON sətrində icazəsiz idarəedici simvol, mövqe ${i - 1}" }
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
        val word = s.substring(start, i)
        require(word.isNotEmpty()) { "JSON dəyəri gözlənilirdi, mövqe $start" }
        return when (word) {
            "true" -> true
            "false" -> false
            "null" -> null
            else -> {
                require(JSON_NUMBER.matches(word)) { "Yanlış JSON ədədi '$word', mövqe $start" }
                word.toDoubleOrNull()?.takeIf { it.isFinite() }
                    ?: throw IllegalArgumentException("JSON ədədi həddi aşdı '$word'")
            }
        }
    }

    companion object {
        private const val MAX_DEPTH = 128
        private val JSON_NUMBER = Regex("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")
    }
}
