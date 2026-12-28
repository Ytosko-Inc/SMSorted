package dev.ytosko.smsorted.data

import android.content.Context
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Look { SYSTEM, LIGHT, DARK }

data class Choices(
    val welcomed: Boolean = false,
    /** When cleanup was turned on, or null while it is off. */
    val cleanupSince: Long? = null,
    val cleanupOffered: Boolean = false,
    val deliveryReports: Boolean = false,
    val hidePreviews: Boolean = false,
    val look: Look = Look.SYSTEM,
    /** Which version of the sorting rules last went over every message. */
    val sortedWith: Int = 0,
)

class Settings(context: Context) {
    private val file = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(
        Choices(
            welcomed = file.getBoolean("welcomed", false),
            cleanupSince = file.getLong("cleanupSince", 0).takeIf { it > 0 },
            cleanupOffered = file.getBoolean("cleanupOffered", false),
            deliveryReports = file.getBoolean("deliveryReports", false),
            hidePreviews = file.getBoolean("hidePreviews", false),
            sortedWith = file.getInt("sortedWith", 0),
            look = Look.entries.firstOrNull { it.name == file.getString("look", null) } ?: Look.SYSTEM,
        ),
    )
    val choices: StateFlow<Choices> = state

    /** Proves that a request to open a conversation came from our own notification. */
    val key: String by lazy { file.getString("key", null) ?: UUID.randomUUID().toString().also { file.edit().putString("key", it).apply() } }

    @Synchronized
    fun change(edit: (Choices) -> Choices) {
        val new = edit(state.value)
        file.edit()
            .putBoolean("welcomed", new.welcomed).putLong("cleanupSince", new.cleanupSince ?: 0)
            .putBoolean("cleanupOffered", new.cleanupOffered).putBoolean("deliveryReports", new.deliveryReports)
            .putBoolean("hidePreviews", new.hidePreviews).putString("look", new.look.name).putInt("sortedWith", new.sortedWith).apply()
        state.value = new
    }
}
