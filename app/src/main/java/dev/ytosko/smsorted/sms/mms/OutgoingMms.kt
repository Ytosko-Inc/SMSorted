package dev.ytosko.smsorted.sms.mms

import dev.ytosko.smsorted.data.Organizer
import dev.ytosko.smsorted.data.SendStatus
import dev.ytosko.smsorted.data.members

/** Photos, and everything sent to a group. Which one, and what happens after, is up to OutgoingTexts. */
class OutgoingMms(private val store: MmsStore, private val organizer: Organizer, private val gateway: MmsGateway, private val wantsReports: () -> Boolean) {
    suspend fun send(address: String, text: String, photo: Photo?, sim: Int? = null, simByUser: Boolean = false): Long {
        val to = members(address)
        val sms = store.saveOutgoing(to, messageParts(text, photo), deliveryReport = wantsReports() && to.size == 1)
        organizer.index(sms)
        if (sim != null) organizer.useSim(sms.threadId, sim, simByUser)
        dispatch(sms.id, sim)
        return sms.id
    }

    suspend fun dispatch(id: Long, sim: Int? = null) {
        organizer.setStatus(id, SendStatus.SENDING, 1)
        try {
            gateway.send(id, checkNotNull(store.request(id)) { "The message is no longer complete" }.toPdu(), sim ?: organizer.message(id)?.let { organizer.thread(it.threadId) }?.sim)
        } catch (_: Exception) {
            organizer.setStatus(id, SendStatus.FAILED)
        }
    }

    /** The network may accept the connection and still refuse the message, which only its reply tells. */
    fun accepted(id: Long, reply: ByteArray?): Boolean {
        val confirmation = reply?.let(::readPdu) as? SendConfirmation ?: return true
        if (confirmation.ok) confirmation.messageId?.let { store.sentAs(id, it) }
        return confirmation.ok
    }
}

/** The layout part comes first. Old phones need it to know what to show where. */
internal fun messageParts(text: String, photo: Photo?): List<MmsPart> {
    val pieces = listOfNotNull(
        photo?.let { MmsPart(it.type, it.bytes, "photo.${it.type.substringAfter('/').replace("jpeg", "jpg")}", "photo") },
        text.trim().takeIf(String::isNotEmpty)?.let { MmsPart("text/plain", it.toByteArray(), "text.txt", "text", UTF_8) },
    )
    val regions = """<region id="Image" top="0" left="0" height="80%" width="100%" fit="meet"/><region id="Text" top="80%" left="0" height="20%" width="100%" fit="scroll"/>"""
    val body = pieces.joinToString("") { if (it.isText) """<text src="${it.name}" region="Text"/>""" else """<img src="${it.name}" region="Image"/>""" }
    val layout = """<smil><head><layout><root-layout/>$regions</layout></head><body><par dur="8000ms">$body</par></body></smil>"""
    return listOf(MmsPart(SMIL, layout.toByteArray(), "smil.xml", "smil")) + pieces
}
