package com.projectmemory.core

import com.projectmemory.core.engine.Engine
import com.projectmemory.core.engine.MessageMerger
import com.projectmemory.core.importer.ChatReader
import com.projectmemory.core.importer.HtmlTextExtractor
import com.projectmemory.core.importer.ZipImporter
import com.projectmemory.core.model.Confidence
import com.projectmemory.core.model.Item
import com.projectmemory.core.model.Message
import com.projectmemory.core.model.Role
import com.projectmemory.core.model.SourceFormat
import com.projectmemory.core.model.Status
import com.projectmemory.core.model.Type
import com.projectmemory.core.text.Text
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess

private fun buildZipBytes(entries: List<Pair<String, String>>): ByteArray {
    val bos = ByteArrayOutputStream()
    ZipOutputStream(bos).use { zos ->
        for ((name, content) in entries) {
            zos.putNextEntry(ZipEntry(name))
            zos.write(content.toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }
    }
    return bos.toByteArray()
}

fun main() {
    var passed = 0
    var failed = 0

    fun check(name: String, ok: Boolean, detail: String = "") {
        if (ok) {
            passed++
            println("PASS | $name")
        } else {
            failed++
            println("FAIL | $name${if (detail.isNotEmpty()) " | $detail" else ""}")
        }
    }

    fun run(chat: String) = Engine.analyze(ChatReader.read(chat)).items

    // === ORIGINAL 14 TESTS FROM Engine.kt (preserved verbatim) ===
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

    // === 3 KNOWN BUG REGRESSION TESTS ===
    val cppChat = "User: Nümunə:\n```c++\n// TODO fix error bug crash\nint main() { return 0; }\n```\n```c#\n// error must be done\nclass A {}\n```\n```objective-c\n// bug\n```"
    val cppMemory = Engine.analyze(ChatReader.read(cppChat))
    val langs = cppMemory.codeBlocks.map { it.language }
    check(
        "bug1: c++, c#, objective-c kod blokları tanınır",
        langs == listOf("c++", "c#", "objective-c"),
        "actual=$langs"
    )
    check(
        "bug1: c++/c# kod daxilindəki error/TODO qaydalara düşmür",
        cppMemory.items.isEmpty(),
        "actual=${cppMemory.items}"
    )

    val crlfJson = """[{"name":"CRLF","chat_messages":[{"sender":"user","text":"Salam\r\n```c++\r\n// error bug failed crash\r\n// task must fix login\r\n```\r\nXəta yoxdur."}]}]"""
    val crlfMemory = Engine.analyze(ChatReader.read(crlfJson))
    check(
        "bug2: JSON daxilində CRLF kod bloku çıxarılır",
        crlfMemory.codeBlocks.size == 1 && crlfMemory.codeBlocks[0].language == "c++",
        "codeBlocks=${crlfMemory.codeBlocks}"
    )
    check(
        "bug2: JSON daxilində CRLF kod bloku qaydalara düşmür",
        crlfMemory.items.isEmpty(),
        "actual=${crlfMemory.items}"
    )

    val headerless = "We will use Firebase.\nI fixed the login page.\nDatabase error occurred."
    val headerlessRes = ChatReader.readDetailed(headerless, fileName = "pasted.txt")
    check(
        "bug3: rol başlığı olmayan mətn UNKNOWN olur",
        headerlessRes.messages.isNotEmpty() && headerlessRes.messages.all { it.role == Role.UNKNOWN },
        "roles=${headerlessRes.messages.map { it.role }}"
    )
    check(
        "bug3: rol başlığı yoxdur xəbərdarlığı verilir",
        headerlessRes.warnings.any { it.code == "NO_ROLE_HEADERS" }
    )
    val headerlessMem = Engine.analyze(headerlessRes.messages)
    check(
        "bug3: UNKNOWN mətn təsdiqlənmiş qərar yaratmır",
        headerlessMem.items.none { it.type == Type.DECISION } && headerlessMem.suggestions.any { it.type == Type.DECISION },
        "items=${headerlessMem.items}, suggestions=${headerlessMem.suggestions}"
    )

    // UNKNOWN message must not close an existing USER task.
    val unknownClose = Engine.analyze(
        listOf(
            Message(1, Role.USER, "Login səhifəsini əlavə et."),
            Message(2, Role.UNKNOWN, "Login səhifəsi hazırdır.")
        )
    )
    check(
        "bug3: UNKNOWN mesaj istifadəçi tapşırığını bağlamır",
        unknownClose.items.singleOrNull()?.status == Status.PENDING
    )

    // === EDGE CASE & SECURITY TESTS (CYCLE 2) ===
    // 1. Empty file
    val emptyRes = ChatReader.readDetailed("   \n\t  ", fileName = "empty.txt")
    check("boş fayl xəbərdarlıq verir", emptyRes.messages.isEmpty() && emptyRes.warnings.any { it.code == "EMPTY_FILE" })

    // 2. Corrupt JSON variants (must never throw)
    val badJsons = listOf(
        "{\"a\": \"abc\\",
        """{"a": "\u12"}""",
        """{"a": "\uZZZZ"}""",
        """{"a": tru}""",
        """{"a": 1} trailing""",
        "{\"a\": \"bad\nline\"}"
    )
    var allBadSafe = true
    for (bad in badJsons) {
        val r = ChatReader.readDetailed(bad, fileName = "bad.json")
        if (r.messages.isNotEmpty() || r.warnings.none { it.code == "CORRUPT_JSON" }) {
            allBadSafe = false
        }
    }
    check("xarab JSON çökmür və CORRUPT_JSON xəbərdarlığı verir", allBadSafe)

    // 3. Single-line inline fenced code must not swallow next header
    val inlineFence = "User: test ```val x = 1```\nAssistant: We will use Room.\nUser: bəli, elə edək"
    val inlineMsgs = ChatReader.read(inlineFence)
    check("tək sətirlik ``` sonrakı mesajları udmur", inlineMsgs.size == 3 && inlineMsgs[2].role == Role.USER)

    // 4. Unclosed code fence stripped from rules
    val unclosed = Engine.analyze(ChatReader.read("User: Bax:\n```kotlin\n// error bug crash failed\nfun f() {}"))
    check("bağlanmamış kod bloku qaydalara düşmür", unclosed.items.isEmpty())

    // 5. Four languages + negation edge cases
    val negMix = run("User: Login hazırdır, AMMA test yazılmayıb.")
    check("AMMA böyük hərflə inkarı ayırır", negMix.any { it.status == Status.PENDING } && negMix.any { it.status == Status.COMPLETED })
    check("AZ qərar inkarı", run("User: Hələ qərar vermədik.").isEmpty())
    check("AZ risk yoxdur", run("User: Risk yoxdur.").isEmpty())
    check("TR inkar (eklenmedi)", run("User: Login sayfası eklenmedi.").singleOrNull()?.status == Status.PENDING)
    check("RU inkar (не выполнено)", run("User: Задача не выполнено.").singleOrNull()?.status == Status.PENDING)
    check("EN negation (not implemented)", run("User: Export is not implemented yet.").singleOrNull()?.status == Status.PENDING)

    // 6. HTML extraction
    val html = """<html><head><style>.x{color:red}</style><script>var error='boom'</script></head>
        <body><p>User: Login &amp; auth lazımdır.</p><pre><code class="language-c++">// error crash</code></pre></body></html>"""
    val htmlExtracted = HtmlTextExtractor.extract(html)
    check("HTML script və style atılır", !htmlExtracted.contains("boom") && !htmlExtracted.contains("color:red"))
    check("HTML entity açılır və pre/code qorunur", htmlExtracted.contains("Login & auth") && htmlExtracted.contains("```c++"))
    val htmlMem = Engine.analyze(ChatReader.readDetailed(html, fileName = "chat.html").messages)
    check("HTML pre/code daxilindəki error qaydalara düşmür", htmlMem.items.none { it.type == Type.ERROR })

    // 7. ZIP import & ZIP-slip protection
    val zipBytes = buildZipBytes(
        listOf(
            "../evil.json" to claude,
            "/abs/evil.txt" to "User: hack",
            "manifest.json" to """{"version":1}""",
            "ignored.bin" to "binary",
            "conversations.json" to claude
        )
    )
    val zipRes = ZipImporter.importZip(ByteArrayInputStream(zipBytes), "export.zip")
    check(
        "ZIP-slip təhlükəli yolları bloklayır və etibarlı faylı oxuyur",
        zipRes.messages.size == 2 &&
            zipRes.warnings.count { it.code == "ZIP_UNSAFE_PATH" } == 2 &&
            zipRes.warnings.any { it.code == "ZIP_SKIPPED_FILES" },
        "msgs=${zipRes.messages.size}, warnings=${zipRes.warnings.map { it.code }}"
    )

    // 8. Corrupt ZIP does not crash
    val badZip = ZipImporter.importZip(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), "broken.zip")
    check("xarab ZIP çökmür", badZip.messages.isEmpty())

    // 9. Gemini JSON guard (no invented schema)
    val geminiFake = """{"gemini_conversations":[{"turns":[]}]}"""
    val gemRes = ChatReader.readDetailed(geminiFake, fileName = "gemini.json")
    check(
        "Gemini JSON uydurma parser işlətmir",
        gemRes.format == SourceFormat.GEMINI_UNSUPPORTED && gemRes.warnings.any { it.code == "GEMINI_UNSUPPORTED" }
    )

    // 10. Manual edit preservation on re-import
    val originalItem = Item(Type.TASK, "Login səhifəsini əlavə et.", 1, Confidence.HIGH, Status.COMPLETED, isUserEdited = true)
    val deletedItem = Item(Type.ERROR, "Köhnə xəta", 2, Confidence.MEDIUM, Status.PENDING, isDeletedByUser = true)
    val incomingTask = Item(Type.TASK, "Login səhifəsini əlavə et.", 1, Confidence.MEDIUM, Status.PENDING)
    val incomingErr = Item(Type.ERROR, "Köhnə xəta", 2, Confidence.MEDIUM, Status.PENDING)
    val merged = Engine.mergePreservingEdits(listOf(originalItem, deletedItem), listOf(incomingTask, incomingErr))
    check(
        "mergePreservingEdits əl düzəlişini və silinməni qoruyur",
        merged.find { it.id == originalItem.id }?.status == Status.COMPLETED &&
            merged.find { it.id == deletedItem.id }?.isDeletedByUser == true
    )

    // 11. Secret masking & count
    val secretMsg = listOf(Message(1, Role.USER, "Açar: sk-1234567890abcdef və ghp_1234567890abcdef"))
    val secretMem = Engine.analyze(secretMsg)
    val secretPrompt = Engine.prompt(secretMem)
    check(
        "API açarları maskalanır və sayılır",
        secretMem.maskedSecretCount == 2 && !secretPrompt.contains("sk-1234567890") && !secretPrompt.contains("ghp_1234567890")
    )

    // 12. Large text (~1 MB) with very long unbroken line does not hang/crash
    val longLine = "a".repeat(50_000)
    val bigChat = buildString {
        repeat(20) { i ->
            appendLine("User: Tapşırıq $i hazırlanmalıdır. $longLine")
            appendLine("Assistant: Anladım.")
        }
    }
    val bigMem = Engine.analyze(ChatReader.read(bigChat))
    check("böyük fayl (~1 MB) və uzun sətir təhlükəsiz emal olunur", bigMem.items.isNotEmpty())

    // 13. Prompt budget trims old content while keeping open tasks
    val manyItems = (1..60).map { i ->
        Item(Type.TASK, "Tamamlanmış iş nömrə $i detal mətni ilə.", i, Confidence.MEDIUM, Status.COMPLETED)
    } + Item(Type.TASK, "VACİB AÇIQ TAPŞIRIQ 999", 99, Confidence.HIGH, Status.PENDING)
    val bigPrompt = Engine.prompt(
        com.projectmemory.core.model.Memory(manyItems, emptyList(), emptyList(), emptyList(), bigMem.messages),
        lastCount = 12,
        maxTotalChars = 4000
    )
    check(
        "prompt büdcəsi açıq tapşırığı saxlayıb köhnəni qısaldır",
        bigPrompt.length <= 4000 && bigPrompt.contains("VACİB AÇIQ TAPŞIRIQ 999"),
        "len=${bigPrompt.length}"
    )

    // 14. Missing current_node fallback in ChatGPT JSON
    val noCurr = """{"mapping":{"a":{"parent":null,"message":{"author":{"role":"user"},"content":{"parts":["salam"]}}},"b":{"parent":"a","message":{"author":{"role":"assistant"},"content":{"parts":["cavab"]}}}}}"""
    val noCurrRes = ChatReader.readDetailed(noCurr, fileName = "gpt.json")
    check(
        "ChatGPT current_node olmayanda fallback işləyir",
        noCurrRes.messages.size == 2 && noCurrRes.warnings.any { it.code == "MISSING_CURRENT_NODE" }
    )

    // 15. Text.fold deterministic NFC check
    check("Text.fold ə/ı/ö/ü/ğ/ş/ç normallaşdırır", Text.fold("ƏıÖüĞşÇ") == "eiougsc")

    // === MESSAGE MERGER & RE-IMPORT TESTS ===
    // 16. Same Claude JSON with genuinely repeated "ok" imported twice
    val repeatClaude = """[{"uuid":"claude-conv-1","name":"RepeatChat","chat_messages":[
        {"sender":"human","text":"Login əlavə et."},
        {"sender":"assistant","text":"Davam edim?"},
        {"sender":"human","text":"ok"},
        {"sender":"assistant","text":"Hazırdır."},
        {"sender":"human","text":"ok"}
    ]}]"""
    val firstImport = ChatReader.readDetailed(repeatClaude, fileName = "v1.json").messages
    val sameSecondImport = ChatReader.readDetailed(repeatClaude, fileName = "v1_copy.json").messages
    val dupMerge = MessageMerger.merge(firstImport, sameSecondImport)
    check(
        "merge: eyni fayl iki dəfə idxal olunanda dublikat olmur və iki 'ok' qalır",
        dupMerge.messages.size == 5 &&
            dupMerge.addedCount == 0 &&
            dupMerge.skippedDuplicateCount == 5 &&
            dupMerge.messages.count { it.text == "ok" } == 2,
        "size=${dupMerge.messages.size}, added=${dupMerge.addedCount}, skipped=${dupMerge.skippedDuplicateCount}"
    )

    // 17. Same conversation with new messages (including a 3rd "ok") appended
    val extendedClaude = """[{"uuid":"claude-conv-1","name":"RepeatChat","chat_messages":[
        {"sender":"human","text":"Login əlavə et."},
        {"sender":"assistant","text":"Davam edim?"},
        {"sender":"human","text":"ok"},
        {"sender":"assistant","text":"Hazırdır."},
        {"sender":"human","text":"ok"},
        {"sender":"assistant","text":"Yoxlayım?"},
        {"sender":"human","text":"ok"}
    ]}]"""
    val extImport = ChatReader.readDetailed(extendedClaude, fileName = "v2.json").messages
    val extMerge = MessageMerger.merge(dupMerge.messages, extImport)
    check(
        "merge: yeni mesajlar (3-cü 'ok' daxil) dublikatsız əlavə olunur",
        extMerge.messages.size == 7 &&
            extMerge.addedCount == 2 &&
            extMerge.skippedDuplicateCount == 5 &&
            extMerge.messages.count { it.text == "ok" } == 3 &&
            extMerge.messages.map { it.index } == (1..7).toList(),
        "size=${extMerge.messages.size}, added=${extMerge.addedCount}, skipped=${extMerge.skippedDuplicateCount}"
    )

    // 18. Same plain-text chat renamed with appended message
    val txtV1 = "User: Məqsəd: offline yaddaş.\nAssistant: Anladım.\nUser: bəli\nAssistant: Başqa?\nUser: bəli"
    val txtV2 = "$txtV1\nAssistant: Test yazım?\nUser: Test yazmaq lazımdır."
    val txtM1 = ChatReader.readDetailed(txtV1, fileName = "chat_v1.txt").messages
    val txtM2 = ChatReader.readDetailed(txtV2, fileName = "chat_v2.txt").messages
    val txtMerged = MessageMerger.merge(txtM1, txtM2)
    check(
        "merge: adı dəyişmiş TXT faylı eyni söhbət kimi birləşir",
        txtMerged.messages.size == 7 && txtMerged.addedCount == 2 && txtMerged.skippedDuplicateCount == 5,
        "size=${txtMerged.messages.size}, added=${txtMerged.addedCount}, skipped=${txtMerged.skippedDuplicateCount}"
    )

    // 19. Explicit ChatGPT conversation ID matches across re-imports
    val gptV1 = """{"id":"gpt-42","title":"T1","current_node":"b","mapping":{
        "a":{"parent":null,"message":{"author":{"role":"user"},"content":{"parts":["salam"]}}},
        "b":{"parent":"a","message":{"author":{"role":"assistant"},"content":{"parts":["cavab1"]}}}}}"""
    val gptV2 = """{"id":"gpt-42","title":"T1","current_node":"c","mapping":{
        "a":{"parent":null,"message":{"author":{"role":"user"},"content":{"parts":["salam"]}}},
        "b":{"parent":"a","message":{"author":{"role":"assistant"},"content":{"parts":["cavab1"]}}},
        "c":{"parent":"b","message":{"author":{"role":"user"},"content":{"parts":["yeni"]}}}}}"""
    val gptMerged = MessageMerger.merge(ChatReader.read(gptV1), ChatReader.read(gptV2))
    check(
        "merge: ChatGPT explicit ID ilə birləşmə",
        gptMerged.messages.size == 3 && gptMerged.addedCount == 1 && gptMerged.skippedDuplicateCount == 2
    )

    // 20. Two different conversations with identical greeting both preserved
    val otherConv = """[{"uuid":"claude-conv-99","name":"Other","chat_messages":[{"sender":"human","text":"salam"}]}]"""
    val diffConvMerged = MessageMerger.merge(gptMerged.messages, ChatReader.read(otherConv))
    check(
        "merge: fərqli söhbətlərdəki eyni mesajlar itmir",
        diffConvMerged.messages.size == 4 && diffConvMerged.messages.count { it.text == "salam" } == 2
    )

    // 21. Legacy v1 rows without conversationId/sourceMessageKey backfill safely
    val legacyRows = listOf(
        Message(1, Role.USER, "Login əlavə et."),
        Message(2, Role.ASSISTANT, "Davam edim?")
    )
    val incomingTxt = ChatReader.readDetailed("User: Login əlavə et.\nAssistant: Davam edim?\nUser: Yeni mesaj.", fileName = "x.txt").messages
    val legacyMerged = MessageMerger.merge(legacyRows, incomingTxt)
    check(
        "merge: köhnə v1 sətirləri dublikatsız birləşir",
        legacyMerged.messages.size == 3 && legacyMerged.addedCount == 1 && legacyMerged.skippedDuplicateCount == 2,
        "size=${legacyMerged.messages.size}, added=${legacyMerged.addedCount}, skipped=${legacyMerged.skippedDuplicateCount}"
    )

    // 22. Merge + manual edit/status/delete preservation
    val mergedAnalysis = Engine.analyze(extMerge.messages)
    val editedItem = Item(
        type = Type.TASK,
        text = "OAuth login əlavə et.",
        source = 1,
        confidence = Confidence.HIGH,
        status = Status.COMPLETED,
        id = Item.computeKey(Type.TASK, "Login əlavə et."),
        isUserEdited = true,
        isUserConfirmed = true
    )
    val deletedItem2 = Item(
        type = Type.TASK,
        text = "Silinmiş tapşırıq",
        source = 2,
        confidence = Confidence.MEDIUM,
        status = Status.PENDING,
        isDeletedByUser = true
    )
    val incomingWithDeleted = mergedAnalysis.items + Item(Type.TASK, "Silinmiş tapşırıq", 2, Confidence.MEDIUM, Status.PENDING)
    val preserved = Engine.mergePreservingEdits(listOf(editedItem, deletedItem2), incomingWithDeleted)
    check(
        "merge: əl düzəlişi, status və silinmə qorunur",
        preserved.find { it.id == editedItem.id }?.let { it.text == "OAuth login əlavə et." && it.status == Status.COMPLETED && it.isUserEdited } == true &&
            preserved.find { it.id == deletedItem2.id }?.isDeletedByUser == true
    )

    // 23. Large conversation merge (600 messages, repeated turns) + prompt budget
    val largeTurns = (1..300).flatMap { i ->
        listOf(
            Message(i * 2 - 1, Role.USER, if (i % 5 == 0) "ok" else "Tapşırıq $i hazırlanmalıdır."),
            Message(i * 2, Role.ASSISTANT, "Qeyd alındı $i.")
        )
    }
    val largeKeyed = MessageMerger.assignKeys(largeTurns, "large")
    val largeDup = MessageMerger.merge(largeKeyed, largeKeyed)
    val largePrompt = Engine.prompt(Engine.analyze(largeDup.messages), lastCount = 20, maxTotalChars = 8000)
    check(
        "merge+prompt: böyük söhbət (600 mesaj) dublikatsız birləşir və prompt büdcəyə sığır",
        largeDup.messages.size == 600 &&
            largeDup.addedCount == 0 &&
            largeDup.skippedDuplicateCount == 600 &&
            largeDup.messages.count { it.text == "ok" } == 60 &&
            largePrompt.length <= 8000,
        "size=${largeDup.messages.size}, okCount=${largeDup.messages.count { it.text == "ok" }}, len=${largePrompt.length}"
    )

    // 24. Corrupt JSON on merge yields warning and zero messages (caller keeps existing)
    val corruptMergeRes = ChatReader.readDetailed("{broken", fileName = "bad_merge.json")
    check(
        "merge: xarab JSON mesaj siyahısını boş qaytarıb xəbərdarlıq verir",
        corruptMergeRes.messages.isEmpty() && corruptMergeRes.warnings.any { it.code == "CORRUPT_JSON" }
    )

    // === WEAKNESS #1-#7 REGRESSION TESTS ===
    // 25. Weakness #1: Morphological stemmer avoids 5-letter collisions
    val serverStems = Text.stems("server")
    val serviceStems = Text.stems("service")
    val authStems = Text.stems("auth")
    val authorStems = Text.stems("author")
    val tableStems = Text.stems("table")
    val tabletStems = Text.stems("tablet")
    check(
        "weakness1: server/service, auth/author, table/tablet fərqli stem alır",
        serverStems != serviceStems && authStems != authorStems && tableStems != tabletStems,
        "server=$serverStems, service=$serviceStems, auth=$authStems, author=$authorStems"
    )

    // 26. Weakness #1: Morphological stemmer still matches suffixed AZ/EN/RU forms
    val parserA = Text.content("Claude parseri düzəldilməlidir.")
    val parserB = Text.content("Claude parserini düzəltdim.")
    check(
        "weakness1: şəkilçili AZ formaları (parseri/parserini) eyni stem verir",
        parserA == parserB && parserA.contains("parser"),
        "a=$parserA, b=$parserB"
    )

    // 27. Weakness #2: Expanded phrases & AZ without 'ə'
    check(
        "weakness2: ə-siz AZ qərar (razilasdiq / kecdik)",
        run("User: Razilasdiq, offline rejim esas olacaq.").singleOrNull()?.type == Type.DECISION &&
            run("User: XML-dan Compose-a kecdik.").singleOrNull()?.type == Type.DECISION
    )
    check(
        "weakness2: IN_PROGRESS və BLOCKED statusları tanınır",
        run("User: Parserin yeni versiyası üzərində işləyirəm.").singleOrNull()?.status == Status.IN_PROGRESS &&
            run("User: APK yığımı SDK xətasına görə bloklanıb.").singleOrNull()?.status == Status.BLOCKED
    )

    // 28. Weakness #3: Conditional with actionable consequent is preserved (not dropped)
    val condEn = run("User: If the network fails, retry the request.")
    val condTrail = run("User: Add a fallback parser if JSON is malformed.")
    val condAz = run("User: Əgər login uğursuz olsa, yenidən cəhd et düyməsi əlavə et.")
    val condRu = run("User: Если сеть отвалится, повтори запрос.")
    check(
        "weakness3: şərtli cümlənin icra hissəsi itmir və xəta kimi sayılmır",
        condEn.singleOrNull()?.type == Type.TASK &&
            condTrail.singleOrNull()?.type == Type.TASK &&
            condAz.singleOrNull()?.type == Type.TASK &&
            condRu.singleOrNull()?.type == Type.TASK,
        "en=$condEn, trail=$condTrail, az=$condAz, ru=$condRu"
    )

    // 29. Weakness #3: Pure hypothetical/speculative conditional stays empty
    check(
        "weakness3: sırf fərziyyə şərti boş qalır",
        run("User: If we had more time we might check it.").isEmpty() &&
            run("User: Əgər vaxt qalsa baxarıq.").isEmpty() &&
            run("User: What happens if the user presses back?").isEmpty()
    )

    // 30. Weakness #3: Original message text is never mutated by conditional stripping
    val origCondMsg = "If the network fails, retry the request."
    val origCondItems = run("User: $origCondMsg")
    check(
        "weakness3: orijinal mesaj mətni dəyişdirilmir",
        origCondItems.singleOrNull()?.text == origCondMsg
    )

    // 31. Weakness #4: Feature request mentioning error/bug is TASK, not ERROR
    val errReqEn = run("User: We need to show a clear error message when upload fails.")
    val errReqAz = run("User: Xəta mesajını ekranda göstərmək lazımdır.")
    val errReqTr = run("User: Hata yönetimi modülü eklenmeli.")
    val errReqRu = run("User: Нужно добавить обработку ошибок для битого JSON.")
    check(
        "weakness4: error sözlü funksiya tələbi TASK olur (ERROR yox)",
        errReqEn.singleOrNull()?.type == Type.TASK &&
            errReqAz.singleOrNull()?.type == Type.TASK &&
            errReqTr.singleOrNull()?.type == Type.TASK &&
            errReqRu.singleOrNull()?.type == Type.TASK,
        "en=$errReqEn, az=$errReqAz, tr=$errReqTr, ru=$errReqRu"
    )

    // 32. Weakness #4: Real bug reports remain ERROR
    check(
        "weakness4: real xəta bildirişləri ERROR olaraq qalır",
        run("User: The app crashes on large JSON files.").singleOrNull()?.type == Type.ERROR &&
            run("User: Export zamanı xəta verir.").singleOrNull()?.type == Type.ERROR &&
            run("User: Uygulama açılışta çöküyor.").singleOrNull()?.type == Type.ERROR &&
            run("User: Приложение падает на больших файлах.").singleOrNull()?.type == Type.ERROR
    )

    // 33. Weakness #5: Tilde fence (~~~c++) recognized and mismatched closing marker ignored
    val tildeChat = "User: Bax:\n~~~c++\n// error bug crash\nint x = 1;\n~~~"
    val tildeMem = Engine.analyze(ChatReader.read(tildeChat))
    check(
        "weakness5: ~~~c++ kod bloku tanınır və qaydalara düşmür",
        tildeMem.codeBlocks.size == 1 && tildeMem.codeBlocks[0].language == "c++" && tildeMem.items.isEmpty()
    )

    // 34. Weakness #7: Decision replacement in EN (switched from/to, replaced with)
    val replEn = run("User: We decided to use Retrofit.\nUser: We switched from Retrofit to Ktor.")
    check(
        "weakness7: EN 'switched from X to Y' köhnə qərarı ləğv edir",
        replEn.count { it.status == null } == 1 && replEn.count { it.status == Status.CANCELLED } == 1,
        "items=$replEn"
    )

    // 35. Weakness #7: Decision replacement in AZ (-dən/-a keçdik) & TR ('den/'e geçtik)
    val replAz = run("User: Retrofit istifadə edəcəyik.\nUser: Retrofit-dən Ktor-a keçdik.")
    val replTr = run("User: XML kullanacağız.\nUser: XML'den Compose'a geçtik.")
    check(
        "weakness7: AZ/TR keçid ifadələri köhnə qərarı ləğv edir",
        replAz.count { it.status == Status.CANCELLED } == 1 &&
            replTr.count { it.status == Status.CANCELLED } == 1,
        "az=$replAz, tr=$replTr"
    )

    // 36. Weakness #7: Decision replacement in RU (перешли с X на Y, заменили X на Y)
    val replRu = run("User: Будем использовать Gson.\nUser: Заменили Gson на собственный JSON-парсер.")
    check(
        "weakness7: RU 'заменили X на Y' köhnə qərarı ləğv edir",
        replRu.count { it.status == Status.CANCELLED } == 1 && replRu.count { it.status == null } == 1,
        "ru=$replRu"
    )

    println("SUMMARY: $passed passed, $failed failed (total ${passed + failed})")
    if (failed > 0) exitProcess(1)
}
