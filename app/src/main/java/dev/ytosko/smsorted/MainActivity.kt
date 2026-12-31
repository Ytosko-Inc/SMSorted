package dev.ytosko.smsorted

import android.Manifest
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.Telephony
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.app.NotificationManagerCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ytosko.smsorted.data.GROUP_SEPARATOR
import dev.ytosko.smsorted.data.MessageRow
import dev.ytosko.smsorted.ui.MainScreen
import dev.ytosko.smsorted.ui.MainViewModel
import dev.ytosko.smsorted.ui.Outside
import dev.ytosko.smsorted.ui.Page
import dev.ytosko.smsorted.ui.SetupActions
import dev.ytosko.smsorted.ui.SetupState
import dev.ytosko.smsorted.ui.SmsTheme
import dev.ytosko.smsorted.ui.WEBSITE
import dev.ytosko.smsorted.ui.WelcomeScreen
import dev.ytosko.smsorted.ui.clearOfSides
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var setup by mutableStateOf(SetupState(isDefault = false, contacts = false, notifications = false, fromGoogleMessages = false))

    // Android gives a new default SMS app its SMS access. Asking again covers phones that do not.
    private val askSms = registerForActivityResult(RequestMultiplePermissions()) { refresh() }
    private val askRole = registerForActivityResult(StartActivityForResult()) {
        refresh()
        if (app.isDefault) askSms.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS))
    }
    private val askOne = registerForActivityResult(RequestPermission()) { granted ->
        refresh()
        app.sync(contactsChanged = true)
        if (!granted) Toast.makeText(this, R.string.permission_later, Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // The bars are see-through by theme. Newer phones ignore anything an app sets here in code.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        refresh()
        if (savedInstanceState == null) follow(intent)
        val outside = Outside(
            makeDefault = ::becomeDefault,
            call = { start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", it, null))) },
            contact = { start(Intent(ContactsContract.Intents.SHOW_OR_CREATE_CONTACT, Uri.fromParts("tel", it, null))) },
            link = { start(Intent(Intent.ACTION_VIEW, Uri.parse(it))) },
            notifications = { start(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) },
            emergency = ::openEmergencyAlerts,
            report = ::report,
        )
        setContent {
            val choices by app.settings.choices.collectAsStateWithLifecycle()
            SmsTheme(choices.look) {
                Crossfade(choices.welcomed, Modifier.clearOfSides(), label = "welcome") { welcomed ->
                    if (welcomed) MainScreen(vm, setup.isDefault, outside)
                    else WelcomeScreen(
                        setup,
                        SetupActions(
                            ::becomeDefault, { askOne.launch(Manifest.permission.READ_CONTACTS) },
                            { if (Build.VERSION.SDK_INT >= 33) askOne.launch(Manifest.permission.POST_NOTIFICATIONS) else outside.notifications() },
                            { app.settings.change { it.copy(welcomed = true) } },
                            { outside.link("$WEBSITE/privacy/") },
                        ),
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        app.sync()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun refresh() {
        val current = Telephony.Sms.getDefaultSmsPackage(this)
        setup = SetupState(
            isDefault = app.isDefault,
            contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED,
            notifications = NotificationManagerCompat.from(this).areNotificationsEnabled(),
            fromGoogleMessages = current == "com.google.android.apps.messaging",
        )
    }

    private fun becomeDefault() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles.isRoleAvailable(RoleManager.ROLE_SMS)) askRole.launch(roles.createRequestRoleIntent(RoleManager.ROLE_SMS))
        else Toast.makeText(this, R.string.no_sms_here, Toast.LENGTH_LONG).show()
    }

    /** Opened from a notification, or from another app that wants to send a text. */
    private fun follow(intent: Intent) {
        val thread = intent.getLongExtra(THREAD, -1)
        when {
            // Other apps may start this screen too, so a conversation opens only with our own key.
            thread >= 0 && intent.getStringExtra(KEY) == app.settings.key -> vm.open(Page.Conversation(thread, intent.getLongExtra(MESSAGE, -1).takeIf { it >= 0 }))
            intent.action == Intent.ACTION_SENDTO || intent.action == Intent.ACTION_VIEW -> {
                val data = intent.data ?: return
                if (data.scheme !in listOf("sms", "smsto", "mms", "mmsto")) return
                val (to, written) = readSmsLink(data)
                val body = intent.getCharSequenceExtra("sms_body")?.toString() ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: written
                vm.open(Page.NewMessage(to, body))
            }
            intent.action == Intent.ACTION_SEND -> vm.open(Page.NewMessage(text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()))
        }
    }

    private fun report(message: MessageRow) {
        val details = getString(
            R.string.report_body, BuildConfig.VERSION_NAME, Locale.getDefault().country,
            dev.ytosko.smsorted.sorting.senderType(message.address).name, message.label?.name ?: "-",
        )
        // The message itself is deliberately left out. The user can add it if they want to.
        start(
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_EMAIL, arrayOf("ytosko@ytosko.dev"))
                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.report_subject)).putExtra(Intent.EXTRA_TEXT, details),
        )
    }

    private fun openEmergencyAlerts() {
        val screens = listOf("com.google.android.cellbroadcastreceiver", "com.android.cellbroadcastreceiver", "com.android.cellbroadcastreceiver.module").map {
            Intent().setClassName(it, "com.android.cellbroadcastreceiver.CellBroadcastSettings")
        }
        for (screen in screens + Intent(Settings.ACTION_WIRELESS_SETTINGS)) {
            try { return startActivity(screen) } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
        }
    }

    private fun start(intent: Intent) {
        try { startActivity(intent) } catch (_: ActivityNotFoundException) { Toast.makeText(this, R.string.no_app_for_this, Toast.LENGTH_LONG).show() }
    }

    companion object {
        const val THREAD = "thread"
        const val MESSAGE = "message"
        const val KEY = "key"
    }
}

/** Who and what an "sms:" link asks for. Split first and decoded once, so "Tom & Jerry" stays whole. */
fun readSmsLink(link: Uri): Pair<String, String> {
    val raw = link.encodedSchemeSpecificPart.orEmpty() + link.encodedFragment?.let { "#$it" }.orEmpty()
    val to = raw.substringBefore('?').split(',', ';').map { Uri.decode(it).trim('/', ' ') }.filter(String::isNotEmpty)
    val body = raw.substringAfter('?', "").split('&').firstOrNull { it.startsWith("body=", ignoreCase = true) }?.substringAfter('=')
    return to.joinToString(GROUP_SEPARATOR) to Uri.decode(body.orEmpty())
}
