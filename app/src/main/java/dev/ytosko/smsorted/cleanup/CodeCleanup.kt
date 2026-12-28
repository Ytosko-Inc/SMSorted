package dev.ytosko.smsorted.cleanup

import dev.ytosko.smsorted.data.Organizer

const val CODE_LIFETIME = 24L * 60 * 60 * 1000

class CodeCleanup(private val organizer: Organizer) {
    /** Deletes one-time codes that arrived after cleanup was turned on. Returns how many. */
    suspend fun run(enabledSince: Long?, now: Long): Int {
        if (enabledSince == null) return 0
        return organizer.deleteCodes(organizer.deletableCodes(enabledSince, now - CODE_LIFETIME))
    }

    /** What "clear old codes" would delete. The user sees the count and confirms first. */
    suspend fun oldCodes(now: Long): List<Long> = organizer.deletableCodes(0, now - CODE_LIFETIME)
}
