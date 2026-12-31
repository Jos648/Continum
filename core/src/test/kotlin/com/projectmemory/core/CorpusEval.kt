package com.projectmemory.core

import com.projectmemory.core.engine.Engine
import com.projectmemory.core.importer.Json
import com.projectmemory.core.model.Item
import com.projectmemory.core.model.Message
import com.projectmemory.core.model.Role
import com.projectmemory.core.model.Status
import com.projectmemory.core.model.Type
import java.io.File
import java.util.Locale

private data class CorpusEntry(
    val id: String,
    val lang: String,
    val label: String,
    val split: String,
    val text: String
)

private data class CategoryScore(
    val category: String,
    val tp: Int,
    val fp: Int,
    val fn: Int,
    val precision: Double,
    val recall: Double,
    val f1: Double
)

private data class SplitResult(
    val name: String,
    val total: Int,
    val exactMatches: Int,
    val accuracy: Double,
    val macroF1: Double,
    val multiItemRows: Int,
    val categories: List<CategoryScore>,
    val langAccuracy: Map<String, Double>
)

private val CATEGORY_ORDER = listOf(
    "TASK", "DONE", "CANCEL", "DECISION", "ERROR", "RISK", "GOAL", "IN_PROGRESS", "BLOCKED", "NONE"
)

private val ITEM_PRIORITY = listOf(
    "CANCEL", "ERROR", "DECISION", "BLOCKED", "IN_PROGRESS", "GOAL", "RISK", "DONE", "TASK"
)

private fun itemToLabel(item: Item): String = when (item.type) {
    Type.DECISION -> if (item.status == Status.CANCELLED) "CANCEL" else "DECISION"
    Type.ERROR -> when (item.status) {
        Status.COMPLETED -> "DONE"
        Status.CANCELLED -> "CANCEL"
        else -> "ERROR"
    }
    Type.RISK -> "RISK"
    Type.GOAL -> "GOAL"
    Type.TASK -> when (item.status) {
        Status.COMPLETED -> "DONE"
        Status.CANCELLED -> "CANCEL"
        Status.IN_PROGRESS -> "IN_PROGRESS"
        Status.BLOCKED -> "BLOCKED"
        else -> "TASK"
    }
}

private fun predictWithEngine(text: String): Pair<String, Int> {
    val memory = Engine.analyze(listOf(Message(index = 1, role = Role.USER, text = text)))
    val visible = memory.items.filterNot { it.isDeletedByUser }
    if (visible.isEmpty()) return "NONE" to 0
    val labels = visible.map(::itemToLabel)
    val chosen = ITEM_PRIORITY.firstOrNull { it in labels } ?: labels.first()
    return chosen to visible.size
}

private fun loadCorpus(path: String): List<CorpusEntry> {
    val file = File(path).takeIf { it.exists() }
        ?: File("core/$path").takeIf { it.exists() }
        ?: error("Corpus file not found: $path")
    return file.readLines(Charsets.UTF_8)
        .filter { it.isNotBlank() }
        .map { line ->
            val obj = Json(line).parseRoot() as Map<*, *>
            CorpusEntry(
                id = obj["id"] as String,
                lang = obj["lang"] as String,
                label = obj["label"] as String,
                split = obj["split"] as String,
                text = obj["text"] as String
            )
        }
}

private fun evaluateSplit(name: String, entries: List<CorpusEntry>): SplitResult {
    val tp = CATEGORY_ORDER.associateWith { 0 }.toMutableMap()
    val fp = CATEGORY_ORDER.associateWith { 0 }.toMutableMap()
    val fn = CATEGORY_ORDER.associateWith { 0 }.toMutableMap()
    val langTotal = linkedMapOf<String, Int>()
    val langOk = linkedMapOf<String, Int>()
    var exactMatch = 0
    var multiItemRows = 0

    for (e in entries) {
        val (pred, itemCount) = predictWithEngine(e.text)
        if (itemCount > 1) multiItemRows++
        langTotal[e.lang] = (langTotal[e.lang] ?: 0) + 1
        if (pred == e.label) {
            exactMatch++
            tp[e.label] = (tp[e.label] ?: 0) + 1
            langOk[e.lang] = (langOk[e.lang] ?: 0) + 1
        } else {
            fp[pred] = (fp[pred] ?: 0) + 1
            fn[e.label] = (fn[e.label] ?: 0) + 1
        }
    }

    val scores = mutableListOf<CategoryScore>()
    var f1Sum = 0.0
    var activeCats = 0
    for (cat in CATEGORY_ORDER) {
        val cTp = tp[cat] ?: 0
        val cFp = fp[cat] ?: 0
        val cFn = fn[cat] ?: 0
        if (cTp + cFp + cFn == 0) continue
        val prec = if (cTp + cFp > 0) cTp.toDouble() / (cTp + cFp) else 0.0
        val rec = if (cTp + cFn > 0) cTp.toDouble() / (cTp + cFn) else 0.0
        val f1 = if (prec + rec > 0) 2.0 * prec * rec / (prec + rec) else 0.0
        if (cat != "NONE") {
            f1Sum += f1
            activeCats++
        }
        scores.add(CategoryScore(cat, cTp, cFp, cFn, prec, rec, f1))
    }

    val accuracy = if (entries.isNotEmpty()) exactMatch.toDouble() / entries.size else 0.0
    val macroF1 = if (activeCats > 0) f1Sum / activeCats else 0.0
    val langAcc = langTotal.mapValues { (lg, tot) ->
        if (tot > 0) (langOk[lg] ?: 0).toDouble() / tot else 0.0
    }
    return SplitResult(name, entries.size, exactMatch, accuracy, macroF1, multiItemRows, scores, langAcc)
}

