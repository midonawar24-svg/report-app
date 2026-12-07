package com.example.report

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {
    private lateinit var tv: TextView
    private lateinit var sv: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Report.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 48, 16, 16)
        }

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
        root.addView(HorizontalScrollView(this).apply { addView(row) })

        tv = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextIsSelectable(true)
            textDirection = View.TEXT_DIRECTION_LTR
        }
        sv = ScrollView(this).apply { addView(tv) }
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        Report.onChange = {
            runOnUiThread {
                tv.text = Report.text()
                sv.post { sv.fullScroll(View.FOCUS_DOWN) }
            }
        }
        tv.text = Report.text()
        selfTest()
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
        Report.traced("ذاكرة_حرة_MB") { Runtime.getRuntime().freeMemory() / 1048576 }
        Report.traced("كتابة_ملف") {
            val f = File(filesDir, "test.tmp"); f.writeText("ok"); val ok = f.readText() == "ok"; f.delete(); ok
        }
        Report.traced("فيه_شبكة") {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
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
}
