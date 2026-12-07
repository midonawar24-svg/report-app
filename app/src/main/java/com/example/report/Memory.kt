package com.example.report

import android.content.Context
import org.json.JSONArray
import java.io.File

/** ذاكرة ظل: معلومات قصيرة عن المستخدم بتتحفظ على الموبايل وبتتبعت للموديل مع كل رسالة. */
object Memory {
    private lateinit var file: File
    private val facts = ArrayList<String>()
    var onChange: (() -> Unit)? = null

    private val memTag = Regex("\\[\\[MEM:(.+?)\\]\\]")
    private val forgetTag = Regex("\\[\\[FORGET:(.+?)\\]\\]")
    private val secret = Regex("(gsk_|AIza|AQ\\.|sk-|\\d{12,})")
    private const val PLACEHOLDER = "المعلومة في جملة قصيرة"

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "memory.json")
        load()
    }

    @Synchronized
    private fun load() {
        facts.clear()
        try {
            if (file.exists()) {
                val a = JSONArray(file.readText(Charsets.UTF_8))
                for (i in 0 until a.length()) facts.add(a.getString(i))
            }
        } catch (e: Throwable) {
            Report.error("في تحميل الذاكرة", e)
        }
    }

    @Synchronized
    private fun persist() {
        try {
            file.writeText(JSONArray(facts).toString(), Charsets.UTF_8)
        } catch (e: Throwable) {
            Report.error("في حفظ الذاكرة", e)
        }
    }

    @Synchronized
    fun all(): List<String> = ArrayList(facts)

    fun add(text: String): Boolean {
        val t = text.replace("\n", " ").trim().take(200)
        if (t.length < 3 || t == PLACEHOLDER) return false
        if (secret.containsMatchIn(t)) {
            Report.step("⚠ رفضت أحفظ معلومة شكلها مفتاح أو رقم حساس")
            return false
        }
        var added = false
        synchronized(this) {
            if (!facts.any { it.equals(t, true) }) {
                facts.add(t)
                while (facts.size > 100) facts.removeAt(0)
                persist()
                added = true
            }
        }
        if (added) {
            Report.step("ذاكرة: + $t")
            onChange?.invoke()
        }
        return added
    }

    fun removeAt(i: Int) {
        var removed: String? = null
        synchronized(this) {
            if (i in facts.indices) {
                removed = facts.removeAt(i)
                persist()
            }
        }
        if (removed != null) {
            Report.step("ذاكرة: - $removed")
            onChange?.invoke()
        }
    }

    fun forget(keyword: String) {
        val k = keyword.trim()
        if (k.length < 2) return
        var n = 0
        synchronized(this) {
            val it = facts.iterator()
            while (it.hasNext()) {
                if (it.next().contains(k, true)) {
                    it.remove()
                    n++
                }
            }
            if (n > 0) persist()
        }
        if (n > 0) {
            Report.step("ذاكرة: نسيت $n معلومة فيها '$k'")
            onChange?.invoke()
        }
    }

    fun clear() {
        synchronized(this) {
            facts.clear()
            persist()
        }
        Report.step("ذاكرة: اتمسحت كلها")
        onChange?.invoke()
    }

    /** بيدوّر على علامات الذاكرة في رد الموديل، ينفذها، ويشيلها من الرد. */
    fun extract(reply: String): String {
        for (m in memTag.findAll(reply)) add(m.groupValues[1])
        for (m in forgetTag.findAll(reply)) forget(m.groupValues[1])
        return reply.replace(memTag, "").replace(forgetTag, "").trim()
    }

    fun promptBlock(): String {
        val f = all()
        if (f.isEmpty()) return ""
        return "\n\nمعلومات محفوظة عن المستخدم (استخدمها لما تفيد، وماتذكرهاش من غير سبب):\n" +
            f.joinToString("\n") { "- $it" }
    }
}
