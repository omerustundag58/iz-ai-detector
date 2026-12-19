package com.omer.izdetector.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.File
import java.nio.LongBuffer
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class Sentence(
    val text: String,
    val score: Double,
    val words: Int,
    val paragraph: Int,
)

data class Signals(
    val burstiness: Double,
    val suffixMonotony: Double,
    val transitionDensity: Double,
)

data class AnalyzeResponse(
    val band: String,
    val score: Double,
    val sentences: List<Sentence>,
    val signals: Signals,
    val model: String,
    val modelId: String,
    val language: String,
    val wordCount: Int,
    val elapsedMs: Int,
    val disclaimer: String,
)

class AnalyzerException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Fully on-device analyzer. Copies the INT8 ONNX models out of the APK assets
 * on first use, runs inference with ONNX Runtime, and mirrors the scoring
 * pipeline of ml/app.py (paragraph chunks, sentence calibration, signals).
 */
class OnDeviceAnalyzer(context: Context) {
    private val appContext = context.applicationContext
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val lock = ReentrantLock()
    private val modelsDir = File(appContext.filesDir, "models")

    private val trTokenizer: TextTokenizer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BerturkTokenizer.fromAssets(appContext, "models/berturk_vocab.txt")
    }
    private val enTokenizer: TextTokenizer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        RobertaTokenizer.fromAssets(appContext, "models/roberta_vocab.json", "models/roberta_merges.txt")
    }

    private class Model(
        val session: OrtSession,
        val tokenizer: TextTokenizer,
        val label: String,
        val modelId: String,
    )

    private var trModel: Model? = null
    private var enModel: Model? = null

    /** Loads + warms the Turkish model so the first analysis is fast. */
    fun warmUp() {
        lock.withLock {
            val model = ensureModel("tr")
            predict(model, listOf("Bu, modelin hazır olduğunu doğrulamak için kısa bir cümledir."))
        }
    }

    fun analyze(rawText: String): AnalyzeResponse = lock.withLock {
        val started = System.nanoTime()
        val text = rawText.trim()
        if (text.isEmpty()) {
            throw AnalyzerException("Analiz için bir metin yapıştırın.")
        }
        val count = countWords(text)
        if (count < MIN_WORDS) {
            throw AnalyzerException("Metin çok kısa: $count kelime. En az $MIN_WORDS kelime gerekli.")
        }
        if (count > MAX_WORDS) {
            throw AnalyzerException("Metin çok uzun: $count kelime. En fazla $MAX_WORDS kelime.")
        }

        val language = detectLanguage(text)
        val model = ensureModel(if (language == "en") "en" else "tr")

        val allSentences = ArrayList<String>()
        val allSentenceScores = ArrayList<Double>()
        val allParagraphs = ArrayList<Int>()
        val paraScores = ArrayList<Double>()
        val paraWeights = ArrayList<Int>()

        for ((paraIdx, paragraph) in splitParagraphs(text).withIndex()) {
            val sentences = splitSentences(paragraph)
            if (sentences.isEmpty()) continue

            val paraScore = scoreParagraph(model, sentences)
            val rawScores = scoreSentences(model, sentences)
            val weights = sentences.map { max(1, countWords(it)) }
            val meanRaw = rawScores.indices.sumOf { rawScores[it] * weights[it] } / weights.sum()

            // Center sentences on the paragraph score while preserving their
            // relative signal. Short sentences shrink toward the paragraph
            // score because they are noisy on their own.
            for (i in sentences.indices) {
                val reliability = min(1.0, weights[i] / 12.0)
                val adjusted = paraScore + (rawScores[i] - meanRaw) * reliability
                allSentences.add(sentences[i])
                allSentenceScores.add(adjusted.coerceIn(0.0, 1.0))
                allParagraphs.add(paraIdx)
            }
            paraScores.add(paraScore)
            paraWeights.add(weights.sum())
        }

        if (allSentences.isEmpty()) {
            throw AnalyzerException("Anlamlı bir cümle bulunamadı.")
        }

        var docScore = paraScores.indices.sumOf { paraScores[it] * paraWeights[it] } / paraWeights.sum()
        docScore = docScore.coerceIn(0.0, 1.0)

        val elapsedMs = ((System.nanoTime() - started) / 1_000_000L).toInt()
        return AnalyzeResponse(
            band = bandFor(docScore),
            score = round(docScore, 4),
            sentences = allSentences.indices.map { i ->
                Sentence(
                    text = allSentences[i],
                    score = round(allSentenceScores[i], 4),
                    words = countWords(allSentences[i]),
                    paragraph = allParagraphs[i],
                )
            },
            signals = computeSignals(text, allSentences),
            model = model.label,
            modelId = model.modelId,
            language = language,
            wordCount = count,
            elapsedMs = elapsedMs,
            disclaimer = DISCLAIMER,
        )
    }

    private fun ensureModel(language: String): Model {
        if (language == "en") {
            enModel?.let { return it }
            val tokenizer = try {
                enTokenizer
            } catch (e: Exception) {
                throw AnalyzerException("İngilizce tokenizer yüklenemedi.", e)
            }
            val session = createSession(extractAsset("roberta.onnx"))
            return Model(session, tokenizer, "RoBERTa · EN", EN_MODEL_ID).also { enModel = it }
        }
        trModel?.let { return it }
        val tokenizer = try {
            trTokenizer
        } catch (e: Exception) {
            throw AnalyzerException("Türkçe tokenizer yüklenemedi.", e)
        }
        val session = createSession(extractAsset("berturk.onnx"))
        return Model(session, tokenizer, "BERTurk v11", TR_MODEL_ID).also { trModel = it }
    }

    private fun extractAsset(assetName: String): File {
        if (!modelsDir.exists() && !modelsDir.mkdirs()) {
            throw AnalyzerException("Model klasörü oluşturulamadı.")
        }
        val out = File(modelsDir, assetName)
        val rev = File(modelsDir, "$assetName.rev")
        if (out.isFile && out.length() > 0 && rev.isFile && rev.readText() == MODEL_REVISION) {
            return out
        }
        val tmp = File(modelsDir, "$assetName.tmp")
        try {
            appContext.assets.open("models/$assetName").use { input ->
                tmp.outputStream().buffered(1 shl 20).use { output ->
                    input.copyTo(output, 1 shl 20)
                }
            }
            if (out.exists()) out.delete()
            if (!tmp.renameTo(out)) {
                tmp.copyTo(out, overwrite = true)
                tmp.delete()
            }
            rev.writeText(MODEL_REVISION)
            return out
        } catch (e: Exception) {
            tmp.delete()
            throw AnalyzerException("Model dosyası cihaza çıkarılamadı ($assetName).", e)
        }
    }

    private fun createSession(file: File): OrtSession {
        val options = OrtSession.SessionOptions()
        try {
            options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            options.setInterOpNumThreads(1)
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            return env.createSession(file.absolutePath, options)
        } catch (e: Exception) {
            throw AnalyzerException("Model cihazda yüklenemedi. Uygulamayı yeniden başlatmayı deneyin.", e)
        } finally {
            options.close()
        }
    }

    private fun predict(model: Model, texts: List<String>): DoubleArray {
        if (texts.isEmpty()) return DoubleArray(0)
        val encoded = texts.map { model.tokenizer.encode(it) }
        val maxLen = encoded.maxOf { it.size }.coerceAtLeast(1)
        val batch = encoded.size
        val ids = LongArray(batch * maxLen) { model.tokenizer.padId.toLong() }
        val mask = LongArray(batch * maxLen)
        val types = if (model.tokenizer.needsTokenTypeIds) LongArray(batch * maxLen) else null
        for (i in encoded.indices) {
            val offset = i * maxLen
            val tokens = encoded[i]
            for (j in tokens.indices) {
                ids[offset + j] = tokens[j].toLong()
                mask[offset + j] = 1L
            }
        }
        val shape = longArrayOf(batch.toLong(), maxLen.toLong())
        val inputs = HashMap<String, OnnxTensor>()
        OnnxTensor.createTensor(env, LongBuffer.wrap(ids), shape).use { idTensor ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(mask), shape).use { maskTensor ->
                inputs["input_ids"] = idTensor
                inputs["attention_mask"] = maskTensor
                if (types != null) {
                    OnnxTensor.createTensor(env, LongBuffer.wrap(types), shape).use { typeTensor ->
                        inputs["token_type_ids"] = typeTensor
                        return runSession(model, inputs, batch)
                    }
                } else {
                    return runSession(model, inputs, batch)
                }
            }
        }
    }

    private fun runSession(model: Model, inputs: Map<String, OnnxTensor>, batch: Int): DoubleArray {
        val probs = DoubleArray(batch)
        try {
            model.session.run(inputs).use { result ->
                val logits = result.get(0).value as Array<*>
                for (i in 0 until batch) {
                    val row = logits[i] as FloatArray
                    val l0 = row[0].toDouble()
                    val l1 = row[1].toDouble()
                    val m = max(l0, l1)
                    val e0 = exp(l0 - m)
                    val e1 = exp(l1 - m)
                    probs[i] = e1 / (e0 + e1)
                }
            }
        } catch (e: Exception) {
            throw AnalyzerException("Model çıkarımı başarısız oldu.", e)
        }
        return probs
    }

    private fun scoreSentences(model: Model, sentences: List<String>): List<Double> {
        // Sort by length to reduce padding, then restore original order.
        val order = sentences.indices.sortedBy { sentences[it].length }
        val scores = DoubleArray(sentences.size)
        for (start in order.indices step BATCH_SIZE) {
            val indices = order.subList(start, min(start + BATCH_SIZE, order.size))
            val preds = predict(model, indices.map { sentences[it] })
            for (k in indices.indices) scores[indices[k]] = preds[k]
        }
        return scores.toList()
    }

    private fun scoreParagraph(model: Model, sentences: List<String>): Double {
        val chunks = ArrayList<String>()
        val current = ArrayList<String>()
        var currentWords = 0
        for (sentence in sentences) {
            val words = countWords(sentence)
            if (current.isNotEmpty() && currentWords + words > PARAGRAPH_CHUNK_WORDS) {
                chunks.add(current.joinToString(" "))
                current.clear()
                currentWords = 0
            }
            current.add(sentence)
            currentWords += words
        }
        if (current.isNotEmpty()) chunks.add(current.joinToString(" "))
        if (chunks.isEmpty()) return 0.5
        val preds = predict(model, chunks)
        val weights = chunks.map { max(1, countWords(it)) }
        return preds.indices.sumOf { preds[it] * weights[it] } / weights.sum()
    }

    private fun computeSignals(text: String, sentences: List<String>): Signals {
        val lengths = if (sentences.isEmpty()) listOf(0) else sentences.map { countWords(it) }
        val meanLen = lengths.sum().toDouble() / lengths.size
        val cv = if (meanLen > 0) {
            val variance = lengths.sumOf { (it - meanLen) * (it - meanLen) } / lengths.size
            sqrt(variance) / meanLen
        } else {
            0.0
        }
        val burstiness = (cv / 0.9).coerceIn(0.0, 1.0)
        val copulaHits = sentences.count { COPULA_RE.containsMatchIn(it.trim()) }
        val suffixMonotony = if (sentences.isEmpty()) 0.0 else copulaHits.toDouble() / sentences.size
        val totalWords = max(1, countWords(text))
        val transitionHits = TRANSITION_RE.findAll(text).count()
        val densityPer100 = transitionHits.toDouble() / totalWords * 100.0
        val transitionDensity = (densityPer100 / 4.0).coerceIn(0.0, 1.0)
        return Signals(
            burstiness = round(burstiness, 3),
            suffixMonotony = round(min(1.0, suffixMonotony), 3),
            transitionDensity = round(transitionDensity, 3),
        )
    }

    companion object {
        const val DISCLAIMER =
            "Bu sonuç kanıt değil, triyajdır. Kısa metinlerde, akademik yazıda ve " +
                "yeniden yazılmış (paraphrase) metinlerde yanılabilir; nihai kararı bir " +
                "insan vermelidir."

        private const val TR_MODEL_ID = "ads2009/turkish-ai-text-detector-berturk-v11-gemini"
        private const val EN_MODEL_ID = "fakespot-ai/roberta-base-ai-text-detection-v1"
        private const val MODEL_REVISION = "0.2.0"
        private const val MIN_WORDS = 40
        private const val MAX_WORDS = 1500
        private const val BATCH_SIZE = 16
        private const val PARAGRAPH_CHUNK_WORDS = 350

        private val HORIZONTAL_SPACE = Regex("[ \\t]+")
        private val LANGUAGE_WORD = Regex("[a-zçğıöşü]+")
        private val TURKISH_CHARS = "çğıöşüÇĞİÖŞÜ".toSet()
        private val TR_STOPWORDS = setOf(
            "ve", "bir", "bu", "için", "ile", "da", "de", "ama", "çok", "daha",
            "gibi", "olarak", "olan", "var", "yok", "ben", "sen", "biz", "siz",
            "değil", "ne", "ki", "mi", "mı", "mu", "mü", "her", "sonra", "kadar",
        )
        private val TRANSITION_PHRASES = listOf(
            "ancak", "ayrıca", "bununla birlikte", "dolayısıyla", "sonuç olarak",
            "öte yandan", "bu bağlamda", "günümüzde", "özellikle", "buna ek olarak",
            "bu doğrultuda", "her şeyden önce", "diğer taraftan", "buna karşın",
            "moreover", "furthermore", "in conclusion", "additionally", "however",
            "therefore", "overall", "crucially", "in today's world",
        )
        private val TRANSITION_RE = Regex(
            TRANSITION_PHRASES.joinToString("|") { Regex.escape(it) },
            RegexOption.IGNORE_CASE,
        )
        private val COPULA_RE = Regex(
            "(dır|dir|dur|dür|tır|tir|tur|tür|maktadır|mektedir)\\.?$",
            RegexOption.IGNORE_CASE,
        )

        internal fun countWords(text: String): Int {
            // Same as Python's \S+ split: runs of non-whitespace characters using Unicode whitespace.
            var count = 0
            var inWord = false
            for (ch in text) {
                if (isUnicodeWhitespace(ch.code)) {
                    inWord = false
                } else if (!inWord) {
                    inWord = true
                    count++
                }
            }
            return count
        }

        internal fun detectLanguage(text: String): String {
            val lowered = text.lowercase(Locale.ROOT)
            val words = LANGUAGE_WORD.findAll(lowered).map { it.value }.toList()
            if (words.isEmpty()) return "tr"
            val trCharHits = text.count { it in TURKISH_CHARS }
            val trWordHits = words.count { it in TR_STOPWORDS }
            return if (trCharHits >= 2 || trWordHits.toDouble() / words.size >= 0.08) "tr" else "en"
        }

        private fun isSentenceTerminal(ch: Char): Boolean =
            ch == '.' || ch == '!' || ch == '?' || ch == '…'

        private fun hasWordChar(text: String): Boolean =
            text.any { it.isLetterOrDigit() || it == '_' }

        internal fun splitSentences(text: String): List<String> {
            val cleaned = HORIZONTAL_SPACE.replace(text.replace("\r\n", "\n"), " ").trim()
            if (cleaned.isEmpty()) return emptyList()

            // Equivalent to Python's re.split(r"(?<=[.!?…])\s+|\n+", cleaned) followed by
            // strip + drop fragments without word characters. Implemented manually because
            // Android's ICU regex engine rejects variable-width lookbehind patterns.
            val parts = ArrayList<String>()
            var start = 0
            var i = 0
            val n = cleaned.length
            while (i < n) {
                if (!isUnicodeWhitespace(cleaned[i].code)) {
                    i++
                    continue
                }
                var j = i
                var hasNewline = false
                while (j < n && isUnicodeWhitespace(cleaned[j].code)) {
                    if (cleaned[j] == '\n') hasNewline = true
                    j++
                }
                val endsSentence = i > 0 && isSentenceTerminal(cleaned[i - 1])
                if (endsSentence || hasNewline) {
                    val piece = cleaned.substring(start, i).trim()
                    if (piece.isNotEmpty() && hasWordChar(piece)) parts.add(piece)
                    start = j
                }
                i = j
            }
            if (start < n) {
                val piece = cleaned.substring(start).trim()
                if (piece.isNotEmpty() && hasWordChar(piece)) parts.add(piece)
            }
            return parts
        }

        internal fun splitParagraphs(text: String): List<String> {
            val stripped = text.trim()
            if (stripped.isEmpty()) return listOf(stripped)

            // Equivalent to Python's re.split(r"\n\s*\n+", stripped): split at whitespace runs
            // that contain at least two newlines.
            val parts = ArrayList<String>()
            var start = 0
            var i = 0
            val n = stripped.length
            while (i < n) {
                if (!isUnicodeWhitespace(stripped[i].code)) {
                    i++
                    continue
                }
                var j = i
                var newlines = 0
                while (j < n && isUnicodeWhitespace(stripped[j].code)) {
                    if (stripped[j] == '\n') newlines++
                    j++
                }
                if (newlines >= 2) {
                    val piece = stripped.substring(start, i).trim()
                    if (piece.isNotEmpty()) parts.add(piece)
                    start = j
                }
                i = j
            }
            if (start < n) {
                val piece = stripped.substring(start).trim()
                if (piece.isNotEmpty()) parts.add(piece)
            }
            return parts.ifEmpty { listOf(stripped) }
        }

        internal fun bandFor(score: Double): String = when {
            score < 0.40 -> "likely_human"
            score <= 0.65 -> "uncertain"
            else -> "likely_ai"
        }

        private fun round(value: Double, digits: Int): Double {
            var factor = 1.0
            repeat(digits) { factor *= 10.0 }
            return Math.round(value * factor) / factor
        }
    }
}
