package com.ganji.tts

data class TextRun(val lang: String, val text: String)

object ScriptRouter {
    private fun scriptOf(ch: Char): String? = when {
        ch == '\u060C' || ch == '\u061B' || ch == '\u061F' || ch == '\u066A' -> null
        ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' ||
            ch in '\uFB50'..'\uFDFF' || ch in '\uFE70'..'\uFEFF' -> "fa"
        ch in 'A'..'Z' || ch in 'a'..'z' -> "en"
        else -> null
    }

    private fun isAttachPrev(ch: Char): Boolean =
        ch.isDigit() || ch in ".,!?;:؟،؛…)]}»%" || ch == '٪'

    fun splitRuns(raw: String, defaultLang: String = "fa"): List<TextRun> {
        if (raw.isBlank()) return emptyList()
        val runs = mutableListOf<TextRun>()
        var currentLang: String? = null
        val curBuf = StringBuilder()
        val pending = StringBuilder()

        for (ch in raw) {
            val sc = scriptOf(ch)
            if (sc == null) {
                pending.append(ch)
            } else if (currentLang == null || sc == currentLang) {
                currentLang = sc
                if (pending.isNotEmpty()) {
                    curBuf.append(pending)
                    pending.setLength(0)
                }
                curBuf.append(ch)
            } else {
                val neutral = pending.toString()
                pending.setLength(0)
                var splitIdx = 0
                while (splitIdx < neutral.length && !neutral[splitIdx].isWhitespace() && isAttachPrev(neutral[splitIdx])) {
                    splitIdx++
                }
                if (splitIdx > 0) curBuf.append(neutral, 0, splitIdx)
                flushRun(runs, currentLang, curBuf)

                currentLang = sc
                val rest = neutral.substring(splitIdx).trimStart()
                if (rest.isNotEmpty()) curBuf.append(rest)
                curBuf.append(ch)
            }
        }
        if (currentLang == null) {
            val t = pending.toString().trim()
            if (t.isNotEmpty()) runs.add(TextRun(defaultLang, t))
        } else {
            if (pending.isNotEmpty()) curBuf.append(pending)
            flushRun(runs, currentLang, curBuf)
        }
        return runs
    }

    private fun flushRun(out: MutableList<TextRun>, lang: String, buf: StringBuilder) {
        val text = buf.toString().trim()
        buf.setLength(0)
        if (text.isEmpty()) return
        if (out.isNotEmpty() && out.last().lang == lang) {
            val prev = out.removeAt(out.lastIndex)
            out.add(TextRun(lang, "${prev.text} $text"))
        } else {
            out.add(TextRun(lang, text))
        }
    }
}
