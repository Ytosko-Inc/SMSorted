package dev.ytosko.smsorted.sorting

enum class Label { OTP, BANK, BILL, DELIVERY, PROMO }

data class Incoming(val address: String, val body: String, val savedContact: Boolean)

/** Decides what a single message is. It never looks at other messages from the same sender. */
class Sorter(packs: List<LanguagePack>) {
    private val otp = OtpFinder(packs)
    private val bank = Phrases(packs.flatMap { it.bank })
    private val bill = Phrases(packs.flatMap { it.bill })
    private val delivery = Phrases(packs.flatMap { it.delivery })
    private val promo = Phrases(packs.flatMap { it.promo })
    private val business = Phrases(packs.flatMap { it.business })
    private val completed = Phrases(packs.flatMap { it.completed })
    private val claims = Phrases(packs.flatMap { it.claims })
    private val urgent = Phrases(packs.flatMap { it.urgent })
    private val notCodes = Phrases(packs.flatMap { it.notOtp })
    private val asksForCode = Phrases(packs.flatMap { it.asksForCode })
    private val refuses = Phrases(packs.flatMap { it.refuses })
    private val person = Phrases(packs.flatMap { it.person })
    private val warnsOfScam = Phrases(packs.flatMap { it.warnsOfScam })
    private val scams = packs.flatMap { it.scams }.map { groups -> groups.map(::Phrases) }
    private val link = Regex("https?://|www\\.|(?<![\\w@])[a-z0-9-]+\\.[a-z]{2,6}/")

    fun label(m: Incoming): Label? {
        if (m.savedContact || suspicious(m)) return null
        val fromPhone = senderType(m.address) == SenderType.PHONE
        if (fromPhone && !readsAsBusiness(m)) return null
        val text = normalize(m.body)
        return when {
            otp.find(text, fromPhone) != null && !completed.matches(text) -> Label.OTP
            indiaSuffix(m.address) == 'P' -> Label.PROMO
            bank.matches(text) -> Label.BANK
            bill.matches(text) -> Label.BILL
            delivery.matches(text) -> Label.DELIVERY
            promo.matches(text) -> Label.PROMO
            else -> null
        }
    }

    fun readsAsBusiness(m: Incoming): Boolean {
        if (suspicious(m)) return false
        val text = normalize(m.body)
        if (senderType(m.address) != SenderType.PHONE) return otp.find(text) != null || business.matches(text)
        return !person.matches(text) && (otp.find(text, fromPhone = true) != null || business.matches(text))
    }

    /** An ordinary, unsaved number that acts like a bank or asks for a code. */
    fun suspicious(m: Incoming): Boolean {
        if (m.savedContact || senderType(m.address) != SenderType.PHONE) return false
        val text = normalize(m.body)
        if (warnsOfScam.matches(text)) return false
        return (asksForCode.matches(refuses.removeFrom(text)) && !notCodes.matches(text)) ||
            (claims.matches(text) && (urgent.matches(text) || link.containsMatchIn(text))) ||
            scams.any { groups -> groups.all { it.matches(text) } }
    }
}
