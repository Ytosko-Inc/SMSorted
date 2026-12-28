package dev.ytosko.smsorted.ui

import android.content.ContentValues
import android.content.Context
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers

/** The phone's shared block list. Only the default SMS or phone app may change it. */
class SystemBlockList(private val context: Context) {
    /** True only when the phone keeps a block list and this number is not on it. In doubt, a blocked number stays blocked. */
    fun unblocked(number: String): Boolean = runCatching {
        BlockedNumberContract.canCurrentUserBlockNumbers(context) && !BlockedNumberContract.isBlocked(context, number)
    }.getOrDefault(false)

    fun set(number: String, blocked: Boolean) {
        runCatching {
            if (!BlockedNumberContract.canCurrentUserBlockNumbers(context)) return
            if (blocked) {
                context.contentResolver.insert(BlockedNumbers.CONTENT_URI, ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) })
            } else {
                BlockedNumberContract.unblock(context, number)
            }
        }
    }
}
