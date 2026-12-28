package dev.ytosko.smsorted.ui

import android.content.ContentValues
import android.content.Context
import android.provider.BlockedNumberContract
import android.provider.BlockedNumberContract.BlockedNumbers

/** The phone's shared block list. Only the default SMS or phone app may change it. */
class SystemBlockList(private val context: Context) {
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