private fun printSplit(r: SplitResult) {
    println(
        "\n=== SPLIT: ${r.name} (n=${r.total}, acc=${"%.1f".format(Locale.ROOT, 100.0 * r.accuracy)}%, " +
            "multi-item=${r.multiItemRows}) ==="
    )
    println("%-12s %6s %6s %6s %8s %8s %8s".format("CATEGORY", "TP", "FP", "FN", "PREC", "REC", "F1"))
    for (c in r.categories) {
        println(
            "%-12s %6d %6d %6d %8.3f %8.3f %8.3f".format(
                Locale.ROOT, c.category, c.tp, c.fp, c.fn, c.precision, c.recall, c.f1
            )
        )
    }
    val langSummary = r.langAccuracy.entries.sortedBy { it.key }
        .joinToString(", ") { "${it.key}=${"%.1f".format(Locale.ROOT, 100.0 * it.value)}%" }
    println("Macro-F1 (excluding NONE): ${"%.3f".format(Locale.ROOT, r.macroF1)}")
    println("Per-language accuracy: $langSummary")
}

private fun jsonString(s: String): String =
    "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

private fun splitToJson(r: SplitResult): String {
    val cats = r.categories.joinToString(",") { c ->
        """{"category":${jsonString(c.category)},"tp":${c.tp},"fp":${c.fp},"fn":${c.fn},""" +
            """"precision":${"%.6f".format(Locale.ROOT, c.precision)},""" +
            """"recall":${"%.6f".format(Locale.ROOT, c.recall)},""" +
            """"f1":${"%.6f".format(Locale.ROOT, c.f1)}}"""
    }
    val langs = r.langAccuracy.entries.sortedBy { it.key }.joinToString(",") { (k, v) ->
        "${jsonString(k)}:${"%.6f".format(Locale.ROOT, v)}"
    }
    return """{"name":${jsonString(r.name)},"total":${r.total},"exactMatches":${r.exactMatches},""" +
        """"accuracy":${"%.6f".format(Locale.ROOT, r.accuracy)},""" +
        """"macroF1":${"%.6f".format(Locale.ROOT, r.macroF1)},""" +
        """"multiItemRows":${r.multiItemRows},"langAccuracy":{$langs},"categories":[$cats]}"""
}

fun main(args: Array<String>) {
    val corpusPath = args.getOrNull(0) ?: "src/test/resources/eval_corpus.jsonl"
    val jsonOutPath = args.getOrNull(1)
    val label = args.getOrNull(2) ?: "engine"

    val all = loadCorpus(corpusPath)
    val dev = evaluateSplit("dev", all.filter { it.split == "dev" })
    val holdout = evaluateSplit("holdout", all.filter { it.split == "holdout" })
    val combined = evaluateSplit("all", all)

    println("ENGINE EVAL: $label | corpus=$corpusPath (Engine.analyze)")
    printSplit(dev)
    printSplit(holdout)
    printSplit(combined)

    if (!jsonOutPath.isNullOrBlank()) {
        val outFile = File(jsonOutPath)
        outFile.parentFile?.mkdirs()
        val payload = """{"label":${jsonString(label)},"evaluator":"Engine.analyze","splits":{""" +
            """"dev":${splitToJson(dev)},"holdout":${splitToJson(holdout)},"all":${splitToJson(combined)}}}"""
        outFile.writeText(payload, Charsets.UTF_8)
    }
}
