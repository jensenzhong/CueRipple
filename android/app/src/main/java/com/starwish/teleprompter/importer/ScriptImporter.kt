package com.starwish.teleprompter.importer

import android.content.Context
import android.net.Uri
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

data class ImportedScript(val title: String, val text: String)

object ScriptImporter {
    private const val MAX_INPUT_BYTES = 10 * 1024 * 1024
    private const val MAX_DOC_XML_BYTES = 32 * 1024 * 1024

    fun read(context: Context, uri: Uri): ImportedScript {
        val name = queryDisplayName(context, uri) ?: "导入稿件.txt"
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_INPUT_BYTES) { "文件超过 10 MB" }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: error("无法打开文件")

        val extension = name.substringAfterLast('.', "").lowercase()
        val text = when (extension) {
            "docx" -> readDocx(bytes)
            "txt", "md", "markdown" -> decodeText(bytes)
            else -> error("支持 TXT、Markdown 和 DOCX 文件")
        }.normalizeScript()
        require(text.isNotBlank()) { "文件中没有可导入的正文" }
        return ImportedScript(name.substringBeforeLast('.', name).take(60), text)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 2 && (bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() ||
                    bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte())) return bytes.toString(Charsets.UTF_16)
        val candidates = listOf(Charsets.UTF_8, Charset.forName("GB18030"))
        for (charset in candidates) {
            runCatching { return charset.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF") }
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun readDocx(bytes: ByteArray): String {
        var xml: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "word/document.xml") {
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val count = zip.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_DOC_XML_BYTES) { "Word 正文解压后超过 32 MB" }
                        output.write(buffer, 0, count)
                    }
                    xml = output.toByteArray()
                    break
                }
            }
        }
        val source = xml ?: error("Word 文件缺少正文")
        val parser = Xml.newPullParser().apply { setInput(ByteArrayInputStream(source), "UTF-8") }
        val paragraphs = mutableListOf<String>()
        val line = StringBuilder()
        var inText = false
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "p" -> line.setLength(0)
                    "t" -> inText = true
                    "tab" -> line.append('\t')
                    "br", "cr" -> line.append('\n')
                }
                XmlPullParser.TEXT -> if (inText) line.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inText = false
                    "p" -> line.toString().trim().takeIf(String::isNotEmpty)?.let(paragraphs::add)
                }
            }
            parser.next()
        }
        return paragraphs.joinToString("\n\n")
    }

    private fun String.normalizeScript(): String = replace("\r\n", "\n").replace('\r', '\n').replace('\u00a0', ' ')
        .replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
}
