package com.omer.izdetector.data

import java.io.File
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenizerParityTest {
    private fun asset(name: String): File {
        val candidates = listOf(
            File("src/main/assets/models/$name"),
            File("app/src/main/assets/models/$name"),
            File("../app/src/main/assets/models/$name"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Asset not found: $name (cwd=${File(".").absolutePath})")
    }

    private fun resource(name: String): File {
        val candidates = listOf(
            File("src/test/resources/$name"),
            File("app/src/test/resources/$name"),
            File("../app/src/test/resources/$name"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Test resource not found: $name")
    }

    private data class Case(val text: String, val expected: List<Int>)

    private fun loadCases(file: String): List<Case> =
        resource(file).readLines(Charsets.UTF_8).filter { it.isNotBlank() }.map { line ->
            val parts = line.split('\t')
            val text = String(Base64.getDecoder().decode(parts[0]), Charsets.UTF_8)
            val ids = if (parts[1].isEmpty()) emptyList() else parts[1].split(',').map { it.toInt() }
            Case(text, ids)
        }

    private fun check(tokenizer: TextTokenizer, cases: List<Case>, label: String) {
        var passed = 0
        for (case in cases) {
            val actual = tokenizer.encode(case.text).toList()
            val ok = actual == case.expected
            if (!ok) {
                val firstDiff = (0 until minOf(actual.size, case.expected.size)).firstOrNull { actual[it] != case.expected[it] }
                val preview = case.text.take(90).replace("\n", "\\n").replace("\t", "\\t")
                assertEquals(
                    "$label mismatch for [${case.text.length} chars] \"$preview\" at index $firstDiff " +
                        "(actual size=${actual.size}, expected size=${case.expected.size}); " +
                        "actual=${actual.take(24)} expected=${case.expected.take(24)}",
                    case.expected,
                    actual,
                )
            }
            passed += 1
        }
        assertTrue(passed == cases.size)
    }

    @Test
    fun berturkMatchesHuggingFace() {
        val tokenizer = BerturkTokenizer.fromVocabText(asset("berturk_vocab.txt").readText(Charsets.UTF_8))
        val cases = loadCases("tokenizer_cases_tr.tsv")
        assertTrue(cases.size >= 70)
        check(tokenizer, cases, "BERTurk")
    }

    @Test
    fun robertaMatchesHuggingFace() {
        val tokenizer = RobertaTokenizer.fromTexts(
            asset("roberta_vocab.json").readText(Charsets.UTF_8),
            asset("roberta_merges.txt").readText(Charsets.UTF_8),
        )
        val cases = loadCases("tokenizer_cases_en.tsv")
        assertTrue(cases.size >= 70)
        check(tokenizer, cases, "RoBERTa")
    }

    @Test
    fun berturkMatchesOnSampleSentences() {
        val tokenizer = BerturkTokenizer.fromVocabText(asset("berturk_vocab.txt").readText(Charsets.UTF_8))
        val cases = loadCases("sample_sentences_tr.tsv")
        assertTrue(cases.size >= 40)
        check(tokenizer, cases, "BERTurk/samples")
    }

    @Test
    fun robertaMatchesOnSampleSentences() {
        val tokenizer = RobertaTokenizer.fromTexts(
            asset("roberta_vocab.json").readText(Charsets.UTF_8),
            asset("roberta_merges.txt").readText(Charsets.UTF_8),
        )
        val cases = loadCases("sample_sentences_en.tsv")
        assertTrue(cases.size >= 18)
        check(tokenizer, cases, "RoBERTa/samples")
    }

    @Test
    fun berturkMatchesOnParagraphChunks() {
        val tokenizer = BerturkTokenizer.fromVocabText(asset("berturk_vocab.txt").readText(Charsets.UTF_8))
        val cases = loadCases("sample_chunks_tr.tsv")
        assertTrue(cases.size >= 7)
        check(tokenizer, cases, "BERTurk/chunks")
    }

    @Test
    fun robertaMatchesOnParagraphChunks() {
        val tokenizer = RobertaTokenizer.fromTexts(
            asset("roberta_vocab.json").readText(Charsets.UTF_8),
            asset("roberta_merges.txt").readText(Charsets.UTF_8),
        )
        val cases = loadCases("sample_chunks_en.tsv")
        assertTrue(cases.size >= 4)
        check(tokenizer, cases, "RoBERTa/chunks")
    }
}
