# SMSorted

An SMS app for Android that sorts your texts by itself. People come first. Codes, bank alerts, bills, deliveries and offers move to their own place.

Everything happens on your phone. SMSorted has no internet permission, no account, no ads and no tracking.

[Website](https://smsorted.ytosko.dev) · [Privacy policy](https://smsorted.ytosko.dev/privacy/) · [Help](https://smsorted.ytosko.dev/support/)

> **Where to get it:** [SMSorted on Google Play](https://play.google.com/store/apps/details?id=dev.ytosko.smsorted). There is no ready-made app to download here, but you can [build it yourself](#build-and-run).

| Welcome | Personal | Business |
|---|---|---|
| <img src="docs/images/welcome.png" width="240" alt="The welcome screen, showing messages being sorted into Personal and Business"> | <img src="docs/images/personal.png" width="240" alt="The Personal list, with conversations from people"> | <img src="docs/images/business.png" width="240" alt="The Business list, with labels such as OTP, Bank and Delivery"> |

| Codes | Conversation | Tablet |
|---|---|---|
| <img src="docs/images/codes.png" width="240" alt="The OTP tab, listing one-time codes with Copy buttons"> | <img src="docs/images/conversation.png" width="240" alt="A conversation with one person"> | <img src="docs/images/tablet.png" width="360" alt="A tablet, with the list on one side and a conversation on the other"> |

## What it does

- Keeps **Personal** and **Business** texts apart, with **All** for everything.
- Labels business texts as **OTP**, **Bank**, **Bill**, **Delivery** or **Promo**.
- Understands texts in English, Bangla, Spanish, French and Hindi.
- Copies a code with one tap, and can delete short-lived codes after 24 hours if you turn that on.
- Lets you correct anything, and can remember your choice for that sender.
- Lets you make your own labels. A label can also work as a folder.
- Warns you when an ordinary number acts like a bank or asks for a code.
- Does the everyday things too: photo and group messages, search, pin, archive, block, drafts, delivery reports, dark mode, a tablet layout, and a password-protected backup of your texts in a file that you keep.

## How to use it

1. Open SMSorted and follow the short welcome. It asks to be your SMS app, which Android requires for receiving texts. Contacts and notifications are optional.
2. Coming from Google Messages? Turn off RCS chats there first, in Settings, then RCS chats.
3. Your existing texts get sorted by themselves. Nothing is moved or lost.
4. Use **Personal**, **Business** and **All** to switch lists. In Business, tap a label such as **Bank** to see only those.
5. Tap **Copy** next to a code to copy it.
6. Is something in the wrong place? Press and hold a text to change its label. To move a whole conversation, use its menu.
7. Press and hold a conversation in the list to pin, label, move or delete it. Swipe it sideways to archive it.
8. Code cleanup, your labels and saved choices, blocked senders, backup and appearance are in **Settings**.

You can switch to another SMS app whenever you like. Your texts stay on your phone.

## How sorting decides

**Personal or Business** is decided for a whole conversation. The first rule that fits wins:

1. You chose a place for it.
2. The sender is a short code or a name, such as `MYBANK`: Business.
3. The sender is a saved contact, or a number you have replied to: Personal. Replies like `STOP` do not count.
4. It is an ordinary number, and all its recent texts read like a business: Business.
5. Anything else: Personal, marked **Unknown**, so a real person is never hidden.

**Labels** are decided for each text by itself, never by the sender alone. That matters because one bank often sends two kinds of text:

| Text from MYBANK | Label |
|---|---|
| Your account was credited $1,200.00. | Bank |
| 482913 is your login code. Do not share it. | OTP |
| Your account was debited $40.00 at Daily Mart. | Bank |

The OTP tab lists only the code. The Bank tab shows the newest bank text, so a code never covers up a payment. Opening MYBANK shows everything in order.

If a text could fit more than one label, the order is OTP, Bank, Bill, Delivery, Promo. If nothing fits clearly, it gets no label. Saved contacts never get these labels automatically.

It works with word lists, not with a trained model. You can read them in [`sorting/src/main/resources/packs`](sorting/src/main/resources/packs).

## Privacy, and how to check it yourself

Android only lets an app use the internet if the app asks for the `INTERNET` permission. SMSorted does not ask, and removes the permission if a library ever tries to add it. You do not have to trust us on that. There are three ways to check:

**Ask the build.** This looks at the final list of permissions for the release app and fails if internet access is in it:

```
./gradlew :app:checkNoInternet
```

It should print `No internet permission: OK`.

**Look inside the app you built.** `aapt2` comes with the Android SDK, in the `build-tools` folder:

```
aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk
```

`android.permission.INTERNET` should not be in the list.

**Look on your phone.** Open the app info page for SMSorted, then Permissions, then the menu, then All permissions. Full network access should not be there. The wording differs a little between phones.

Some things still go through others: a text you send goes through your carrier, a photo message is fetched from your carrier, a link opens in your browser, and a report opens in your own email app. The [privacy policy](https://smsorted.ytosko.dev/privacy/) covers all of this, permission by permission.

## Build and run

You need:

- JDK 17
- the Android SDK with platform 37.1
- a phone or emulator with Android 10 or newer

**With Android Studio**

1. Choose File, then Open, and pick this folder. Use a version of Android Studio that supports the Android Gradle Plugin version in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).
2. Let it finish syncing, and accept its offer to install missing SDK parts.
3. If the build cannot find Java 17, choose a JDK 17 under Settings, Build Tools, Gradle.
4. Pick your phone or emulator and press Run.

**From the command line**

Tell Gradle where the Android SDK is, with the `ANDROID_HOME` environment variable or a `local.properties` file containing `sdk.dir=/path/to/Android/Sdk`. Turn on USB debugging on your phone, connect it, then run:

```
./gradlew :app:installDebug
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

To build without installing, run `./gradlew :app:assembleDebug`. The app is then at `app/build/outputs/apk/debug/app-debug.apk`.

If your phone says a setting is restricted when you make SMSorted your SMS app, open its app info page, tap the menu and choose Allow restricted settings. Some newer phones do this for apps that do not come from a store.

## Run the tests

```
./gradlew :sorting:test :app:testDebugUnitTest :app:checkNoInternet
```

No phone is needed. The sorting tests check invented messages in all five languages. They fail if a single personal message lands in Business, or if anything other than a code could be deleted by cleanup.

GitHub runs the same checks on every push and pull request.

## Make a signed release build

You sign with your own key. An app signed with a different key cannot update an installed copy, so keep your key safe and backed up.

**On Windows, for Google Play:** `powershell -ExecutionPolicy Bypass -File tools\make-upload-file.ps1` makes your key the first time, checks the permissions, builds the bundle and signs it. You type the password yourself.

**With Android Studio:** choose Build, then Generate Signed App Bundle or APK, and follow the steps.

**From the command line:**

1. Make a key, once. Keep it outside this folder.

   ```
   keytool -genkeypair -v -keystore ~/keys/my-release.jks -alias my-key -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Build the release app. It is smaller than the debug one, and not signed yet.

   ```
   ./gradlew :app:checkNoInternet :app:assembleRelease
   ```

3. Align and sign it. `zipalign` and `apksigner` are in the SDK's `build-tools` folder. `apksigner` asks for your password.

   ```
   zipalign -P 16 -f 4 app/build/outputs/apk/release/app-release-unsigned.apk smsorted-aligned.apk
   apksigner sign --ks ~/keys/my-release.jks --out smsorted.apk smsorted-aligned.apk
   apksigner verify --verbose smsorted.apk
   ```

4. Install it with `adb install smsorted.apk`. If a debug build is installed, uninstall that first. This also removes its labels and settings.

**Never commit** any of these:

- keys: `*.jks`, `*.keystore`
- passwords, or a `keystore.properties` file
- `local.properties`
- built apps: `*.apk`, `*.aab`
- real messages, phone numbers, contacts, codes or backup files, including in tests and screenshots

`.gitignore` covers the key files, `local.properties` and built apps. It cannot recognize real messages or backup files, so please look before you commit.

## Project layout

| Folder | What is in it |
|---|---|
| `sorting/` | The sorting engine in plain Kotlin, with no Android code |
| `sorting/src/main/resources/packs/` | Word lists, one file for each language |
| `sorting/src/test/resources/quality/` | Invented test messages, one file for each language |
| `app/src/main/java/.../data/` | Reading the phone's messages, and SMSorted's own database |
| `app/src/main/java/.../sms/` | Sending and receiving |
| `app/src/main/java/.../notify/` | Notifications |
| `app/src/main/java/.../cleanup/` | Deleting old codes |
| `app/src/main/java/.../ui/` | Screens, in Jetpack Compose |
| `website/` | The website, in plain HTML and CSS |
| `docs/` | Pictures and the font licence |

## Report wrong sorting

In the app, press and hold the text and choose **Report wrong sorting**. Your email app opens with a short draft. The message is not included, and nothing is sent until you send it.

You can also [open an issue](https://github.com/Ytosko-Inc/SMSorted/issues/new/choose). Issues are public, so please **never paste a real code, balance, name, number or private message**. Write a made-up text with the same kind of wording instead.

## Add or improve a language

Fluent speakers are very welcome. [CONTRIBUTING.md](CONTRIBUTING.md#add-a-language) explains the word lists step by step.

## Limits

- **No RCS or iMessage.** Android gives other apps no access to them.
- **It must be your default SMS app.** Android only delivers texts to the one you choose.
- **Sorting can be wrong.** It is good at common wording and will miss unusual texts. A scam warning is a hint, not proof, and no warning does not mean a text is safe.
- **Other languages** get simpler sorting, based on the type of sender, your contacts and your replies.
- **Texts are not end-to-end encrypted.** That is how SMS and MMS work everywhere. Your carrier's normal charges apply.
- **Blocked numbers:** Android throws their texts away, so they cannot be recovered after you unblock.
- **Backups hold texts, labels and choices**, but not photo or group messages.
- **Deleted is deleted.** That includes codes removed by cleanup.

## Licence

SMSorted is **not open source**. The code is public so that anyone can read it and check what the app does with their messages. There is no open-source licence, and all rights are reserved by Ytosko Inc.

If you would like to use the code for something else, please ask first at [ytosko@ytosko.dev](mailto:ytosko@ytosko.dev). We are happy to talk.

The Figtree font is made by others and has its own licence, the [SIL Open Font License](docs/Figtree-OFL.txt).

## Contact

Ytosko Inc., [ytosko@ytosko.dev](mailto:ytosko@ytosko.dev). For security problems, please read [SECURITY.md](SECURITY.md) first.
