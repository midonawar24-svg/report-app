package com.example.report

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ChatMsg(val role: String, val text: String) // role: "user" أو "assistant"

interface Provider {
    val name: String
    fun isReady(): Boolean
    fun chat(history: List<ChatMsg>): String
}

object Http {
    fun post(url: String, headers: Map<String, String>, body: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15000
            c.readTimeout = 60000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("User-Agent", "report-app/1.0")
            for ((k, v) in headers) c.setRequestProperty(k, v)
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Pair(code, text)
        } finally {
            c.disconnect()
        }
    }
}

class GeminiProvider : Provider {
    override val name = "Gemini"
    override fun isReady() = Prefs.get("gemini_key").isNotBlank()

    override fun chat(history: List<ChatMsg>): String {
        val model = Prefs.get("gemini_model").ifBlank { "gemini-2.5-flash" }
        val contents = JSONArray()
        for (m in history) {
            contents.put(
                JSONObject()
                    .put("role", if (m.role == "user") "user" else "model")
                    .put("parts", JSONArray().put(JSONObject().put("text", m.text)))
            )
        }
        val body = JSONObject().put("contents", contents).toString()
        val res = Http.post(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            mapOf("x-goog-api-key" to Prefs.get("gemini_key")),
            body
        )
        if (res.first !in 200..299) throw Exception("Gemini HTTP ${res.first}: ${res.second.take(800)}")
        return JSONObject(res.second)
            .getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
            .getJSONObject(0).getString("text")
    }
}

class GroqProvider : Provider {
    override val name = "Groq"
    override fun isReady() = Prefs.get("groq_key").isNotBlank()

    override fun chat(history: List<ChatMsg>): String {
        val model = Prefs.get("groq_model").ifBlank { "llama-3.3-70b-versatile" }
        val msgs = JSONArray()
        for (m in history) {
            msgs.put(JSONObject().put("role", m.role).put("content", m.text))
        }
        val body = JSONObject().put("model", model).put("messages", msgs).toString()
        val res = Http.post(
            "https://api.groq.com/openai/v1/chat/completions",
            mapOf("Authorization" to "Bearer " + Prefs.get("groq_key")),
            body
        )
        if (res.first !in 200..299) throw Exception("Groq HTTP ${res.first}: ${res.second.take(800)}")
        return JSONObject(res.second)
            .getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
    }
}

/** بيجرب المزودات بالترتيب، ولو واحد فشل (حد مجاني، مفتاح غلط، نت) بيروح للي بعده. */
object Router {
    val providers: List<Provider> = listOf(GeminiProvider(), GroqProvider())

    fun send(history: List<ChatMsg>): Pair<String, String> {
        var anyReady = false
        for (p in providers) {
            if (!p.isReady()) {
                Report.step("تخطي ${p.name}: مفيش مفتاح")
                continue
            }
            anyReady = true
            try {
                val reply = Report.traced("مزود_${p.name}", "${history.size} رسالة") { p.chat(history) }
                return Pair(p.name, reply)
            } catch (e: Throwable) {
                Report.step("⚠ ${p.name} فشل، بجرب اللي بعده")
            }
        }
        throw Exception(if (anyReady) "كل المزودات فشلت. راجع صفحة التقرير" else "مفيش مفتاح. حطه من صفحة الإعدادات")
    }
}
