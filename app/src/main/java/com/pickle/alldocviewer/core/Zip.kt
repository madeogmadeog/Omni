package com.pickle.alldocviewer.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/** A named in-memory byte payload (a file or an entry inside a container). */
class ByteSource(val name: String, val bytes: ByteArray) {
    val size: Int get() = bytes.size
    fun stream() = ByteArrayInputStream(bytes)

    fun looksLikeZip(): Boolean = bytes.size >= 4 &&
        bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
        (bytes[2] == 3.toByte() || bytes[2] == 5.toByte() || bytes[2] == 7.toByte())

    fun looksLikeOle(): Boolean = Ole2File.isOle(bytes)

    fun looksLikePdf(): Boolean = bytes.size >= 5 &&
        bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() &&
        bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte()

    companion object {
        const val MAX_ENTRY_BYTES: Int = 96 * 1024 * 1024
        const val MAX_ENTRIES: Int = 20000

        fun readStream(name: String, input: java.io.InputStream, limit: Int = MAX_ENTRY_BYTES): ByteSource {
            val out = ByteArrayOutputStream(minOf(limit, 1 shl 16))
            val buffer = ByteArray(1 shl 15)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > limit) throw DocumentException("파일이 너무 큽니다 (${Html.formatBytes(total.toLong())}).")
                out.write(buffer, 0, read)
            }
            return ByteSource(name, out.toByteArray())
        }
    }
}

/** One entry of a zip archive, read fully into memory. */
data class ZipItem(
    val name: String,
    val bytes: ByteArray,
    val isDirectory: Boolean
) {
    val size: Int get() = bytes.size
}

/** Sequential zip reader that keeps every entry in memory (documents are small). */
class ZipArchive(val items: List<ZipItem>) {

    private val byName: Map<String, ZipItem> = items.associateBy { it.name }

    fun find(name: String): ZipItem? {
        byName[name]?.let { return it }
        val normalized = name.trimStart('/')
        byName[normalized]?.let { return it }
        return byName.entries.firstOrNull { it.key.equals(normalized, ignoreCase = true) }?.value
    }

    fun findFirst(vararg candidates: String): ZipItem? {
        for (candidate in candidates) find(candidate)?.let { return it }
        return null
    }

    fun findByNameSuffix(suffix: String): ZipItem? =
        items.firstOrNull { it.name.endsWith(suffix, ignoreCase = true) }

    fun findMatching(regex: Regex): List<ZipItem> =
        items.filter { regex.matches(it.name) }

    companion object {
        fun read(source: ByteSource): ZipArchive {
            val items = ArrayList<ZipItem>()
            try {
                ZipInputStream(ByteArrayInputStream(source.bytes)).use { zip ->
                    var count = 0
                    while (true) {
                        val entry: ZipEntry = zip.nextEntry ?: break
                        count++
                        if (count > ByteSource.MAX_ENTRIES) throw CorruptDocumentException("압축 파일의 항목이 너무 많습니다.")
                        val name = entry.name
                        if (entry.isDirectory) {
                            items.add(ZipItem(name, ByteArray(0), true))
                        } else {
                            val data = readEntry(zip)
                            items.add(ZipItem(name, data, false))
                        }
                        zip.closeEntry()
                    }
                }
            } catch (e: CorruptDocumentException) {
                throw e
            } catch (e: Exception) {
                throw CorruptDocumentException("압축 파일을 읽을 수 없습니다: ${e.message}", e)
            }
            if (items.isEmpty()) throw CorruptDocumentException("빈 압축 파일입니다.")
            return ZipArchive(items)
        }

        private fun readEntry(zip: ZipInputStream): ByteArray {
            val out = ByteArrayOutputStream(1 shl 15)
            val buffer = ByteArray(1 shl 15)
            var total = 0
            while (true) {
                val read = zip.read(buffer)
                if (read <= 0) break
                total += read
                if (total > ByteSource.MAX_ENTRY_BYTES) throw CorruptDocumentException("압축 항목이 너무 큽니다.")
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }
}

/** Lists a zip without keeping entry payloads (used by the archive browser). */
data class ZipOutlineItem(
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val depth: Int
)

fun outlineZip(source: ByteSource): List<ZipOutlineItem> {
    val items = ArrayList<ZipOutlineItem>()
    try {
        ZipInputStream(ByteArrayInputStream(source.bytes)).use { zip ->
            var count = 0
            val buffer = ByteArray(1 shl 14)
            while (true) {
                val entry = zip.nextEntry ?: break
                count++
                if (count > ByteSource.MAX_ENTRIES) break
                val name = entry.name
                val depth = name.trimEnd('/').count { it == '/' }
                if (entry.isDirectory) {
                    items.add(ZipOutlineItem(name.trimEnd('/') + "/", true, 0, depth))
                } else {
                    var size = entry.size
                    if (size < 0) {
                        var total = 0L
                        while (true) {
                            val read = zip.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > 256L * 1024 * 1024) break
                        }
                        size = total
                    }
                    items.add(ZipOutlineItem(name, false, size, depth))
                }
                zip.closeEntry()
            }
        }
    } catch (e: Exception) {
        throw CorruptDocumentException("압축 파일을 읽을 수 없습니다: ${e.message}", e)
    }
    return items
}
