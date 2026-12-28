package dev.ytosko.smsorted

import android.Manifest
import android.app.Application
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.provider.ContactsContract
import androidx.room.Room
import dev.ytosko.smsorted.cleanup.CleanupJob
import dev.ytosko.smsorted.data.AndroidContacts
import dev.ytosko.smsorted.data.AndroidMessageStore
import dev.ytosko.smsorted.data.AppDatabase
import dev.ytosko.smsorted.data.BackupWork
import dev.ytosko.smsorted.data.Organizer
import dev.ytosko.smsorted.data.Settings
import dev.ytosko.smsorted.notify.AndroidNotifier
import dev.ytosko.smsorted.sms.AndroidSmsGateway
import dev.ytosko.smsorted.sms.IncomingHandler
import dev.ytosko.smsorted.sms.OutgoingTexts
import dev.ytosko.smsorted.sms.PhonePocket
import dev.ytosko.smsorted.ui.SystemBlockList
import dev.ytosko.smsorted.sms.mms.AndroidMmsGateway
import dev.ytosko.smsorted.sms.mms.IncomingMms
import dev.ytosko.smsorted.sms.mms.MmsGateway
import dev.ytosko.smsorted.sms.mms.MmsStore
import dev.ytosko.smsorted.sms.mms.OutgoingMms
import dev.ytosko.smsorted.sms.mms.ownNumbers
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Raise this when the sorting rules change, so everyone's messages are sorted again once. */
private const val RULES = 1

/** How far the first sorting has come, or null when nothing is running. */
data class SortingProgress(val done: Int, val total: Int)

class SmsortedApp : Application() {
    /** A full or failing phone must not close the app. What went wrong is noted for the developer log only, without any message text. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.e("SMSorted", "Work failed: ${e.javaClass.simpleName}") })
    val settings by lazy { Settings(this) }
    val database by lazy { Room.databaseBuilder(this, AppDatabase::class.java, "smsorted.db").build() }
    val contacts by lazy { AndroidContacts(this) }
    private val mmsStore by lazy { MmsStore(this, { ownNumbers(this, it) }) }
    private val store by lazy { AndroidMessageStore(this, mmsStore) }
    val organizer by lazy { Organizer(store, database, contacts) }
    val notifier by lazy { AndroidNotifier(this) }
    val incoming by lazy { IncomingHandler(store, organizer, notifier, PhonePocket(this), SystemBlockList(this)::unblocked) }
    val mmsGateway: MmsGateway by lazy { AndroidMmsGateway(this) }
    val incomingMms by lazy { IncomingMms(this, mmsStore, organizer, contacts, notifier, mmsGateway) { outgoing.delivered(it) } }
    val outgoing by lazy {
        val reports = { settings.choices.value.deliveryReports }
        OutgoingTexts(store, organizer, AndroidSmsGateway(this, reports), OutgoingMms(mmsStore, organizer, mmsGateway, reports), System::currentTimeMillis)
    }
    val backup by lazy { BackupWork(this, store) }
    val progress = MutableStateFlow<SortingProgress?>(null)

    val isDefault: Boolean get() = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_SMS)
    private val canRead get() = checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    private var sync: Job? = null
    private var watching = false
    private var again: (() -> Unit)? = null
    private var checkedContacts = false

    /** Brings our copy in step with the phone's messages. Safe to call often. */
    @Synchronized
    fun sync(contactsChanged: Boolean = false, everything: Boolean = false) {
        if (!isDefault || !canRead) return
        watchContacts()
        if (contactsChanged) contacts.clear()
        if (sync?.isActive == true) {
            // Asked for something this round will not do, so it follows right after.
            if (contactsChanged || everything) again = { sync(contactsChanged, everything) }
            return
        }
        CleanupJob.update(this, settings.choices.value.cleanupSince != null)
        sync = scope.launch {
            try {
                incoming.rescue()
                if (everything || settings.choices.value.sortedWith != RULES) {
                    organizer.indexAll { done, total -> progress.value = SortingProgress(done, total) }
                    settings.change { it.copy(sortedWith = RULES) }
                } else {
                    organizer.indexChanges()
                }
                organizer.failStuck(System.currentTimeMillis())
                // Contacts may have changed while the app was not running.
                if (contactsChanged || !checkedContacts) { organizer.refreshContacts(); checkedContacts = true }
            } finally {
                progress.value = null
            }
        }.also { it.invokeOnCompletion { next() } }
    }

    @Synchronized
    private fun next() { again?.let { again = null; Handler(Looper.getMainLooper()).post(it) } }

    private fun watchContacts() {
        if (watching || checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return
        watching = true
        contacts.clear()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = sync(contactsChanged = true)
        }
        contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, observer)
    }
}

val Context.app: SmsortedApp get() = applicationContext as SmsortedApp
