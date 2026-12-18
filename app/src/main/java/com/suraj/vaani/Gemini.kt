package com.suraj.vaani

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Minimal Gemini REST client. No extra libraries needed. Call from a background thread only. */
object Gemini {

    data class Turn(val role: String, val text: String) // role: "user" or "model"

    class GeminiException(val code: Int, message: String) : Exception(message)

    fun generate(apiKey: String, model: String, system: String, history: List<Turn>, json: Boolean = true): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")

        val contents = JSONArray()
        for (t in history) {
            contents.put(
                JSONObject()
                    .put("role", t.role)
                    .put("parts", JSONArray().put(JSONObject().put("text", t.text)))
            )
        }
        val config = JSONObject()
            .put("temperature", if (json) 0.5 else 0.2)
            .put("maxOutputTokens", 1024)
        if (json) config.put("responseMimeType", "application/json")

        val body = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))
            )
            .put("contents", contents)
            .put("generationConfig", config)

        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", apiKey)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw GeminiException(code, errorMessage(text, code))

            val parts = JSONObject(text)
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
            val sb = StringBuilder()
            for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text", ""))
            return sb.toString()
        } finally {
            conn.disconnect()
        }
    }

    private fun errorMessage(body: String, code: Int): String = try {
        JSONObject(body).getJSONObject("error").optString("message", "HTTP $code")
    } catch (_: Exception) {
        "HTTP $code"
    }
}
