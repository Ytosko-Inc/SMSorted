# Test results

29 December 2026, version 1.0.0

## Checked by running the app on emulators

| Where | What worked |
|---|---|
| Phone, Android 16 | Setup, receiving, sending, codes, sorting, labels, search, settings, light and dark, attaching a photo, saving a backup |
| Tablet, Android 16 | List and conversation side by side, Bangla, very large text |
| Phone, Android 10 | Setup, moving from Google Messages with its texts still there, receiving |

With 50,000 texts on the release build: the first sort took 18 seconds and the list could be used within a second. After that the app opened in 0.4 to 0.5 seconds, and 1 of 250 frames was late while scrolling.

Before publishing, an independent review looked for ways the app could crash or lose messages. What it found was fixed, and the phone was checked again: replying from a notification, leaving the OTP tab, and opening two message links in a row.

## Not proven yet

These need real phones, SIM cards and people:

- Photo and group messages through a real carrier. An emulator has none, so sending one ended in "Not sent".
- Phones with two SIM cards.
- Delivery reports.
- Battery saving on Samsung, Xiaomi and similar phones, which can delay apps.
- Restoring a very large backup. Android saves restored texts one at a time: about 40 per second on the emulator.
- Code cleanup on real texts. It is off until someone turns it on, and keeps a code when unsure. A code with an unusual later use, described in the same sentence and in words the app does not know, can still be deleted.
- Sorting on real texts. The test messages are invented. When new ones were written without looking at the rules, about 1 in 6 English and 2 in 3 messages in other languages were sorted wrongly at first. Those were fixed, but new kinds will turn up.
- Wording in Bangla, Spanish, French and Hindi, by a native reader.
