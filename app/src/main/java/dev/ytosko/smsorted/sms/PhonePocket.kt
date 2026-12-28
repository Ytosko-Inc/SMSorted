package dev.ytosko.smsorted.sms

import android.content.Context
import org.json.JSONObject

/** Kept apart from both message stores, because it is for when those do not work. */
class PhonePocket(context: Context) : Pocket {
    private val file = context.getSharedPreferences("unsaved", Context.MODE_PRIVATE)

    override fun put(text: Unsaved) {
        val json = JSONObject().put("address", text.address).put("body", text.body).put("date", text.date).put("sim", text.sim ?: -1)
        file.edit().putString(text.key, json.toString()).commit()
    }

    override fun all(): List<Unsaved> = file.all.mapNotNull { (key, value) ->
        runCatching {
            JSONObject(value as String).run { Unsaved(key, getString("address"), getString("body"), getLong("date"), getInt("sim").takeIf { it >= 0 }) }
        }.getOrNull()
    }.sortedBy { it.date }

    override fun remove(key: String) { file.edit().remove(key).commit() }
}
