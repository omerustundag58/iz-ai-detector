package com.omer.izdetector.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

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

class ApiException(message: String) : Exception(message)

object DetectorApi {
    suspend fun analyze(baseUrl: String, text: String): AnalyzeResponse = withContext(Dispatchers.IO) {
        val root = baseUrl.trim().trimEnd('/')
        if (!root.startsWith("http://") && !root.startsWith("https://")) {
            throw ApiException("API adresi http:// veya https:// ile başlamalı.")
        }

        val url = URL("$root/api/analyze")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 120_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
        }

        try {
            val payload = JSONObject().put("text", text).toString().toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(payload.size)
            connection.outputStream.use { it.write(payload) }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                throw ApiException(readDetail(code, body))
            }
            if (body.isBlank()) {
                throw ApiException("ML servisi boş yanıt döndürdü.")
            }

            parseResponse(JSONObject(body))
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException(
                "ML servisine ulaşılamadı. Bilgisayarda ./run.sh çalışıyor mu?\nAPI: $root",
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun parseResponse(json: JSONObject): AnalyzeResponse {
        val signalsJson = json.optJSONObject("signals") ?: JSONObject()
        val sentenceArray = json.optJSONArray("sentences") ?: JSONArray()
        val sentences = buildList {
            for (i in 0 until sentenceArray.length()) {
                val item = sentenceArray.optJSONObject(i) ?: continue
                add(
                    Sentence(
                        text = item.optString("text"),
                        score = item.optDouble("score", 0.0),
                        words = item.optInt("words", 0),
                        paragraph = item.optInt("paragraph", 0),
                    ),
                )
            }
        }

        return AnalyzeResponse(
            band = json.optString("band", "uncertain"),
            score = json.optDouble("score", 0.0).coerceIn(0.0, 1.0),
            sentences = sentences,
            signals = Signals(
                burstiness = signalsJson.optDouble("burstiness", 0.0),
                suffixMonotony = signalsJson.optDouble("suffix_monotony", 0.0),
                transitionDensity = signalsJson.optDouble("transition_density", 0.0),
            ),
            model = json.optString("model", "Model"),
            modelId = json.optString("model_id", ""),
            language = json.optString("language", "--"),
            wordCount = json.optInt("word_count", 0),
            elapsedMs = json.optInt("elapsed_ms", 0),
            disclaimer = json.optString("disclaimer", ""),
        )
    }

    private fun readDetail(code: Int, body: String): String {
        val parsed = runCatching { JSONObject(body) }.getOrNull()
        val detail = parsed?.opt("detail")
        val message = when (detail) {
            is String -> detail
            is JSONArray -> buildList {
                for (i in 0 until detail.length()) {
                    val item = detail.optJSONObject(i)
                    add(item?.optString("msg") ?: detail.optString(i))
                }
            }.filter { it.isNotBlank() }.joinToString(" ")

            else -> ""
        }
        return message.ifBlank {
            if (code == 413) "Metin çok uzun; sunucu isteği reddetti."
            else "Analiz başarısız (HTTP $code)."
        }
    }
}
