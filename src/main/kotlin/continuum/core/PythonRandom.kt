package continuum.core

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Python 3 [random.Random] (MT19937) so selection shuffles match the historical Python reference.
 */
class PythonRandom {
    private val state = IntArray(N)
    private var index: Int = N

    constructor(seed: Long?) {
        when (seed) {
            null -> seedFromBytes(ByteArray(N) { 0 })
            else -> seedFromBigInteger(BigInteger.valueOf(seed).abs())
        }
    }

    constructor(seedText: String) {
        seedFromBigInteger(stringSeedBigInteger(seedText))
    }

    fun getrandbits(k: Int): Long {
        require(k >= 0)
        if (k == 0) return 0
        return if (k <= 32) {
            genrandUint32().toLong() ushr (32 - k)
        } else {
            throw UnsupportedOperationException("getrandbits > 32 not needed for assignIds")
        }
    }

    fun shuffle(items: MutableList<String>) {
        for (i in items.size - 1 downTo 1) {
            val j = randBelow(i + 1)
            val tmp = items[i]
            items[i] = items[j]
            items[j] = tmp
        }
    }

    private fun seedFromBigInteger(bi: BigInteger) {
        val mag = bi.abs()
        val bits = mag.bitLength()
        val keyUsed = if (bits == 0) 1 else (bits - 1) / 32 + 1
        val bytes = ByteArray(keyUsed * 4)
        var raw = mag.toByteArray()
        if (raw.isNotEmpty() && raw[0] == 0.toByte()) {
            raw = raw.copyOfRange(1, raw.size)
        }
        for (i in raw.indices) {
            bytes[i] = raw[raw.lastIndex - i]
        }
        val keys = IntArray(keyUsed) { idx ->
            var v = 0
            for (b in 0 until 4) {
                v = v or ((bytes[idx * 4 + b].toInt() and 0xFF) shl (8 * b))
            }
            v
        }
        initByArray(keys)
    }

    private fun seedFromBytes(data: ByteArray) {
        val keys = IntArray((data.size + 3) / 4)
        for (i in data.indices) {
            keys[i / 4] = keys[i / 4] or ((data[i].toInt() and 0xFF) shl ((i % 4) * 8))
        }
        initByArray(keys)
    }

    private fun initGenrand(seed: UInt) {
        state[0] = seed.toInt()
        for (mti in 1 until N) {
            state[mti] =
                (1812433253U * (state[mti - 1].toUInt() xor (state[mti - 1].toUInt() shr 30)) + mti.toUInt()).toInt()
        }
        index = N
    }

    private fun initByArray(initKey: IntArray) {
        initGenrand(19650218U)
        var i = 1
        var j = 0
        var k = if (N > initKey.size) N else initKey.size
        while (k > 0) {
            state[i] =
                (
                    (
                        state[i].toUInt() xor
                            (
                                (state[i - 1].toUInt() xor (state[i - 1].toUInt() shr 30)) *
                                    1664525U
                                )
                        ) + initKey[j].toUInt() + j.toUInt()
                    ).toInt()
            i++
            j++
            if (i >= N) {
                state[0] = state[N - 1]
                i = 1
            }
            if (j >= initKey.size) {
                j = 0
            }
            k--
        }
        for (k2 in N - 1 downTo 1) {
            state[i] =
                (
                    (
                        state[i].toUInt() xor
                            (
                                (state[i - 1].toUInt() xor (state[i - 1].toUInt() shr 30)) *
                                    1566083941U
                                )
                        ) - i.toUInt()
                    ).toInt()
            i++
            if (i >= N) {
                state[0] = state[N - 1]
                i = 1
            }
        }
        state[0] = 0x80000000.toInt()
    }

    private fun genrandUint32(): UInt {
        var y: UInt
        if (index >= N) {
            for (kk in 0 until N - M) {
                y = (state[kk].toUInt() and UPPER_MASK) or (state[kk + 1].toUInt() and LOWER_MASK)
                state[kk] = (state[kk + M].toUInt() xor (y shr 1) xor MAG01[(y and 1U).toInt()].toUInt()).toInt()
            }
            for (kk in N - M until N - 1) {
                y = (state[kk].toUInt() and UPPER_MASK) or (state[kk + 1].toUInt() and LOWER_MASK)
                state[kk] =
                    (state[kk + (M - N)].toUInt() xor (y shr 1) xor MAG01[(y and 1U).toInt()].toUInt()).toInt()
            }
            y = (state[N - 1].toUInt() and UPPER_MASK) or (state[0].toUInt() and LOWER_MASK)
            state[N - 1] = (state[M - 1].toUInt() xor (y shr 1) xor MAG01[(y and 1U).toInt()].toUInt()).toInt()
            index = 0
        }
        y = state[index].toUInt()
        index++
        y = y xor (y shr 11)
        y = y xor ((y shl 7) and 0x9d2c5680u)
        y = y xor ((y shl 15) and 0xefc60000u)
        y = y xor (y shr 18)
        return y
    }

    private fun randBelow(n: Int): Int {
        require(n > 0)
        val k = Integer.SIZE - Integer.numberOfLeadingZeros(n)
        var r = getrandbits(k)
        while (r >= n) {
            r = getrandbits(k)
        }
        return r.toInt()
    }

    internal fun stateHead(): List<Long> = state.take(5).map { it.toUInt().toLong() }

    internal fun stateIndex(): Int = index

    companion object {
        private const val N = 624
        private const val M = 397
        private val MAG01 = intArrayOf(0x0, 0x9908b0df.toInt())
        private const val UPPER_MASK: UInt = 0x80000000u
        private const val LOWER_MASK: UInt = 0x7fffffffu

        fun assignIdsSeed(taskId: String, k: Int, mode: String): Long {
            val digest = MessageDigest.getInstance("SHA-1").digest("$taskId|$k|$mode".toByteArray())
            val hex = digest.joinToString("") { "%02x".format(it) }.take(12)
            return hex.toLong(16)
        }

        /** Python 3 `random.Random` version-2 seed from str/bytes (`a + sha512(a).digest()`). */
        fun stringSeedBigInteger(text: String): BigInteger {
            val bytes = text.toByteArray(Charsets.UTF_8)
            val digest = MessageDigest.getInstance("SHA-512").digest(bytes)
            return BigInteger(1, bytes + digest)
        }
    }
}
