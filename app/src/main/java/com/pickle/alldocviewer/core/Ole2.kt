package com.pickle.alldocviewer.core

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * A minimal, dependency-free reader for the OLE2 / Compound File Binary format
 * (the container used by .hwp, .doc, .xls and .ppt). Only streams are read;
 * properties and security data are ignored.
 */
class Ole2File private constructor(private val data: ByteArray) {

    class Entry(
        val name: String,
        val path: String,
        val type: Int,
        val startSector: Int,
        val size: Long
    ) {
        val isStream: Boolean get() = type == TYPE_STREAM
        val isRoot: Boolean get() = type == TYPE_ROOT
    }

    private var sectorSize = 512
    private var miniSectorSize = 64
    private var miniCutoff = 4096
    private var fat: IntArray = IntArray(0)
    private var miniFat: IntArray = IntArray(0)
    private var miniStream: ByteArray = ByteArray(0)

    val entries: List<Entry>

    init {
        if (!isOle(data)) throw CorruptDocumentException("OLE2 형식이 아닙니다.")
        if (data.size < 512) throw CorruptDocumentException("파일이 너무 짧습니다.")
        val sectorShift = u16(0x1E)
        val miniShift = u16(0x20)
        if (sectorShift !in 7..14) throw CorruptDocumentException("손상된 OLE2 헤더입니다.")
        sectorSize = 1 shl sectorShift
        miniSectorSize = 1 shl miniShift
        miniCutoff = u32(0x38).toInt().let { if (it <= 0) 4096 else it }

        val fatSectorCount = u32(0x2C).toInt()
        val firstDirSector = u32(0x30).toInt()
        val firstMiniFat = u32(0x3C).toInt()
        val miniFatCount = u32(0x40).toInt()
        val firstDifat = u32(0x44).toInt()
        val difatCount = u32(0x48).toInt()

        // DIFAT: 109 entries in the header plus chained DIFAT sectors.
        val fatSectors = ArrayList<Int>()
        for (i in 0 until 109) {
            val s = u32(0x4C + i * 4).toInt()
            if (s >= 0 && s != FREE_SECTOR && s != END_OF_CHAIN) fatSectors.add(s)
        }
        var difat = firstDifat
        val perDifat = sectorSize / 4 - 1
        var guard = 0
        while (difat in 0..MAX_SECTOR && guard < difatCount + 8) {
            val base = sectorOffset(difat)
            if (base < 0 || base + sectorSize > data.size) break
            for (i in 0 until perDifat) {
                val s = u32(base + i * 4).toInt()
                if (s in 0..MAX_SECTOR && s != FREE_SECTOR) fatSectors.add(s)
            }
            difat = u32(base + perDifat * 4).toInt()
            guard++
        }

        val fatEntries = ArrayList<Int>(maxOf(fatSectorCount, fatSectors.size) * (sectorSize / 4))
        for (sector in fatSectors) {
            val base = sectorOffset(sector)
            if (base < 0 || base + sectorSize > data.size) continue
            var p = base
            val end = base + sectorSize
            while (p + 4 <= end) {
                fatEntries.add(u32(p).toInt())
                p += 4
            }
        }
        fat = fatEntries.toIntArray()

        // Mini FAT
        val miniFatEntries = ArrayList<Int>()
        var s = firstMiniFat
        guard = 0
        while (s in 0..MAX_SECTOR && guard < miniFatCount + 8) {
            val base = sectorOffset(s)
            if (base < 0 || base + sectorSize > data.size) break
            var p = base
            while (p + 4 <= base + sectorSize) {
                miniFatEntries.add(u32(p).toInt())
                p += 4
            }
            s = fatNext(s)
            guard++
        }
        miniFat = miniFatEntries.toIntArray()

        // Directory
        val dirBytes = readChain(firstDirSector, -1)
        val list = ArrayList<Entry>()
        var offset = 0
        while (offset + 128 <= dirBytes.size) {
            val nameLen = u16(dirBytes, offset + 64)
            val type = dirBytes[offset + 66].toInt() and 0xFF
            if (type == 0) break
            val name = decodeName(dirBytes, offset, nameLen)
            val start = u32(dirBytes, offset + 116).toInt()
            val sizeLo = u32(dirBytes, offset + 120)
            val sizeHi = u32(dirBytes, offset + 124)
            val size = (sizeHi shl 32) or sizeLo
            val entry = Entry(name, name, type, start, size)
            list.add(entry)
            offset += 128
        }

        // Rebuild full paths from the red-black tree structure.
        val root = list.firstOrNull { it.isRoot } ?: list.firstOrNull()
        val paths = HashMap<Entry, String>()
        if (root != null) {
            paths[root] = ""
            collectTreePaths(dirBytes, list, root, "", paths, HashSet())
        }
        entries = list.map { e ->
            Entry(e.name, paths[e] ?: e.name, e.type, e.startSector, e.size)
        }

        // Mini stream lives in the root entry.
        val rootEntry = entries.firstOrNull { it.isRoot }
        if (rootEntry != null && rootEntry.size > 0) {
            miniStream = readChain(rootEntry.startSector, rootEntry.size.toInt())
        }
    }

