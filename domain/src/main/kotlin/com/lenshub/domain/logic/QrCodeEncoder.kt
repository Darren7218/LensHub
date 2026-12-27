package com.lenshub.domain.logic

import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin QR Code matrix generator (ISO/IEC 18004, Byte Mode, ECC Level M, Versions 1–8).
 * Zero external dependencies — renders cleanly inside Compose `Canvas` for LAN Sync pairing
 * and Emergency Recovery Kits.
 */
object QrCodeEncoder {

    data class QrMatrix(val size: Int, val modules: BooleanArray) {
        fun get(x: Int, y: Int): Boolean = modules[y * size + x]
        override fun equals(other: Any?): Boolean =
            other is QrMatrix && size == other.size && modules.contentEquals(other.modules)
        override fun hashCode(): Int = 31 * size + modules.contentHashCode()
    }

    // Version 1..8, ECC Level M: (totalDataCodewords, eccPerBlock, numBlocksGroup1, dataPerBlockG1, numBlocksGroup2, dataPerBlockG2)
    private data class VerSpec(
        val version: Int,
        val totalData: Int,
        val eccPerBlock: Int,
        val g1Blocks: Int,
        val g1Data: Int,
        val g2Blocks: Int,
        val g2Data: Int,
        val alignments: IntArray
    )

    private val SPECS = arrayOf(
        VerSpec(1, 16, 10, 1, 16, 0, 0, intArrayOf()),
        VerSpec(2, 28, 16, 1, 28, 0, 0, intArrayOf(6, 18)),
        VerSpec(3, 44, 26, 1, 44, 0, 0, intArrayOf(6, 22)),
        VerSpec(4, 64, 18, 2, 32, 0, 0, intArrayOf(6, 26)),
        VerSpec(5, 86, 24, 2, 43, 0, 0, intArrayOf(6, 30)),
        VerSpec(6, 108, 16, 4, 27, 0, 0, intArrayOf(6, 34)),
        VerSpec(7, 124, 18, 4, 31, 0, 0, intArrayOf(6, 22, 38)),
        VerSpec(8, 154, 22, 2, 38, 2, 39, intArrayOf(6, 24, 42))
    )

