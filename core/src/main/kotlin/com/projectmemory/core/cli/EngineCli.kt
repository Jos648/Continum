package com.projectmemory.core.cli

import com.projectmemory.core.engine.Engine
import com.projectmemory.core.importer.ChatReader
import com.projectmemory.core.importer.ZipImporter
import java.io.File
import kotlin.system.exitProcess

private const val MAX_FILE_BYTES = 25L * 1024L * 1024L

fun main(args: Array<String>) {
    val title = args.firstOrNull { it.startsWith("--title=") }?.substringAfter("=")
    val output = args.firstOrNull { it.startsWith("--out=") }?.substringAfter("=")
    val files = args.filterNot { it.startsWith("--") }.map { File(it) }
    if (files.isEmpty() || files.any { !it.isFile }) {
        println("İstifadə: java -jar engine.jar [--title=ad] [--out=prompt.txt] fayl1 [fayl2...]")
        exitProcess(2)
    }

    val allMessages = mutableListOf<com.projectmemory.core.model.Message>()
    val allWarnings = mutableListOf<com.projectmemory.core.model.ImportWarning>()

    for (file in files) {
        if (file.length() > MAX_FILE_BYTES) {
            println("Xəbərdarlıq: ${file.name} 25 MB limitini aşdı və ötürüldü.")
            continue
        }
        val imported = if (file.extension.equals("zip", ignoreCase = true)) {
            file.inputStream().use { ZipImporter.importZip(it, file.name, title) }
        } else {
            ChatReader.readDetailed(file.readText(Charsets.UTF_8), title, file.name)
        }
        allMessages.addAll(imported.messages)
        allWarnings.addAll(imported.warnings)
    }

    val reindexed = allMessages.mapIndexed { n, m -> m.copy(index = n + 1) }
    allWarnings.forEach { println("Xəbərdarlıq [${it.code}]: ${it.message}") }
    if (reindexed.isEmpty()) {
        println("Mesaj tapılmadı: format və ya --title adını yoxlayın.")
        exitProcess(3)
    }

    val result = Engine.prompt(Engine.analyze(reindexed, allWarnings))
    if (output == null) println(result) else File(output).writeText(result, Charsets.UTF_8)
}