    private fun collectTreePaths(
        dirBytes: ByteArray,
        all: List<Entry>,
        node: Entry,
        prefix: String,
        out: MutableMap<Entry, String>,
        visited: MutableSet<Int>
    ) {
        val index = all.indexOf(node)
        if (index < 0 || !visited.add(index)) return
        val base = index * 128
        if (base + 128 > dirBytes.size) return
        val left = u32(dirBytes, base + 68).toInt()
        val right = u32(dirBytes, base + 72).toInt()
        val child = u32(dirBytes, base + 76).toInt()
        if (left in all.indices) {
            val childEntry = all[left]
            out[childEntry] = prefix + childEntry.name
            collectTreePaths(dirBytes, all, childEntry, prefix, out, visited)
        }
        if (right in all.indices) {
            val childEntry = all[right]
            out[childEntry] = prefix + childEntry.name
            collectTreePaths(dirBytes, all, childEntry, prefix, out, visited)
        }
        if (child in all.indices) {
            val childEntry = all[child]
            val childPrefix = if (node.isRoot) "" else prefix + node.name + "/"
            out[childEntry] = childPrefix + childEntry.name
            collectTreePaths(dirBytes, all, childEntry, childPrefix, out, visited)
        }
    }

    fun stream(path: String): ByteArray? {
        val entry = entries.firstOrNull { it.isStream && it.path.equals(path, ignoreCase = true) }
            ?: entries.firstOrNull { it.isStream && it.name.equals(path, ignoreCase = true) }
            ?: entries.firstOrNull { it.isStream && it.path.endsWith("/$path", ignoreCase = true) }
            ?: entries.firstOrNull { it.isStream && it.path.endsWith(path, ignoreCase = true) }
            ?: return null
        return read(entry)
    }

    fun streamSuffix(suffix: String): ByteArray? {
        val entry = entries.firstOrNull { it.isStream && it.path.endsWith(suffix, ignoreCase = true) } ?: return null
        return read(entry)
    }

    fun streamsUnder(prefix: String): List<Entry> =
        entries.filter { it.isStream && it.path.startsWith(prefix, ignoreCase = true) }

    fun read(entry: Entry): ByteArray {
        val size = entry.size.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (size <= 0) return ByteArray(0)
        return if (size < miniCutoff) readMiniChain(entry.startSector, size) else readChain(entry.startSector, size)
    }

    private fun decodeName(dir: ByteArray, offset: Int, nameLen: Int): String {
        val len = (nameLen - 2).coerceIn(0, 62)
        val sb = StringBuilder(len / 2)
        var i = 0
        while (i + 1 < len) {
            val ch = ((dir[offset + i].toInt() and 0xFF) or ((dir[offset + i + 1].toInt() and 0xFF) shl 8)).toChar()
            sb.append(ch)
            i += 2
        }
        return sb.toString().trimEnd('\u0000')
    }

