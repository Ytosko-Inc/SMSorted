package dev.ytosko.smsorted.sorting

enum class SenderType { PHONE, SHORT_CODE, NAME }

/** Three digits or fewer are emergency-style numbers, which must never be treated as a business. */
fun senderType(address: String): SenderType {
    val text = address.trim()
    if (text.any { it.isLetter() } || '@' in text) return SenderType.NAME
    val digits = text.count { it.isDigit() }
    return if (!text.startsWith("+") && digits in 4..6) SenderType.SHORT_CODE else SenderType.PHONE
}

/** India marks business senders: P promotional, S service, T transactional, G government. */
fun indiaSuffix(address: String): Char? =
    Regex("^[A-Z]{2}-[A-Z0-9]{3,}-([PSTG])$").find(address.trim().uppercase())?.groupValues?.get(1)?.single()
