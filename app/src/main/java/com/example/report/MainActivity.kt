package com.example.report

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.speech.SpeechRecognizer
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {
    private lateinit var chatBox: LinearLayout
    private lateinit var chatSv: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button
    private lateinit var micBtn: Button
    private lateinit var speakBtn: Button
    private lateinit var reportTv: TextView
    private lateinit var reportSv: ScrollView
    private lateinit var chatPanel: View
    private lateinit var reportPanel: View
    private lateinit var settingsPanel: View
    private lateinit var memoryPanel: View
    private lateinit var memBox: LinearLayout
    private val history = ArrayList<ChatMsg>()
    private var busy = false
    private var currentId = ""

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Report.init(this)
        Prefs.init(this)
        ChatStore.init(this)
        Memory.init(this)
        Voice.initTts(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(32), dp(8), dp(8))
        }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val content = FrameLayout(this)

        chatPanel = buildChat()
        reportPanel = buildReport()
        settingsPanel = buildSettings()
        memoryPanel = buildMemory()
        content.addView(chatPanel)
        content.addView(reportPanel)
        content.addView(settingsPanel)
        content.addView(memoryPanel)

        fun tab(label: String, panel: View) {
            tabs.addView(Button(this).apply {
                text = label
                setOnClickListener { show(panel) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        tab("شات", chatPanel)
        tab("تقرير", reportPanel)
        tab("ذاكرة", memoryPanel)
        tab("إعدادات", settingsPanel)

        root.addView(tabs)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        Report.onChange = {
            runOnUiThread {
                reportTv.text = Report.text()
                reportSv.post { reportSv.fullScroll(View.FOCUS_DOWN) }
            }
        }
        reportTv.text = Report.text()
        Memory.onChange = { runOnUiThread { refreshMemory() } }
        selfTest()

        val latest = ChatStore.list().firstOrNull()
        if (latest != null) openChat(latest.id) else newChat()

        val hasKey = Router.providers.any { it.isReady() }
        show(if (hasKey) chatPanel else settingsPanel)
    }

    override fun onDestroy() {
        Voice.shutdown()
        super.onDestroy()
    }

    private fun setMic(on: Boolean) {
        micBtn.text = if (on) "⏹" else "🎤"
    }

    private fun onMic() {
        if (Voice.listening) {
            Voice.cancel()
            setMic(false)
            return
        }
        if (Voice.isSpeaking()) Voice.stopSpeaking()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            return
        }
        startVoice()
    }

    private fun startVoice() {
        setMic(true)
        Voice.startListening(
            this,
            { t -> input.setText(t) },
            { t ->
                input.setText(t)
                send()
            },
            { setMic(false) }
        )
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            Report.step("صلاحية الميكروفون: " + if (ok) "اتمنحت" else "اترفضت")
            if (ok) startVoice()
        }
    }

    private fun show(p: View) {
        for (v in listOf(chatPanel, reportPanel, settingsPanel, memoryPanel)) {
            v.visibility = if (v === p) View.VISIBLE else View.GONE
        }
    }

    // ---------------- الشات ----------------
    private fun buildChat(): View {
        val p = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(Button(this).apply {
            text = "محادثة جديدة"
            setOnClickListener { if (!busy) newChat() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(Button(this).apply {
            text = "المحادثات"
            setOnClickListener { showChats() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        p.addView(top)
        chatBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        chatSv = ScrollView(this).apply { addView(chatBox) }
        p.addView(chatSv, LinearLayout.LayoutParams(-1, 0, 1f))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        input = EditText(this).apply {
            hint = "اكتب رسالتك..."
            maxLines = 5
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        sendBtn = Button(this).apply {
            text = "إرسال"
            setOnClickListener { send() }
        }
        micBtn = Button(this).apply {
            text = "🎤"
            setOnClickListener { onMic() }
        }
        speakBtn = Button(this).apply {
            text = if (Prefs.get("speak_replies", "1") == "1") "🔊" else "🔇"
            setOnClickListener {
                val on = Prefs.get("speak_replies", "1") != "1"
                Prefs.set("speak_replies", if (on) "1" else "0")
                text = if (on) "🔊" else "🔇"
                if (!on) Voice.stopSpeaking()
                Report.step("نطق الردود: " + if (on) "شغال" else "مقفول")
            }
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(micBtn)
        row.addView(speakBtn)
        row.addView(sendBtn)
        p.addView(row)
        return p
    }

    private fun addMsg(caption: String, body: String, user: Boolean) {
        val cap = TextView(this).apply {
            text = caption
            textSize = 11f
            setTextColor(0xFF777777.toInt())
        }
        val tv = TextView(this).apply {
            text = body
            textSize = 15f
            setTextIsSelectable(true)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(if (user) 0xFFE3F2FD.toInt() else 0xFFF1F1F1.toInt())
        }
        val lp = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(2), 0, dp(6)) }
        chatBox.addView(cap)
        chatBox.addView(tv, lp)
        chatSv.post { chatSv.fullScroll(View.FOCUS_DOWN) }
    }

    private fun renderAll() {
        chatBox.removeAllViews()
        for (m in history) {
            addMsg(if (m.role == "user") "أنت" else "${Persona.name()} · ${m.who.ifBlank { "AI" }}", m.text, m.role == "user")
        }
    }

    private fun newChat() {
        currentId = ChatStore.newId()
        history.clear()
        renderAll()
        Report.step("محادثة جديدة")
    }

    private fun openChat(id: String) {
        currentId = id
        history.clear()
        history.addAll(ChatStore.load(id))
        renderAll()
        Report.step("فتحت محادثة فيها ${history.size} رسالة")
    }

    private fun showChats() {
        val list = ChatStore.list()
        if (list.isEmpty()) {
            Toast.makeText(this, "مفيش محادثات محفوظة", Toast.LENGTH_SHORT).show()
            return
        }
        val titles = list.map { it.title }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("المحادثات")
            .setItems(titles) { _, i -> if (!busy) openChat(list[i].id) }
            .setNeutralButton("حذف الحالية") { _, _ ->
                if (!busy) {
                    ChatStore.delete(currentId)
                    newChat()
                }
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun send() {
        if (busy) return
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        busy = true
        sendBtn.isEnabled = false
        addMsg("أنت", t, true)
        history.add(ChatMsg("user", t))
        val snapshot = history.takeLast(20).dropWhile { it.role != "user" }
        Voice.stopSpeaking()
        Report.step("رسالة المستخدم: ${t.take(80)}")
        val memBefore = Memory.all().size
        Thread {
            try {
                val res = Router.send(snapshot)
                history.add(ChatMsg("assistant", res.second, res.first))
                ChatStore.save(currentId, history)
                runOnUiThread {
                    addMsg("${Persona.name()} · ${res.first}", res.second, false)
                    if (Memory.all().size > memBefore) Toast.makeText(this, "اتحفظ في الذاكرة", Toast.LENGTH_SHORT).show()
                    if (Prefs.get("speak_replies", "1") == "1") Voice.speak(res.second)
                }
            } catch (e: Throwable) {
                Report.error("في الشات", e)
                if (history.isNotEmpty()) history.removeAt(history.size - 1)
                runOnUiThread { addMsg("خطأ", e.message ?: "فشل", false) }
            } finally {
                runOnUiThread {
                    busy = false
                    sendBtn.isEnabled = true
                }
            }
        }.start()
    }

    // ---------------- التقرير ----------------
    private fun buildReport(): View {
        val p = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun btn(label: String, action: () -> Unit) {
            row.addView(Button(this).apply {
                text = label
                setOnClickListener { action() }
            })
        }
        btn("نسخ") { copyReport() }
        btn("حفظ") { saveReport() }
        btn("فحص ذاتي") { selfTest() }
        btn("اختبار خطأ") { errorTest() }
        btn("مسح") { Report.clear() }
        p.addView(HorizontalScrollView(this).apply { addView(row) })

        reportTv = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextIsSelectable(true)
            textDirection = View.TEXT_DIRECTION_LTR
        }
        reportSv = ScrollView(this).apply { addView(reportTv) }
        p.addView(reportSv, LinearLayout.LayoutParams(-1, 0, 1f))
        return p
    }

    private fun copyReport() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("report", Report.text()))
        Toast.makeText(this, "اتنسخ", Toast.LENGTH_SHORT).show()
    }

    private fun saveReport() {
        try {
            val dir = getExternalFilesDir(null) ?: filesDir
            val f = File(dir, "report_${System.currentTimeMillis()}.txt")
            f.writeText(Report.text())
            Report.step("اتحفظ في ${f.absolutePath}")
            Toast.makeText(this, "اتحفظ", Toast.LENGTH_SHORT).show()
        } catch (e: Throwable) {
            Report.error("في الحفظ", e)
        }
    }

    private fun errorTest() {
        try {
            Report.traced("اختبار_خطأ") {
                val x: String? = null
                x!!.length
            }
        } catch (_: Throwable) {
            // الخطأ اتسجل بالفعل في التقرير
        }
    }

    private fun selfTest() {
        Report.step("=== فحص ذاتي ===")
        Report.traced("إصدار_أندرويد") { android.os.Build.VERSION.SDK_INT }
        Report.traced("ذاكرة_الجهاز_المتاحة_MB") {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            mi.availMem / 1048576
        }
        Report.traced("كتابة_ملف") {
            val f = File(filesDir, "test.tmp"); f.writeText("ok"); val ok = f.readText() == "ok"; f.delete(); ok
        }
        Report.traced("فيه_شبكة") {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }
        Report.traced("تعرّف_كلام_متاح") { SpeechRecognizer.isRecognitionAvailable(this) }
        Report.traced("صلاحية_ميكروفون") { checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }
        for ((label, k) in listOf("ZilServer" to "zil_key", "Gemini" to "gemini_key", "Groq" to "groq_key")) {
            Report.traced("شكل_مفتاح_$label") {
                val v = Prefs.get(k)
                if (v.isBlank()) "فاضي" else "أول4=${v.take(4)} الطول=${v.length} فيه_مسافة=${v.any { it.isWhitespace() }}"
            }
        }
        Thread {
            try {
                Report.traced("طلب_إنترنت", "generate_204") {
                    val c = URL("https://www.google.com/generate_204").openConnection() as HttpURLConnection
                    c.connectTimeout = 8000; c.readTimeout = 8000
                    val code = c.responseCode
                    c.disconnect()
                    "HTTP $code"
                }
            } catch (_: Throwable) {
            }
        }.start()
    }

    // ---------------- الذاكرة ----------------
    private fun buildMemory(): View {
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val addRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val et = EditText(this).apply {
            hint = "أضف معلومة يفتكرها..."
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }
        addRow.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
        addRow.addView(Button(this).apply {
            text = "إضافة"
            setOnClickListener {
                val t = et.text.toString().trim()
                if (t.isNotEmpty()) {
                    Memory.add(t)
                    et.setText("")
                }
            }
        })
        p.addView(addRow)
        p.addView(Button(this).apply {
            text = "مسح كل الذاكرة"
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setMessage("تمسح الذاكرة كلها؟")
                    .setPositiveButton("مسح") { _, _ -> Memory.clear() }
                    .setNegativeButton("لأ", null)
                    .show()
            }
        })
        memBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        p.addView(ScrollView(this).apply { addView(memBox) }, LinearLayout.LayoutParams(-1, 0, 1f))
        refreshMemory()
        return p
    }

    private fun refreshMemory() {
        memBox.removeAllViews()
        val facts = Memory.all()
        if (facts.isEmpty()) {
            memBox.addView(TextView(this).apply {
                text = "الذاكرة فاضية. لما تقول لظل معلومة عنك أو تصحّح له حاجة، هيحفظها هنا. ومتقولش له كلمات سر أو مفاتيح."
                textSize = 13f
                setPadding(dp(4), dp(8), dp(4), dp(8))
            })
        }
        for ((i, f) in facts.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(this).apply {
                text = "• $f"
                textSize = 14f
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                setTextIsSelectable(true)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Button(this).apply {
                text = "حذف"
                setOnClickListener { Memory.removeAt(i) }
            })
            memBox.addView(row)
        }
    }

    // ---------------- الإعدادات ----------------
    private fun buildSettings(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val fields = LinkedHashMap<String, EditText>()

        fun addField(label: String, key: String, secret: Boolean, def: String = "") {
            box.addView(TextView(this).apply {
                text = label
                textSize = 13f
            })
            val e = EditText(this).apply {
                if (secret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                setSingleLine(true)
                textDirection = View.TEXT_DIRECTION_LTR
                setText(Prefs.get(key, def))
            }
            box.addView(e)
            fields[key] = e
        }

        addField("رابط سيرفر ظل (https://.../v1) - اختياري", "zil_url", false)
        addField("موديل سيرفر ظل", "zil_model", false, "zil")
        addField("مفتاح سيرفر ظل (لو فيه)", "zil_key", true)
        addField("مفتاح Gemini (من aistudio.google.com/apikey)", "gemini_key", true)
        addField("موديل Gemini", "gemini_model", false, "gemini-2.5-flash")
        addField("مفتاح Groq (من console.groq.com/keys)", "groq_key", true)
        addField("موديل Groq", "groq_model", false, "llama-3.3-70b-versatile")
        addField("اسم المساعد (لو فاضي يبقى ظل)", "assistant_name", false)

        box.addView(Button(this).apply {
            text = "حفظ"
            setOnClickListener {
                for ((k, e) in fields) {
                    var v = e.text.toString().trim()
                    if (k == "groq_key") {
                        val m = Regex("gsk_[A-Za-z0-9]+").find(v)
                        if (m != null) {
                            v = m.value
                            e.setText(v)
                        } else if (v.isNotEmpty()) {
                            Report.step("⚠ مفتاح Groq لازم يبدأ بـ gsk_ والمدخل ده مش كده")
                        }
                    }
                    if (k.endsWith("_key")) v = v.filter { !it.isWhitespace() }
                    Prefs.set(k, v)
                }
                Router.resetCooldowns()
                val names = Router.providers.joinToString(", ") { "${it.name}=${if (it.isReady()) "جاهز" else "ناقص"}" }
                Report.step("اتحفظت الإعدادات: $names")
                Toast.makeText(this@MainActivity, "اتحفظ", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(TextView(this).apply {
            text = "المفاتيح بتتخزن على الموبايل بس، ومبتتكتبش في التقرير ولا في الكود."
            textSize = 12f
        })
        return ScrollView(this).apply { addView(box) }
    }
}