    private fun readChain(startSector: Int, size: Int): ByteArray {
        if (startSector < 0) return ByteArray(0)
        val out = ByteArrayOutputStream(if (size > 0) size else sectorSize * 4)
        var sector = startSector
        var guard = 0
        val limit = if (size > 0) size else Int.MAX_VALUE
        while (sector in 0..MAX_SECTOR && guard < MAX_CHAIN) {
            val base = sectorOffset(sector)
            if (base < 0 || base + sectorSize > data.size) break
            val toWrite = if (size > 0) minOf(sectorSize, limit - out.size()) else sectorSize
            if (toWrite <= 0) break
            out.write(data, base, toWrite)
            sector = fatNext(sector)
            guard++
            if (size > 0 && out.size() >= limit) break
        }
        return out.toByteArray()
    }

    private fun readMiniChain(startSector: Int, size: Int): ByteArray {
        if (startSector < 0) return ByteArray(0)
        val out = ByteArrayOutputStream(maxOf(size, miniSectorSize))
        var sector = startSector
        var guard = 0
        while (sector in 0..MAX_SECTOR && guard < MAX_CHAIN && out.size() < size) {
            val base = sector * miniSectorSize
            if (base < 0 || base + miniSectorSize > miniStream.size) break
            val toWrite = minOf(miniSectorSize, size - out.size())
            out.write(miniStream, base, toWrite)
            sector = if (sector < miniFat.size) miniFat[sector] else END_OF_CHAIN
            guard++
        }
        return out.toByteArray()
    }

    private fun fatNext(sector: Int): Int {
        return if (sector in fat.indices) fat[sector] else END_OF_CHAIN
    }

    private fun sectorOffset(sector: Int): Int {
        val offset = (sector.toLong() + 1L) * sectorSize.toLong()
        if (offset > Int.MAX_VALUE) return -1
        return offset.toInt()
    }

    private fun u16(offset: Int): Int = u16(data, offset)

    private fun u16(bytes: ByteArray, offset: Int): Int {
        if (offset + 2 > bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun u32(offset: Int): Long = u32(data, offset)

    private fun u32(bytes: ByteArray, offset: Int): Long {
        if (offset + 4 > bytes.size) return 0
        return ((bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24))
    }

    companion object {
        const val TYPE_STORAGE = 1
        const val TYPE_STREAM = 2
        const val TYPE_ROOT = 5
        private const val FREE_SECTOR = -1
        private const val END_OF_CHAIN = -2
        private const val MAX_SECTOR = 8 * 1024 * 1024
        private const val MAX_CHAIN = 1 shl 20

        private val SIGNATURE = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        )

        fun isOle(bytes: ByteArray): Boolean {
            if (bytes.size < 512) return false
            for (i in SIGNATURE.indices) if (bytes[i] != SIGNATURE[i]) return false
            return true
        }

        fun open(source: ByteSource): Ole2File = Ole2File(source.bytes)

        /** Inflates a raw-deflate HWP stream when the document is compressed. */
        fun inflate(data: ByteArray): ByteArray {
            if (data.isEmpty()) return data
            val inflater = Inflater(true)
            try {
                inflater.setInput(data)
                val out = ByteArrayOutputStream(data.size * 4)
                val buffer = ByteArray(1 shl 16)
                while (!inflater.finished()) {
                    val n = inflater.inflate(buffer)
                    if (n == 0) {
                        if (inflater.needsInput() || inflater.needsDictionary()) break
                    } else {
                        out.write(buffer, 0, n)
                    }
                }
                return out.toByteArray()
            } catch (e: Exception) {
                throw CorruptDocumentException("압축된 스트림을 해제할 수 없습니다: ${e.message}", e)
            } finally {
                inflater.end()
            }
        }
    }
}
