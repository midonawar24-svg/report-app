package com.example.report

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** حفظ المحادثات: كل محادثة ملف JSON في مجلد التطبيق الخاص. */
object ChatStore {
    class Meta(val id: String, val title: String, val updated: Long)

    private lateinit var dir: File

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "chats")
        dir.mkdirs()
    }

    fun newId(): String = System.currentTimeMillis().toString()

    fun list(): List<Meta> {
        val out = ArrayList<Meta>()
        for (f in dir.listFiles() ?: emptyArray()) {
            if (!f.name.endsWith(".json")) continue
            try {
                val o = JSONObject(f.readText(Charsets.UTF_8))
                out.add(Meta(f.name.removeSuffix(".json"), o.optString("title", "محادثة"), o.optLong("updated", 0L)))
            } catch (e: Throwable) {
                Report.error("في قراءة ${f.name}", e)
            }
        }
        return out.sortedByDescending { it.updated }
    }

    fun load(id: String): List<ChatMsg> {
        val out = ArrayList<ChatMsg>()
        try {
            val o = JSONObject(File(dir, "$id.json").readText(Charsets.UTF_8))
            val arr = o.getJSONArray("messages")
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                out.add(ChatMsg(m.getString("role"), m.getString("text"), m.optString("who", "")))
            }
        } catch (e: Throwable) {
            Report.error("في تحميل المحادثة $id", e)
        }
        return out
    }

    fun save(id: String, msgs: List<ChatMsg>) {
        try {
            val arr = JSONArray()
            for (m in msgs) arr.put(JSONObject().put("role", m.role).put("text", m.text).put("who", m.who))
            val title = msgs.firstOrNull { it.role == "user" }?.text?.replace("\n", " ")?.take(40) ?: "محادثة"
            val o = JSONObject()
                .put("title", title)
                .put("updated", System.currentTimeMillis())
                .put("messages", arr)
            File(dir, "$id.json").writeText(o.toString(), Charsets.UTF_8)
        } catch (e: Throwable) {
            Report.error("في حفظ المحادثة", e)
        }
    }

    fun delete(id: String) {
        try { File(dir, "$id.json").delete() } catch (_: Throwable) {}
    }
}