    private val EXP = IntArray(512)
    private val LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            EXP[i] = x
            LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) EXP[i] = EXP[i - 255]
    }

    fun encode(text: String): QrMatrix {
        val data = text.toByteArray(StandardCharsets.UTF_8)
        val spec = SPECS.firstOrNull { data.size + 2 <= it.totalData }
            ?: throw IllegalArgumentException("QR payload too long (${data.size} bytes; max 152).")

        val bits = BitBuffer()
        bits.append(0b0100, 4) // Byte mode
        bits.append(data.size, 8) // Count indicator (8 bits for versions 1–9)
        for (b in data) bits.append(b.toInt() and 0xFF, 8)

        val capBits = spec.totalData * 8
        bits.append(0, minOf(4, capBits - bits.length))
        while (bits.length % 8 != 0) bits.append(0, 1)
        var padToggle = true
        while (bits.length < capBits) {
            bits.append(if (padToggle) 0xEC else 0x11, 8)
            padToggle = !padToggle
        }

        val dataBytes = bits.toByteArray()
        val finalCodewords = interleaveWithEcc(dataBytes, spec)
        val size = 17 + spec.version * 4
        val modules = BooleanArray(size * size)
        val isFunc = BooleanArray(size * size)

        drawFinder(modules, isFunc, size, 0, 0)
        drawFinder(modules, isFunc, size, size - 7, 0)
        drawFinder(modules, isFunc, size, 0, size - 7)
        drawTiming(modules, isFunc, size)
        drawAlignment(modules, isFunc, size, spec.alignments)
        // Dark module
        setFunc(modules, isFunc, size, 8, 4 * spec.version + 9, true)
        reserveFormatAndVersion(isFunc, size, spec.version)

        placeDataBits(modules, isFunc, size, finalCodewords)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = modules
        for (mask in 0 until 8) {
            val candidate = modules.clone()
            applyMask(candidate, isFunc, size, mask)
            drawFormatInfo(candidate, size, mask)
            if (spec.version >= 7) drawVersionInfo(candidate, size, spec.version)
            val p = penalty(candidate, size)
            if (p < bestPenalty) {
                bestPenalty = p
                bestMask = mask
                bestModules = candidate
            }
        }
        // bestMask already applied in bestModules
        if (bestMask < 0) return QrMatrix(size, modules)
        return QrMatrix(size, bestModules)
    }

    private fun interleaveWithEcc(data: ByteArray, spec: VerSpec): ByteArray {
        val dataBlocks = mutableListOf<ByteArray>()
        val eccBlocks = mutableListOf<ByteArray>()
        var offset = 0
        repeat(spec.g1Blocks) {
            val blk = data.copyOfRange(offset, offset + spec.g1Data)
            offset += spec.g1Data
            dataBlocks.add(blk)
            eccBlocks.add(rsEncode(blk, spec.eccPerBlock))
        }
        repeat(spec.g2Blocks) {
            val blk = data.copyOfRange(offset, offset + spec.g2Data)
            offset += spec.g2Data
            dataBlocks.add(blk)
            eccBlocks.add(rsEncode(blk, spec.eccPerBlock))
        }
        val out = ByteArray(data.size + (spec.g1Blocks + spec.g2Blocks) * spec.eccPerBlock)
        var pos = 0
        val maxData = dataBlocks.maxOf { it.size }
        for (i in 0 until maxData) {
            for (blk in dataBlocks) if (i < blk.size) out[pos++] = blk[i]
        }
        for (i in 0 until spec.eccPerBlock) {
            for (blk in eccBlocks) out[pos++] = blk[i]
        }
        return out
    }

    private fun rsEncode(data: ByteArray, eccLen: Int): ByteArray {
        val gen = rsGeneratorPoly(eccLen)
        val rem = IntArray(eccLen)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, eccLen - 1)
            rem[eccLen - 1] = 0
            if (factor != 0) {
                for (i in 0 until eccLen) {
                    rem[i] = rem[i] xor gfMul(gen[i + 1], factor)
                }
            }
        }
        return ByteArray(eccLen) { rem[it].toByte() }
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val root = EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
        }
        return poly
    }

    private fun gfMul(a: Int, b: Int): Int = if (a == 0 || b == 0) 0 else EXP[LOG[a] + LOG[b]]

    private fun drawFinder(m: BooleanArray, f: BooleanArray, size: Int, ox: Int, oy: Int) {
        for (dy in -1..7) {
            for (dx in -1..7) {
                val x = ox + dx
                val y = oy + dy
                if (x !in 0 until size || y !in 0 until size) continue
                val dark = dx in 0..6 && dy in 0..6 && (
                    dx == 0 || dx == 6 || dy == 0 || dy == 6 || (dx in 2..4 && dy in 2..4)
                    )
                setFunc(m, f, size, x, y, dark)
            }
        }
    }

    private fun drawTiming(m: BooleanArray, f: BooleanArray, size: Int) {
        for (i in 8 until size - 8) {
            val dark = i % 2 == 0
            setFunc(m, f, size, i, 6, dark)
            setFunc(m, f, size, 6, i, dark)
        }
    }

    private fun drawAlignment(m: BooleanArray, f: BooleanArray, size: Int, coords: IntArray) {
        for (cy in coords) {
            for (cx in coords) {
                if ((cx == 6 && cy == 6) || (cx == 6 && cy == size - 7) || (cx == size - 7 && cy == 6)) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dark = kotlin.math.max(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1
                        setFunc(m, f, size, cx + dx, cy + dy, dark)
                    }
                }
            }
        }
    }

    private fun reserveFormatAndVersion(f: BooleanArray, size: Int, version: Int) {
        for (i in 0..8) {
            f[8 * size + i] = true
            f[i * size + 8] = true
        }
        for (i in 0..7) {
            f[8 * size + (size - 1 - i)] = true
            f[(size - 1 - i) * size + 8] = true
        }
        if (version >= 7) {
            for (i in 0..5) {
                for (j in 0..2) {
                    f[(size - 11 + j) * size + i] = true
                    f[i * size + (size - 11 + j)] = true
                }
            }
        }
    }

    private fun placeDataBits(m: BooleanArray, f: BooleanArray, size: Int, codewords: ByteArray) {
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var up = true
        var col = size - 1
        while (col > 0) {
            if (col == 6) col--
            for (step in 0 until size) {
                val y = if (up) size - 1 - step else step
                for (dx in 0..1) {
                    val x = col - dx
                    if (!f[y * size + x]) {
                        val bit = if (bitIdx < totalBits) {
                            ((codewords[bitIdx ushr 3].toInt() ushr (7 - (bitIdx and 7))) and 1) != 0
                        } else false
                        m[y * size + x] = bit
                        bitIdx++
                    }
                }
            }
            up = !up
            col -= 2
        }
    }

    private fun applyMask(m: BooleanArray, f: BooleanArray, size: Int, mask: Int) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (f[y * size + x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> ((y / 2) + (x / 3)) % 2 == 0
                    5 -> ((x * y) % 2) + ((x * y) % 3) == 0
                    6 -> (((x * y) % 2) + ((x * y) % 3)) % 2 == 0
                    else -> (((x + y) % 2) + ((x * y) % 3)) % 2 == 0
                }
                if (invert) m[y * size + x] = !m[y * size + x]
            }
        }
    }

    private fun drawFormatInfo(m: BooleanArray, size: Int, mask: Int) {
        // ECC Level M indicator = 00
        val data = (0b00 shl 3) or mask
        var rem = data shl 10
        for (i in 0 until 5) {
            if (((rem ushr (14 - i)) and 1) != 0) rem = rem xor (0x537 shl (4 - i))
        }
        val bits = ((data shl 10) or rem) xor 0x5412
        for (i in 0..5) m[i * size + 8] = ((bits ushr i) and 1) != 0
        m[7 * size + 8] = ((bits ushr 6) and 1) != 0
        m[8 * size + 8] = ((bits ushr 7) and 1) != 0
        m[8 * size + 7] = ((bits ushr 8) and 1) != 0
        for (i in 9..14) m[8 * size + (14 - i)] = ((bits ushr i) and 1) != 0

        for (i in 0..7) m[8 * size + (size - 1 - i)] = ((bits ushr i) and 1) != 0
        for (i in 8..14) m[(size - 15 + i) * size + 8] = ((bits ushr i) and 1) != 0
    }

    private fun drawVersionInfo(m: BooleanArray, size: Int, version: Int) {
        var rem = version shl 12
        for (i in 0 until 6) {
            if (((rem ushr (17 - i)) and 1) != 0) rem = rem xor (0x1F25 shl (5 - i))
        }
        val bits = (version shl 12) or rem
        for (i in 0 until 18) {
            val dark = ((bits ushr i) and 1) != 0
            val a = size - 11 + (i % 3)
            val b = i / 3
            m[b * size + a] = dark
            m[a * size + b] = dark
        }
    }

    private fun penalty(m: BooleanArray, size: Int): Int {
        var score = 0
        for (y in 0 until size) {
            var run = 1
            for (x in 1 until size) {
                if (m[y * size + x] == m[y * size + x - 1]) run++ else { if (run >= 5) score += run - 2; run = 1 }
            }
            if (run >= 5) score += run - 2
        }
        for (x in 0 until size) {
            var run = 1
            for (y in 1 until size) {
                if (m[y * size + x] == m[(y - 1) * size + x]) run++ else { if (run >= 5) score += run - 2; run = 1 }
            }
            if (run >= 5) score += run - 2
        }
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = m[y * size + x]
                if (c == m[y * size + x + 1] && c == m[(y + 1) * size + x] && c == m[(y + 1) * size + x + 1]) score += 3
            }
        }
        return score
    }

    private fun setFunc(m: BooleanArray, f: BooleanArray, size: Int, x: Int, y: Int, dark: Boolean) {
        m[y * size + x] = dark
        f[y * size + x] = true
    }

    private class BitBuffer {
        private val bits = ArrayList<Boolean>(256)
        val length: Int get() = bits.size
        fun append(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add(((value ushr i) and 1) != 0)
        }
        fun toByteArray(): ByteArray {
            val out = ByteArray((bits.size + 7) / 8)
            for (i in bits.indices) {
                if (bits[i]) out[i ushr 3] = (out[i ushr 3].toInt() or (1 shl (7 - (i and 7)))).toByte()
            }
            return out
        }
    }
}
