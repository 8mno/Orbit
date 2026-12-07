package app.orbit.android.pcscreen

/** Start-code positions (index of the first byte after the code) and the NAL type that follows. */
private fun nalStarts(data: ByteArray): List<Pair<Int, Int>> {
    val result = ArrayList<Pair<Int, Int>>()
    var i = 0
    while (i + 3 < data.size) {
        if (data[i].toInt() == 0 && data[i + 1].toInt() == 0 && data[i + 2].toInt() == 1) {
            result.add((i + 3) to (data[i + 3].toInt() and 0x1f))
            i += 3
        } else {
            i++
        }
    }
    return result
}

/** SPS and PPS NAL units (each with a 4-byte start code) from an access unit, or null if it has none. */
fun extractParameterSets(unit: ByteArray): Pair<ByteArray, ByteArray>? {
    val starts = nalStarts(unit)
    var sps: ByteArray? = null
    var pps: ByteArray? = null
    for ((index, entry) in starts.withIndex()) {
        val (begin, type) = entry
        if (type != 7 && type != 8) continue
        var end = if (index + 1 < starts.size) starts[index + 1].first - 3 else unit.size
        // A 4-byte start code of the next NAL begins one byte earlier.
        if (end > begin && end <= unit.size && end - 1 >= begin && end < unit.size && unit[end - 1].toInt() == 0) end--
        val nal = byteArrayOf(0, 0, 0, 1) + unit.copyOfRange(begin, end)
        if (type == 7) sps = nal else pps = nal
    }
    return if (sps != null && pps != null) sps to pps else null
}
