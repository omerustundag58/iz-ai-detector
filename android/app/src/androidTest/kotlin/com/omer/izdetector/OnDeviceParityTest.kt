package com.omer.izdetector

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.omer.izdetector.data.OnDeviceAnalyzer
import kotlin.math.abs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the real on-device analyzer against references produced by the Python pipeline
 * (ml/app.py) with the same quantized ONNX assets and tokenizer files.
 *
 * Exact score parity with desktop ORT is not expected: ONNX Runtime's INT8 kernels differ
 * between desktop and Android CPUs (same inputs, different rounding in quantized matmuls).
 * The bands, language, model, structure and heuristics must still match, and document and
 * sentence scores must stay within the tolerances observed for those kernel differences.
 */
@RunWith(AndroidJUnit4::class)
class OnDeviceParityTest {

    private val docTolerance = 0.15
    private val sentenceTolerance = 0.30

    @Test
    fun matchesExpectedBehaviorOnAllSamples() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val appContext = instrumentation.targetContext
        val testContext = instrumentation.context

        val expected = JSONObject(
            testContext.assets.open("ondevice_expected.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        )
        val names = expected.keys().asSequence().sorted().toList()
        assertEquals(6, names.size)

        val analyzer = OnDeviceAnalyzer(appContext)
        val warmStart = System.nanoTime()
        analyzer.warmUp()
        val warmMs = (System.nanoTime() - warmStart) / 1_000_000

        for (name in names) {
            val text = appContext.assets.open("samples/$name")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
                .trim()
            val ref = expected.getJSONObject(name)

            val start = System.nanoTime()
            val result = analyzer.analyze(text)
            val wallMs = (System.nanoTime() - start) / 1_000_000

            assertEquals("$name band", ref.getString("band"), result.band)
            assertEquals("$name language", ref.getString("language"), result.language)
            assertEquals("$name wordCount", ref.getInt("word_count"), result.wordCount)
            assertEquals("$name model", ref.getString("model"), result.model)
            assertEquals("$name modelId", ref.getString("model_id"), result.modelId)
            assertEquals("$name disclaimer", ref.getString("disclaimer"), result.disclaimer)
            val docDiff = abs(ref.getDouble("score") - result.score)
            assertEquals("$name docScore", ref.getDouble("score"), result.score, docTolerance)
            assertTrue("$name score aralığı dışında: ${result.score}", result.score in 0.0..1.0)

            val refSignals = ref.getJSONObject("signals")
            assertEquals("$name burstiness", refSignals.getDouble("burstiness"), result.signals.burstiness, 0.0011)
            assertEquals("$name suffixMonotony", refSignals.getDouble("suffix_monotony"), result.signals.suffixMonotony, 0.0011)
            assertEquals("$name transitionDensity", refSignals.getDouble("transition_density"), result.signals.transitionDensity, 0.0011)

            val refSentences = ref.getJSONArray("sentences")
            assertEquals("$name sentenceCount", refSentences.length(), result.sentences.size)
            var maxSentenceDiff = 0.0
            for (i in 0 until refSentences.length()) {
                val rs = refSentences.getJSONObject(i)
                val actual = result.sentences[i]
                assertEquals("$name sentence[$i].text", rs.getString("text"), actual.text)
                assertEquals("$name sentence[$i].words", rs.getInt("words"), actual.words)
                assertEquals("$name sentence[$i].paragraph", rs.getInt("paragraph"), actual.paragraph)
                val diff = abs(rs.getDouble("score") - actual.score)
                maxSentenceDiff = maxOf(maxSentenceDiff, diff)
                assertTrue("$name sentence[$i] skoru aralık dışında: ${actual.score}", actual.score in 0.0..1.0)
                if (diff > 0.0008) {
                    Log.i(
                        "IzParity",
                        "$name sentence[$i] ref=${rs.getDouble("score")} actual=${actual.score} diff=$diff text=${actual.text.take(60)}",
                    )
                }
            }

            Log.i(
                "IzParity",
                "$name score=${result.score} ref=${ref.getDouble("score")} diff=$docDiff " +
                    "maxSentenceDiff=$maxSentenceDiff elapsedMs=${result.elapsedMs} wallMs=$wallMs",
            )
            assertTrue("$name elapsedMs san Makul değil: ${result.elapsedMs}", result.elapsedMs in 0..60_000)
            assertTrue("$name maxSentenceDiff=$maxSentenceDiff", maxSentenceDiff <= sentenceTolerance)
        }
        Log.i("IzParity", "warmUpMs=$warmMs")
    }
}
