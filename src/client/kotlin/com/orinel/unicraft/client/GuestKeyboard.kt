package com.orinel.unicraft.client

/** Layout of the guest console. Physical lets the guest handle any matching host layout. */
enum class GuestLayout { US, DE, PHYSICAL }

/** SDL scancodes identify physical keys. SDL text events supply the host's composed characters.
 * The helper protocol uses macOS virtual key numbers for both VZ and QEMU.
 */
class GuestKeyboard(private val layout: GuestLayout, private val send: (String) -> Boolean) {
    private val held = mutableMapOf<Int, Int>()
    private var modifiers = 0
    private var requested = 0
    private var pending = -1
    private var suppressText = false
    private var repeat = false

    private fun transition(code: Int, down: Boolean): Boolean =
        send("""{"op":"edge","code":$code,"down":$down}""")

    private fun sync(mask: Int): Boolean {
        for ((bit, code) in modifierKeys) {
            if ((modifiers xor mask) and bit == 0) continue
            if (!transition(code, mask and bit != 0)) return false
            modifiers = modifiers xor bit
        }
        return true
    }

    private fun press(scan: Int, code: Int, mask: Int): Boolean {
        if (held.containsKey(scan)) return true // guest owns typematic repeat
        if (!sync(mask) || !transition(code, true)) return false
        held[scan] = code
        return true
    }

    fun key(scan: Int, symbol: Int, mods: Int, down: Boolean, repeated: Boolean): Boolean {
        pending = -1
        suppressText = false
        repeat = repeated
        requested = mods and 0x0fc3
        if (scan in 224..231) {
            val bit = modifierBits[scan - 224]
            requested = if (down) requested or bit else requested and bit.inv()
            return sync(requested)
        }
        if (!down) {
            val code = held.remove(scan)
            return (code == null || transition(code,false)) && sync(requested)
        }
        if (repeated || scan in held) return true
        val printable = scan in 4..39 || scan in 44..56 || scan == 100
        val shortcut = requested and (192 or 3072 or 256) != 0
        if (layout != GuestLayout.PHYSICAL && printable && !shortcut) {
            pending = scan
            return true
        }
        suppressText = true
        val mapped = if (layout != GuestLayout.PHYSICAL && shortcut && symbol in 97..122)
            encode(symbol.toChar())?.first else null
        return press(scan, mapped ?: codes[scan] ?: return true, requested)
    }

    private fun encode(c: Char): Pair<Int, Int>? {
        val table = if (layout == GuestLayout.DE) de else us
        return table[c]
    }

    fun text(point: Int): Boolean {
        if (suppressText || repeat || layout == GuestLayout.PHYSICAL || point !in 32..65535) return true
        val scan = pending
        pending = -1
        val (code, mask) = encode(point.toChar()) ?: return true
        if (scan >= 0) return press(scan,code,mask)
        // Composed text without a corresponding hardware key is a single tap.
        return sync(mask) && transition(code,true) && transition(code,false) && sync(requested)
    }

    fun reset(): Boolean {
        pending = -1
        suppressText = false
        repeat = false
        requested = 0
        held.clear()
        modifiers = 0
        return send("""{"op":"reset"}""")
    }

    companion object {
        private val modifierBits = intArrayOf(64,1,256,1024,128,2,512,2048)
        private val modifierKeys = modifierBits.zip(listOf(59,56,58,55,62,60,61,54))
        private val codes = mapOf(
            4 to 0, 5 to 11, 6 to 8, 7 to 2, 8 to 14, 9 to 3, 10 to 5, 11 to 4, 12 to 34, 13 to 38, 14 to 40, 15 to 37,
            16 to 46, 17 to 45, 18 to 31, 19 to 35, 20 to 12, 21 to 15, 22 to 1, 23 to 17, 24 to 32, 25 to 9, 26 to 13,
            27 to 7, 28 to 16, 29 to 6, 30 to 18, 31 to 19, 32 to 20, 33 to 21, 34 to 23, 35 to 22, 36 to 26, 37 to 28,
            38 to 25, 39 to 29, 40 to 36, 41 to 53, 42 to 51, 43 to 48, 44 to 49, 45 to 27, 46 to 24, 47 to 33, 48 to 30,
            49 to 42, 51 to 41, 52 to 39, 53 to 50, 54 to 43, 55 to 47, 56 to 44,
            58 to 122, 59 to 120, 60 to 99, 61 to 118, 62 to 96, 63 to 97, 64 to 98, 65 to 100, 66 to 101, 67 to 109,
            68 to 103, 69 to 111, 74 to 115, 75 to 116, 76 to 117, 77 to 119, 78 to 121, 79 to 124, 80 to 123, 81 to 125, 82 to 126,
            57 to 57, 73 to 114, 88 to 76, 100 to 10,
        )
        private fun table(rows: Map<Int, String>): Map<Char, Pair<Int,Int>> = buildMap {
            for ((code, chars) in rows) chars.forEachIndexed { index,c ->
                put(c,code to when(index) { 0 -> 0; 1 -> 1; else -> 512 })
            }
        }
        private val usKeys = buildMap {
            for ((i,c) in "asdfhgzxcv bqweryt123465=97-80]ou[ip lj'k;\\,/nm.  `".withIndex()) {
                if (c != ' ') put(i,"$c${c.uppercaseChar()}")
            }
            put(49," ")
            for ((i, c) in "1234567890-=[]\\;',./`".withIndex()) {
                val n = entries.first { it.value.first() == c }.key
                put(n,"$c${"!@#\$%^&*()_+{}|:\"<>?~"[i]}")
            }
        }
        private val us = table(usKeys)
        private val de = table(usKeys + mapOf(
            6 to "yY", 16 to "zZ", 12 to "qQ@", 14 to "eE€", 10 to "<>|",
            18 to "1!", 19 to "2\"", 20 to "3§", 21 to "4$", 23 to "5%", 22 to "6&",
            26 to "7/{", 28 to "8([", 25 to "9)]", 29 to "0=}", 27 to "ß?\\", 24 to "´`",
            33 to "üÜ",30 to "+*~",41 to "öÖ",39 to "äÄ",42 to "#'",43 to ",;",
            47 to ".:",44 to "-_",50 to "^°"
        ))
    }
}
