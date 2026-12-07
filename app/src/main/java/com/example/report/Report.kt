package com.example.report

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** سجل التقرير: كل خطوة + أي خطأ بشكل تراسباك زي بايثون. بيتحفظ فورًا في ملف عشان يعيش بعد الانهيار. */
object Report {
    private val lines = ArrayList<String>()
    private var file: File? = null
    private var depth = 0
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    var previousSession: String = ""
        private set
    var onChange: (() -> Unit)? = null

    fun init(ctx: Context) {
        val f = File(ctx.filesDir, "report.txt")
        file = f
        previousSession = if (f.exists()) f.readText() else ""
        f.writeText("")
        lines.clear()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            error("انهيار في الثريد ${t.name}", e)
            old?.uncaughtException(t, e)
        }
        step("التقرير اشتغل")
    }

    @Synchronized
    fun step(msg: String) {
        add("  ".repeat(depth) + msg)
    }

    @Synchronized
    private fun add(msg: String) {
        val line = "[${fmt.format(Date())}] $msg"
        lines.add(line)
        try { file?.appendText(line + "\n") } catch (_: Throwable) {}
        onChange?.invoke()
    }

    /** بيغلّف أي دالة: يسجل دخولها وخروجها وقيمة الإرجاع والزمن، ولو وقعت يسجل الخطأ. */
    fun <T> traced(name: String, args: String = "", block: () -> T): T {
        step("-> $name($args)")
        synchronized(this) { depth++ }
        val t0 = System.nanoTime()
        try {
            val r = block()
            synchronized(this) { depth-- }
            var s = r.toString().replace("\n", " ")
            if (s.length > 200) s = s.take(200) + "…"
            step("<- $name = $s  (${(System.nanoTime() - t0) / 1_000_000} ms)")
            return r
        } catch (e: Throwable) {
            synchronized(this) { depth-- }
            error("في $name", e)
            throw e
        }
    }

    /** تراسباك بشكل بايثون، بيعرض سطور كودنا بس ويخفي ضجيج نظام أندرويد. */
    fun error(where: String, e: Throwable) {
        val sb = StringBuilder("❌ خطأ $where\nTraceback (most recent call last):\n")
        val mine = e.stackTrace.filter { it.className.startsWith("com.example.report") }
        val frames = if (mine.isNotEmpty()) mine else e.stackTrace.take(8)
        for (el in frames.reversed().take(25)) {
            sb.append("  File \"${el.fileName}\", line ${el.lineNumber}, in ")
            sb.append("${el.className.substringAfterLast('.')}.${el.methodName}\n")
        }
        sb.append("${e.javaClass.simpleName}: ${e.message ?: "(بدون رسالة)"}")
        e.cause?.let { sb.append("\nCaused by: ${it.javaClass.simpleName}: ${it.message}") }
        add(sb.toString())
    }

    @Synchronized
    fun text(): String {
        val sb = StringBuilder()
        if (previousSession.isNotBlank()) {
            sb.append("===== الجلسة السابقة =====\n").append(previousSession).append("\n===== الجلسة الحالية =====\n")
        }
        sb.append(lines.joinToString("\n"))
        return sb.toString()
    }

    @Synchronized
    fun clear() {
        lines.clear()
        previousSession = ""
        try { file?.writeText("") } catch (_: Throwable) {}
        onChange?.invoke()
    }
}
