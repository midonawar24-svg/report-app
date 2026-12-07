package com.example.report

import android.content.Context
import android.content.SharedPreferences

/** إعدادات ومفاتيح: بتتخزن على الموبايل بس. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    fun get(key: String, def: String = ""): String = sp.getString(key, def) ?: def

    fun set(key: String, value: String) {
        sp.edit().putString(key, value.trim()).apply()
    }
}
