package com.omer.izdetector.data

import android.content.Context
import java.util.regex.Pattern
import org.json.JSONObject

/**
 * Byte-level BPE tokenizer matching the Hugging Face `RobertaTokenizer`
 * configuration of the English detector: add_prefix_space=false,
 * no normalizer, GPT-2 pre-tokenization regex, <s>/<sep> special tokens.
 */
class RobertaTokenizer private constructor(
    private val vocab: Map<String, Int>,
    private val ranks: Map<String, Int>,
) : TextTokenizer {
    override val padId: Int = PAD_ID
    override val needsTokenTypeIds: Boolean = false

    private val cache = HashMap<String, IntArray>(2048)

    override fun encode(text: String): IntArray {
        val content = ArrayList<Int>(64)
        val matcher = PRETOKENIZER.matcher(text)
        while (matcher.find() && content.size < MAX_CONTENT_TOKENS) {
            val piece = matcher.group()
            val ids = bpe(byteLevelEncode(piece))
            for (id in ids) {
                content.add(id)
                if (content.size == MAX_CONTENT_TOKENS) break
            }
        }
        val result = IntArray(content.size + 2)
        result[0] = BOS_ID
        for (i in content.indices) result[i + 1] = content[i]
        result[result.lastIndex] = EOS_ID
        return result
    }

    private fun byteLevelEncode(piece: String): String {
        val bytes = piece.toByteArray(Charsets.UTF_8)
        val out = StringBuilder(bytes.size)
        for (byte in bytes) out.append(BYTE_TO_CHAR[byte.toInt() and 0xFF])
        return out.toString()
    }

    private fun bpe(token: String): IntArray {
        cache[token]?.let { return it }
        var word = ArrayList<String>(token.length)
        var i = 0
        while (i < token.length) {
            val cp = token.codePointAt(i)
            word.add(String(Character.toChars(cp)))
            i += Character.charCount(cp)
        }
        while (word.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestFirst: String? = null
            var bestSecond: String? = null
            for (j in 0 until word.size - 1) {
                val rank = ranks[pairKey(word[j], word[j + 1])] ?: continue
                if (rank < bestRank) {
                    bestRank = rank
                    bestFirst = word[j]
                    bestSecond = word[j + 1]
                }
            }
            if (bestFirst == null || bestSecond == null) break
            val merged = bestFirst + bestSecond
            val next = ArrayList<String>(word.size)
            var j = 0
            while (j < word.size) {
                if (j < word.size - 1 && word[j] == bestFirst && word[j + 1] == bestSecond) {
                    next.add(merged)
                    j += 2
                } else {
                    next.add(word[j])
                    j += 1
                }
            }
            word = next
        }
        val ids = IntArray(word.size) { vocab[word[it]] ?: UNK_ID }
        cache[token] = ids
        return ids
    }

    companion object {
        const val MAX_TOKENS = 512
        private const val MAX_CONTENT_TOKENS = MAX_TOKENS - 2
        private const val BOS_ID = 0
        private const val PAD_ID = 1
        private const val EOS_ID = 2
        private const val UNK_ID = 3

        // Android's ICU regex engine rejects Pattern.UNICODE_CHARACTER_CLASS; its character
        // classes are Unicode-aware by default, so the flag is omitted.
        private val PRETOKENIZER: Pattern = Pattern.compile(
            "'s|'t|'re|'ve|'m|'ll|'d| ?\\p{L}+| ?\\p{N}+| ?[^\\s\\p{L}\\p{N}]+|\\s+(?!\\S)|\\s+",
        )

        private val BYTE_TO_CHAR: Array<Char> = buildByteToChar()

        private fun buildByteToChar(): Array<Char> {
            val direct = ArrayList<Int>(256)
            direct.addAll(33..126)
            direct.addAll(161..172)
            direct.addAll(174..255)
            val chars = arrayOfNulls<Char>(256)
            for (b in direct) chars[b] = b.toChar()
            var n = 0
            for (b in 0..255) {
                if (chars[b] == null) {
                    chars[b] = (256 + n).toChar()
                    n += 1
                }
            }
            return Array(256) { chars[it]!! }
        }

        private fun pairKey(first: String, second: String): String = "$first\u0000$second"

        fun fromTexts(vocabJson: String, mergesText: String): RobertaTokenizer {
            val json = JSONObject(vocabJson)
            val vocab = HashMap<String, Int>(json.length() * 2)
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                vocab[key] = json.getInt(key)
            }
            val ranks = HashMap<String, Int>(60_000)
            var rank = 0
            mergesText.lineSequence().forEach { line ->
                if (line.isBlank() || line.startsWith("#version")) return@forEach
                val space = line.indexOf(' ')
                if (space <= 0) return@forEach
                ranks[pairKey(line.substring(0, space), line.substring(space + 1))] = rank
                rank += 1
            }
            require(vocab.isNotEmpty() && ranks.isNotEmpty()) { "RoBERTa tokenizer files are empty" }
            return RobertaTokenizer(vocab, ranks)
        }

        fun fromAssets(context: Context, vocabPath: String, mergesPath: String): RobertaTokenizer {
            val vocab = context.assets.open(vocabPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val merges = context.assets.open(mergesPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            return fromTexts(vocab, merges)
        }
    }
}
