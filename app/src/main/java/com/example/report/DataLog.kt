package com.example.report

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * المرحلة 1 من "ظل المستقل": تسجيل كل (محادثة -> رد المعلم) كسطر JSONL.
 * الرد بيتسجل خام (بعلامات NAME/MEM) عشان الموديل الصغير يتعلمها.
 * مفيش مفاتيح ولا أرقام طويلة بتتسجل.
 */
object DataLog {
    private lateinit var file: File
    private val secret = Regex("(gsk_[A-Za-z0-9]+|AIza[\\w-]+|AQ\\.[\\w-]+|sk-[\\w-]+|\\d{12,})")

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "dataset.jsonl")
    }

    fun path(): File = file

    fun count(): Int = try {
        if (file.exists()) file.useLines { it.count() } else 0
    } catch (_: Throwable) { 0 }

    private fun clean(s: String) = s.replace(secret, "[REDACTED]")

    @Synchronized
    fun log(teacher: String, history: List<ChatMsg>, rawReply: String) {
        try {
            val msgs = JSONArray()
            for (m in history) msgs.put(JSONObject().put("role", m.role).put("content", clean(m.text)))
            msgs.put(JSONObject().put("role", "assistant").put("content", clean(rawReply)))
            val line = JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("teacher", teacher)
                .put("persona", Persona.name())
                .put("memory", JSONArray(Memory.all()))
                .put("messages", msgs)
            file.appendText(line.toString() + "\n", Charsets.UTF_8)
        } catch (e: Throwable) {
            Report.error("في تسجيل البيانات", e)
        }
    }
}
