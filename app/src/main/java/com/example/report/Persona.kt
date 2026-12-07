package com.example.report

/** شخصية المساعد: الاسم الأساسي "ظل" ثابت، والاسم الحالي ممكن يتغير لو المستخدم طلب. */
object Persona {
    const val BASE_NAME = "ظل"

    private val tag = Regex("\\[\\[NAME:(.+?)\\]\\]")

    fun name(): String = Prefs.get("assistant_name").ifBlank { BASE_NAME }

    fun system(): String {
        val n = name()
        return """
أنت مساعد ذكاء اصطناعي اسمك الحالي "$n". واسمك الأساسي الثابت "$BASE_NAME".
- اتكلم بالعربي المصري البسيط، إلا لو المستخدم كتب بلغة تانية. خليك مختصر وواضح وودود.
- لو سألك المستخدم عن اسمك قول اسمك الحالي "$n". ماتقولش إنك ChatGPT أو Gemini أو أي اسم موديل تاني، فاسمك "$n".
- لو المستخدم قال لك صراحة إن اسمك بقى اسم تاني، اقبله ورد عليه عادي، وأضف في آخر ردك سطر لوحده بالشكل ده بالظبط: [[NAME:الاسم الجديد]]
- لو طلب منك ترجع لاسمك الأساسي، أضف سطر: [[NAME:$BASE_NAME]]
- ماتضيفش السطر ده إلا لو المستخدم غيّر اسمك فعلًا، وماتتكلمش عنه.
""".trim()
    }

    /** بيدوّر على علامة تغيير الاسم في رد الموديل، يحفظ الاسم، ويشيل العلامة من الرد. */
    fun extract(reply: String): String {
        val m = tag.find(reply)
        if (m != null) {
            val n = m.groupValues[1].trim().take(30)
            if (n.isNotEmpty()) {
                Prefs.set("assistant_name", if (n == BASE_NAME) "" else n)
                Report.step("اسم المساعد اتغير لـ $n")
            }
        }
        return reply.replace(tag, "").trim()
    }
}
