package id.galeri.berurut

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream

/**
 * Lama satu putaran GIF atau WebP animasi dalam milidetik.
 * Hasil 0 berarti gambar diam (atau bukan GIF/WebP).
 */
fun animationDurationMs(input: InputStream): Long {
    val d = DataInputStream(BufferedInputStream(input))
    var frames = 0
    var total = 0L

    fun skip(n: Long) {
        var left = n
        while (left > 0) {
            val s = d.skip(left)
            if (s > 0) {
                left -= s
            } else {
                d.readByte()
                left--
            }
        }
    }

    fun skipBlocks() {
        while (true) {
            val n = d.readUnsignedByte()
            if (n == 0) return
            skip(n.toLong())
        }
    }

    fun le(bytes: Int): Long {
        var v = 0L
        for (i in 0 until bytes) v = v or (d.readUnsignedByte().toLong() shl (8 * i))
        return v
    }

    fun frame(ms: Long) {
        frames++
        total += if (ms <= 10) 100 else ms
    }

    fun tag(): String = String(ByteArray(4).also { d.readFully(it) }, Charsets.ISO_8859_1)

    // File yang terpotong tetap dihitung sejauh yang terbaca
    runCatching {
        when (tag()) {
            "GIF8" -> {
                skip(6) // sisa tanda versi, lebar, tinggi
                val packed = d.readUnsignedByte()
                skip(2)
                if (packed and 0x80 != 0) skip(3L shl ((packed and 7) + 1))
                var delay = 0L
                while (true) {
                    when (d.readUnsignedByte()) {
                        0x21 -> {
                            if (d.readUnsignedByte() == 0xF9) {
                                skip(2) // panjang blok, flag
                                delay = le(2) * 10
                                skip(1)
                            }
                            skipBlocks()
                        }
                        0x2C -> {
                            skip(8)
                            val p = d.readUnsignedByte()
                            if (p and 0x80 != 0) skip(3L shl ((p and 7) + 1))
                            skip(1)
                            skipBlocks()
                            frame(delay)
                            delay = 0
                        }
                        else -> break
                    }
                }
            }
            "RIFF" -> {
                skip(4)
                if (tag() == "WEBP") {
                    while (true) {
                        val id = tag()
                        val size = le(4)
                        val padded = size + (size and 1)
                        if (id == "ANMF" && size >= 16) {
                            skip(12)
                            frame(le(3))
                            skip(padded - 15)
                        } else {
                            skip(padded)
                        }
                    }
                }
            }
        }
    }
    return if (frames > 1) total else 0
}
