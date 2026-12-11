package com.vedit.core.model.color

/** A `.cube` file that can't be used, with the reason the owner sees. */
class LutFormatException(message: String) : Exception(message)

/**
 * A 3D colour lookup table read from a `.cube` file (COL-06, the Adobe/Resolve format): [size]³ RGB entries, red
 * changing fastest, mapping the input range [domainMin]..[domainMax] per channel. 1D tables are refused with a
 * clear reason, never guessed at.
 */
class CubeLut(
    val title: String,
    val size: Int,
    val domainMin: DoubleArray,
    val domainMax: DoubleArray,
    /** size³ × 3 floats, red fastest, then green, then blue. */
    val data: FloatArray,
) {
    /** The table at [rgb] (0..1 inputs), trilinear, like the shader's 3D texture. */
    fun sample(rgb: DoubleArray): DoubleArray {
        val n = size - 1
        val f = DoubleArray(3) { c -> ((rgb[c] - domainMin[c]) / (domainMax[c] - domainMin[c])).coerceIn(0.0, 1.0) * n }
        val i0 = IntArray(3) { f[it].toInt().coerceAtMost(n - 1).coerceAtLeast(0) }
        val w = DoubleArray(3) { f[it] - i0[it] }
        val out = DoubleArray(3)
        for (dz in 0..1) for (dy in 0..1) for (dx in 0..1) {
            val weight = (if (dx == 0) 1 - w[0] else w[0]) * (if (dy == 0) 1 - w[1] else w[1]) * (if (dz == 0) 1 - w[2] else w[2])
            if (weight == 0.0) continue
            val idx = (((i0[2] + dz) * size + (i0[1] + dy)) * size + (i0[0] + dx)) * 3
            for (c in 0..2) out[c] += data[idx + c] * weight
        }
        return out
    }

    companion object {
        const val MIN_SIZE = 2
        /** 65 is the largest size in common use (about 3.3 MB of half floats on the GPU). */
        const val MAX_SIZE = 65

        /** Reads a `.cube` file's [text]. Throws [LutFormatException] with the reason for anything it can't use. */
        fun parse(text: String): CubeLut {
            var title = ""
            var size = 0
            val min = doubleArrayOf(0.0, 0.0, 0.0)
            val max = doubleArrayOf(1.0, 1.0, 1.0)
            var data: FloatArray? = null
            var n = 0
            for ((lineNo, raw) in text.lineSequence().withIndex()) {
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                val first = line[0]
                if (first.isLetter()) {
                    val word = line.substringBefore(' ').substringBefore('\t').uppercase()
                    val rest = line.substring(word.length).trim()
                    when (word) {
                        "TITLE" -> title = rest.trim('"')
                        "LUT_1D_SIZE" -> throw LutFormatException("This is a 1D LUT. Only 3D LUTs (LUT_3D_SIZE) can be used.")
                        "LUT_3D_SIZE" -> {
                            if (data != null) throw LutFormatException("LUT_3D_SIZE appears twice (line ${lineNo + 1}).")
                            size = rest.toIntOrNull() ?: throw LutFormatException("LUT_3D_SIZE is not a whole number (line ${lineNo + 1}).")
                            if (size !in MIN_SIZE..MAX_SIZE) throw LutFormatException("LUT_3D_SIZE is $size; sizes $MIN_SIZE to $MAX_SIZE can be used.")
                            data = FloatArray(size * size * size * 3)
                        }
                        "DOMAIN_MIN" -> numbers(rest, 3, lineNo).copyInto(min)
                        "DOMAIN_MAX" -> numbers(rest, 3, lineNo).copyInto(max)
                        "LUT_3D_INPUT_RANGE" -> numbers(rest, 2, lineNo).let { (a, b) -> min.fill(a); max.fill(b) }
                        // Other keywords (for example LUT_1D_INPUT_RANGE in a 3D file) carry nothing a 3D table needs.
                        else -> Unit
                    }
                    continue
                }
                val d = data ?: throw LutFormatException("Colour values come before LUT_3D_SIZE (line ${lineNo + 1}).")
                val v = numbers(line, 3, lineNo)
                if (n >= d.size / 3) throw LutFormatException("The file has more than $size³ = ${size * size * size} colour values.")
                for (c in 0..2) d[n * 3 + c] = v[c].toFloat()
                n++
            }
            val d = data ?: throw LutFormatException("This is not a 3D .cube LUT: LUT_3D_SIZE is missing.")
            val want = size * size * size
            if (n != want) throw LutFormatException("The file has $n colour values; a size-$size LUT needs $want.")
            for (c in 0..2) if (max[c] <= min[c]) throw LutFormatException("DOMAIN_MAX must be above DOMAIN_MIN.")
            return CubeLut(title, size, min, max, d)
        }

        private fun numbers(s: String, count: Int, lineNo: Int): DoubleArray {
            val parts = s.split(' ', '\t').filter { it.isNotEmpty() }
            if (parts.size != count) throw LutFormatException("Line ${lineNo + 1} should hold $count numbers: \"${s.take(40)}\".")
            return DoubleArray(count) { i ->
                val v = parts[i].toDoubleOrNull() ?: throw LutFormatException("Line ${lineNo + 1} has \"${parts[i]}\", which is not a number.")
                if (!v.isFinite()) throw LutFormatException("Line ${lineNo + 1} has a value that is not finite.")
                v
            }
        }
    }
}
