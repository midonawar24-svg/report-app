package com.example.report

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ChatMsg(val role: String, val text: String, val who: String = "") // role: "user" أو "assistant"

interface Provider {
    val name: String
    fun isReady(): Boolean
    fun chat(history: List<ChatMsg>): String
}

object Http {
    fun get(url: String, headers: Map<String, String>): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "GET"
            c.connectTimeout = 15000
            c.readTimeout = 30000
            c.setRequestProperty("User-Agent", "report-app/1.0")
            for ((k, v) in headers) c.setRequestProperty(k, v)
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return Pair(code, text)
        } finally {
            c.disconnect()
        }
    }

    fun post(url: String, headers: Map<String, String>, body: String, readTimeoutMs: Int = 60000): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15000
            c.readTimeout = readTimeoutMs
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
        val body = JSONObject()
            .put("contents", contents)
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", Persona.system()))))
            .toString()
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

/** سيرفر ظل الخاص: أي سيرفر بصيغة OpenAI (vLLM / llama.cpp / Ollama / Modal). بيتجرب الأول. */
class ZilServerProvider : Provider {
    override val name = "ZilServer"
    override fun isReady() = Prefs.get("zil_url").isNotBlank()

    private fun endpoint(): String {
        val base = Prefs.get("zil_url").trimEnd('/')
        return if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
    }

    override fun chat(history: List<ChatMsg>): String {
        val model = Prefs.get("zil_model").ifBlank { "zil" }
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", Persona.system()))
        for (m in history) msgs.put(JSONObject().put("role", m.role).put("content", m.text))
        val body = JSONObject()
            .put("model", model)
            .put("messages", msgs)
            .put("temperature", 0.4)
            .put("max_tokens", 1024)
            .toString()
        val headers = HashMap<String, String>()
        val key = Prefs.get("zil_key")
        if (key.isNotBlank()) headers["Authorization"] = "Bearer $key"
        // مهلة أطول لأن السيرفر المجاني ممكن يصحى من النوم (cold start)
        val res = Http.post(endpoint(), headers, body, 120000)
        if (res.first !in 200..299) throw Exception("ZilServer HTTP ${res.first}: ${res.second.take(800)}")
        return JSONObject(res.second)
            .getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
    }
}

class ModelNotFound(msg: String) : Exception(msg)

class GroqProvider : Provider {
    override val name = "Groq"
    override fun isReady() = Prefs.get("groq_key").isNotBlank()

    private fun call(model: String, history: List<ChatMsg>): String {
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", Persona.system()))
        for (m in history) {
            msgs.put(JSONObject().put("role", m.role).put("content", m.text))
        }
        val body = JSONObject().put("model", model).put("messages", msgs).toString()
        val res = Http.post(
            "https://api.groq.com/openai/v1/chat/completions",
            mapOf("Authorization" to "Bearer " + Prefs.get("groq_key")),
            body
        )
        if (res.first == 404 && res.second.contains("model_not_found")) {
            throw ModelNotFound("Groq HTTP 404: ${res.second.take(300)}")
        }
        if (res.first !in 200..299) throw Exception("Groq HTTP ${res.first}: ${res.second.take(800)}")
        return JSONObject(res.second)
            .getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
    }

    /** لو الموديل المحفوظ مش موجود، بنسأل Groq إيه المتاح ونختار واحد مناسب ونحفظه. */
    private fun pickModel(): String {
        val res = Http.get(
            "https://api.groq.com/openai/v1/models",
            mapOf("Authorization" to "Bearer " + Prefs.get("groq_key"))
        )
        if (res.first !in 200..299) throw Exception("Groq models HTTP ${res.first}: ${res.second.take(300)}")
        val arr = JSONObject(res.second).getJSONArray("data")
        val ids = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optBoolean("active", true)) ids.add(o.getString("id"))
        }
        Report.step("موديلات Groq المتاحة: " + ids.joinToString(", "))
        val bad = listOf("whisper", "guard", "tts", "orpheus", "embed", "playai", "safeguard", "compound")
        val ok = ids.filter { id -> bad.none { id.contains(it, true) } }
        return ok.firstOrNull { it.contains("llama", true) && it.contains("instant", true) }
            ?: ok.firstOrNull { it.contains("llama", true) }
            ?: ok.firstOrNull()
            ?: throw Exception("مفيش موديلات متاحة في حساب Groq")
    }

    override fun chat(history: List<ChatMsg>): String {
        val model = Prefs.get("groq_model").ifBlank { "llama-3.3-70b-versatile" }
        try {
            return call(model, history)
        } catch (e: ModelNotFound) {
            Report.step("⚠ موديل Groq '$model' مش موجود، بدوّر على موديل متاح")
            val m = pickModel()
            Prefs.set("groq_model", m)
            Report.step("اخترت موديل Groq: $m")
            return call(m, history)
        }
    }
}

/** بيجرب المزودات بالترتيب. اللي فشل قريب بيتأجل لآخر الطابور فمش بيتكرر الخطأ في كل رسالة. */
object Router {
    val providers: List<Provider> = listOf(ZilServerProvider(), GeminiProvider(), GroqProvider())

    private fun coolUntil(p: Provider): Long = Prefs.get("cool_" + p.name).toLongOrNull() ?: 0L

    fun resetCooldowns() {
        for (p in providers) Prefs.set("cool_" + p.name, "0")
    }

    fun send(history: List<ChatMsg>): Pair<String, String> {
        val ready = providers.filter { it.isReady() }
        if (ready.isEmpty()) throw Exception("مفيش مفتاح. حطه من صفحة الإعدادات")
        val now = System.currentTimeMillis()
        val parts = ready.partition { coolUntil(it) > now }
        val cooling = parts.first
        val fresh = parts.second
        for (p in fresh + cooling) {
            if (p in cooling) Report.step("⏳ ${p.name} فشل قريب، بجربه في الآخر")
            try {
                val reply = Report.traced("مزود_${p.name}", "${history.size} رسالة") { p.chat(history) }
                Prefs.set("cool_" + p.name, "0")
                return Pair(p.name, Persona.extract(reply))
            } catch (e: Throwable) {
                val msg = e.message ?: ""
                val mins = when {
                    msg.contains("HTTP 401") || msg.contains("HTTP 403") || msg.contains("HTTP 404") -> 30.0
                    msg.contains("HTTP 429") -> 2.0
                    else -> 0.5
                }
                Prefs.set("cool_" + p.name, (System.currentTimeMillis() + (mins * 60000).toLong()).toString())
                Report.step("⚠ ${p.name} فشل، هأجّله ${mins} دقيقة وأجرب اللي بعده")
            }
        }
        throw Exception("كل المزودات فشلت. راجع صفحة التقرير")
    }
}
