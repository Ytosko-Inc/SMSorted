package dev.ytosko.smsorted.sorting

/** Stricter than the OTP label, because deleting cannot be undone. When in doubt, keep. */
fun maySafelyDelete(
    m: Incoming,
    label: Label?,
    section: Section,
    userLabelled: Boolean,
    suspicious: Boolean,
    packs: List<LanguagePack>,
): Boolean {
    if (m.savedContact || section != Section.BUSINESS || label != Label.OTP || userLabelled || suspicious) return false
    // A person may be passing on a code they were sent.
    if (senderType(m.address) == SenderType.PHONE) return false
    val text = normalize(m.body)
    return isCertainlyOneTime(text, packs) && !Phrases(packs.flatMap { it.completed }).matches(text)
}
