# Contributing

Thank you for wanting to help. The most useful things are reports of wrong sorting, better word lists, and clear bug reports.

## Two things to know first

**Keep private messages private.** Everything here is public. Never put a real code, balance, name, phone number or private message in an issue, a test, a screenshot or a commit. Write a made-up text with the same kind of wording.

**Ask before you write code.** SMSorted is not open source, and all rights are reserved by Ytosko Inc. Before you spend time on a change, please open an issue or write to [ytosko@ytosko.dev](mailto:ytosko@ytosko.dev). We can then agree on the idea, and on how your work may be used, before you start.

## Report a problem

- [Open an issue](https://github.com/Ytosko-Inc/smsorted/issues/new/choose) and choose the form that fits.
- For a security problem, do not open an issue. See [SECURITY.md](SECURITY.md).

## Set up

The [README](README.md#build-and-run) explains how to build and run the app. Before you send a change, run what GitHub will run:

```
./gradlew :sorting:test :app:testDebugUnitTest :app:checkNoInternet :app:assembleDebug
```

## Improve a word list

Each language has one file in `sorting/src/main/resources/packs`, such as `en.json`. It holds short lists of words and phrases:

| List | What it means |
|---|---|
| `otp` | Words that appear next to a one-time code |
| `notOtp` | Looks like a code but is not one, such as a promo code or a door code |
| `bank`, `bill`, `delivery`, `promo` | Wording for each label |
| `business` | Signs that a business wrote the text, whoever sent it |
| `clearOtp` | Codes that name themselves clearly, such as a login code. Only these may be cleaned up |
| `later` | Hints that a code is needed later, such as at a door or a desk. These codes are always kept |
| `validity`, `minutes`, `hours`, `days`, `months` | How long a code says it works |
| `secrecy`, `harmless` | Warnings such as "do not show this", which are no reason to keep a code |
| `purposeWords`, `purposes` | What a code says it is for |
| `completed` | Money that has already moved. These texts are never cleaned up |
| `claims` | What scammers pretend to be about |
| `urgent` | How scammers rush people |
| `asksForCode` | Asking someone to hand over a code or password |

How phrases work:

- Capital letters and Latin accents do not matter.
- ` ~ ` between two words stands for up to three words. `your ~ code` matches "your new login code".
- `*` at the end stands for any word ending.
- All languages are checked together, so a short word in one language can match a different word in another. Prefer phrases over single short words.

Then add test messages for your change, and run `./gradlew :sorting:test`.

Test messages are in `sorting/src/test/resources/quality`, one per line, and always made up:

```
OTP|MYBANK|482913 is your login code
BANK|MYBANK|Your account was debited $40.00
P|Are you coming for dinner tonight?
SCAM|Your bank account is locked. Verify now: https://example.com/verify
NONE|LIBRARY|The library is closed on Monday
```

The kinds are `OTP`, `BANK`, `BILL`, `DELIVERY`, `PROMO`, `NONE` for a business text without a clear label, `P` for a text from a person, and `SCAM`. `P` and `SCAM` lines have no sender.

When in doubt, choose the safer side. Hiding a real person's text in Business is worse than leaving a promotion in Personal.

## Add a language

1. Copy `en.json` to a new file named with the language's two-letter code, such as `pt.json`. Change `language` inside it, and write the lists as people really text, not as a word-for-word translation.
2. Add the code to `languages` in `sorting/src/main/kotlin/dev/ytosko/smsorted/sorting/LanguagePack.kt`.
3. If needed, add the local words for money and account references at the top of `Otp.kt` in the same folder, so that an amount is not mistaken for a code.
4. Add a file of test messages, such as `pt.txt`, and add the code to the list in `QualityTest.kt`. Include plenty of ordinary personal texts, especially ones about money, parcels and codes.
5. Run `./gradlew :sorting:test`. It prints every message it got wrong.

A new language needs a fluent speaker to write or check it.

To translate the app's own menus, copy `app/src/main/res/values/strings.xml` to a folder such as `values-pt`, translate it, and add the language to `app/src/main/res/xml/languages.xml`.

## Rules for code changes

- No internet permission, and no library that needs it.
- Never write message text, numbers or codes to the log.
- A text that arrives must always be saved and announced, even if sorting fails.
- When cleanup is not sure, it keeps the message.
- Keep changes small, with a test when behavior changes.
- Do not commit keys, passwords, `local.properties` or built apps.
