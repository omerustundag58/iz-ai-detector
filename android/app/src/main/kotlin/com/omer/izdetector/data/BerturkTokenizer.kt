package com.omer.izdetector.data

import android.content.Context

/**
 * Case-sensitive BERT WordPiece tokenizer matching the Hugging Face
 * `BertTokenizer` configuration of the Turkish BERTurk detector:
 * lowercase=false, clean_text=true, handle_chinese_chars=true, no accent stripping.
 */
class BerturkTokenizer private constructor(private val vocab: Map<String, Int>) : TextTokenizer {
    override val padId: Int = PAD_ID
    override val needsTokenTypeIds: Boolean = true

    override fun encode(text: String): IntArray {
        val content = ArrayList<Int>(64)
        for (piece in preTokenize(normalize(text))) {
            wordPiece(piece, content)
        }
        val kept = if (content.size > MAX_CONTENT_TOKENS) content.subList(0, MAX_CONTENT_TOKENS) else content
        val result = IntArray(kept.size + 2)
        result[0] = CLS_ID
        for (i in kept.indices) result[i + 1] = kept[i]
        result[result.lastIndex] = SEP_ID
        return result
    }

    private fun normalize(text: String): String {
        val out = StringBuilder(text.length + 16)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            when {
                cp == 0 || cp == 0xFFFD -> Unit
                isUnicodeWhitespace(cp) -> out.append(' ')
                isUnicodeControl(cp) -> Unit
                isChineseCodePoint(cp) -> out.append(' ').appendCodePoint(cp).append(' ')
                else -> out.appendCodePoint(cp)
            }
        }
        return out.toString()
    }

    private fun preTokenize(normalized: String): List<String> {
        val tokens = ArrayList<String>()
        val current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                tokens.add(current.toString())
                current.setLength(0)
            }
        }
        var i = 0
        while (i < normalized.length) {
            val cp = normalized.codePointAt(i)
            i += Character.charCount(cp)
            when {
                isUnicodeWhitespace(cp) -> flush()
                isUnicodePunctuation(cp) -> {
                    flush()
                    tokens.add(String(Character.toChars(cp)))
                }
                else -> current.appendCodePoint(cp)
            }
        }
        flush()
        return tokens
    }

    private fun wordPiece(token: String, out: MutableList<Int>) {
        if (token.codePointCount(0, token.length) > MAX_INPUT_CHARS_PER_WORD) {
            out.add(UNK_ID)
            return
        }
        val length = token.length
        var start = 0
        while (start < length) {
            var end = length
            var matched: Int? = null
            while (end > start) {
                val sub = if (start > 0) {
                    "##" + token.substring(start, end)
                } else {
                    token.substring(start, end)
                }
                val id = vocab[sub]
                if (id != null) {
                    matched = id
                    break
                }
                end -= 1
            }
            if (matched == null) {
                out.add(UNK_ID)
                return
            }
            out.add(matched)
            start = end
        }
    }

    companion object {
        const val MAX_TOKENS = 512
        private const val MAX_CONTENT_TOKENS = MAX_TOKENS - 2
        private const val MAX_INPUT_CHARS_PER_WORD = 100
        private const val PAD_ID = 0
        private const val UNK_ID = 1
        private const val CLS_ID = 2
        private const val SEP_ID = 3

        fun fromVocabText(text: String): BerturkTokenizer {
            val vocab = HashMap<String, Int>(40_000)
            var id = 0
            text.lineSequence().forEach { token ->
                if (token.isNotEmpty()) {
                    vocab[token] = id
                    id += 1
                }
            }
            require(vocab.isNotEmpty()) { "BERTurk vocab is empty" }
            return BerturkTokenizer(vocab)
        }

        fun fromAssets(context: Context, path: String): BerturkTokenizer =
            context.assets.open(path).bufferedReader(Charsets.UTF_8).use { fromVocabText(it.readText()) }
    }
}
