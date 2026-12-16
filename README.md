# Connect · Android preview

Open this directory as the Android Studio project. It contains a single Kotlin/Compose application, `dev.connect.app`. See [the product spec](../spec.md) and [screen references](../screenshots/index.html).

## Run

Use JDK 21 and the Android 37.0 SDK with build tools 36.0.0. The app supports Android 10 (API 29) and newer. Compose stays on BOM 2026.09.00 because later releases need SDK 37.1. Set ANDROID_HOME or use Android Studio's local.properties. The Gradle wrapper is included.

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n dev.connect.app/.MainActivity
```

The connected suite requires a disposable emulator or test device on Android 10 or newer. It creates a synthetic local contact. Use a clean emulator for first-run checks.

### Judge speed and motion with the preview build

Debug builds are unoptimised and drop frames when a screen first opens. `./gradlew assemblePreview` makes an optimised build at `app/build/outputs/apk/preview/app-preview.apk`. It uses the debug key, so `adb install -r` replaces a debug build and keeps its data. Do not distribute it.

Spring settings live in `Motion.kt`. Lower the first `spring` value for more bounce, and raise the second for more speed. Reduce motion turns them off.

### Change an illustration

The drawings are made in `design/hairline`, one `.js` file each. Open a `hairline-*.html` page to see one move. After an edit, run `look.sh` (it needs the hairline-create skill, Node and Chrome), then `node design/hairline/export.mjs`, which rewrites `art/ArtPaths.kt`. The launcher icon is separate: edit `ic_launcher_foreground.xml` and `ic_launcher_monochrome.xml` by hand. Screens show them with `EmptyState` in `art/EmptyState.kt`.

## Milestone status

| Task | Implementation |
|---|---|
| A01 | Compose, Material 3, serializable routes, previews with fixture feeds. First run starts with skippable setup. |
| A02 | Android contacts and notification requests, access refresh on resume, separate dialer and SMS role checks. Both roles are optional. Until Connect is the SMS app, the existing app keeps all texts. |
| A03 | Activity, Calls, Messages, Contacts, nested pages, single-top external intents and state restoration. |
| A04 | Repository boundaries and typed content states. Contacts read the Android provider when allowed. Locally created contacts and preferences persist offline. Calls and messages expose access limitations, while unused feeds return empty states. |
| A05 | Authenticated AES-GCM encrypted app files under noBackupFilesDir, non-exportable Android Keystore keys, no Internet permission. No cloud sync or analytics. |
| A06 | Outlined forms, validation, avatar, keyboard actions, discard confirmation, pinned action tray, SIM selector and reusable actions. |

## M1 preview scope

- Contacts and timelines support favourites, preferred numbers, local editing, device contact editor handoff, history filters and encrypted private notes. Local entries stay in Connect unless explicitly copied. Provider merges and number changes need further testing.
- Activity includes recent contacts and missed-call follow-up. The notification centre can dismiss missed-call entries independently of the source history. Pip poses remain incomplete.
- Calls use the current dialer by default. Opting into the Android dialer role enables Telecom integration and call history with the appropriate grants. Exercise incoming calls and notification controls on an emulator. Multi-SIM, Bluetooth and locked-screen behaviour need hardware testing.
- The keypad finds people while you type, by the letters on the keys, by initials or by any part of a number (`phone/KeypadSearch.kt`). Holding 0 types +, holding delete clears the number, and Call with nothing typed brings back the last number called.
- The call screen shows the saved name, silences ringing, sends a reply when declining, and switches between two calls. While the phone is at the ear a proximity lock turns the screen off. The emulator only has a speaker, so this needs a real phone.
- Until Connect is the SMS app, Messages saves encrypted text drafts and the system SMS app sends them. Video opens WhatsApp for the user to initiate the call.

## Texts and photo messages

| Task | Implementation |
|---|---|
| E01 | Conversations with sender, preview, unread count and time. Compose to a contact, number or `sms:` link. |
| E02 | Threads with day separators, and drafts and sending SIM kept per conversation. |
| E03 | Send, receive, long texts, delivery reports, retry and duplicate protection. "Delivered" needs a report for every part. After a restart an unanswered send is marked "May not have sent" and is never resent automatically. |
| E06 | Alerts per conversation with Reply and Mark read. Lock-screen alerts hide the content. New texts do not disturb a draft or the scroll position. |
| E04 | Up to four photos from the system picker, with preview, remove, caption and a note that it sends as MMS. Photos shrink to the carrier's size limit and lose their location data. Downloads start by themselves, except while roaming. A failed one waits for a tap and is also tried again. |
| E05 | Scheduled texts are not built, so the photo button stands alone instead of a plus menu. |
| Emoji | Picker with recent emoji. A message of one to three emoji is drawn large. |
| Delete | Hold a message or conversation to select it, then delete one or many. Deleted messages stay encrypted in Trash for 30 days, photos included, and can be restored. `Trash.kt` checks the copy before it removes an original, and finishes interrupted work at the next start. Uninstalling Connect deletes Trash. |
| Codes | Login and delivery codes are recognised on the phone with fixed rules (`smart/Codes.kt`). The alert has Copy code and Delete, and shows a countdown if the text says how long the code lasts. The code never appears on the lock screen. Codes that arrive while Connect is the SMS app move to Trash after 24 hours, except from saved contacts. Older ones wait for "Delete old codes". |
| RCS | Not available. Android has no public RCS API, and the permission it needs is only given to system and carrier apps. Group messages can be read but not answered. |

- Android's MMS service does the network work. `MmsPdu.kt` reads and writes the message format, because Android hides its own. Some carriers do not offer MMS, and Connect then says so before sending.
- Before making Connect the SMS app on a phone with Google Messages, turn off RCS chats there. Otherwise RCS messages keep going to Google Messages.
- Use an emulator. `SmsGatewayTest` and `MmsGatewayTest` take the SMS role and send messages, and skip themselves on a physical device. Simulate a text with `adb emu sms send 5555210102 "Hello"`.
- `MmsGatewayTest` needs `python3 tools/fake_mmsc.py` running on the computer, and MMS enabled on the emulator: `adb root`, then `adb shell cmd phone cc set-value enabledMMS true`. Also set `mmsc` of the active row in the emulator's `carriers` table to `http://10.0.2.2:8099/mmsc`, or receipts go to the real carrier address. Undo with `cmd phone cc clear-values` and `adb unroot`.
- Checked on 16 December 2026 on an Android 15 emulator: all 30 device tests pass, with a stand-in carrier server for photos. The optimised build was also used by hand to send emoji and a photo. Later the same day, 9 more tests for Trash passed, including a stop at each step of deleting and restoring. The photo transfer tests were not repeated after that change. 10,000 texts load in about 125 ms. Two SIMs, real carriers, Android handing a real photo notice to Connect, declining a call with a text and Android 10 have not been checked.

## M2 progress

| Task | Implementation |
|---|---|
| F01 | Reminders from a timeline, unsaved number, private note, birthday, Pip or the Reminders page. Bill reminders wait for F03. Birthday reminders need a birthday saved in Connect, since device contact birthdays are not read. |
| F02 | Due and upcoming lists with done, snooze, edit, cancel and Undo. Scheduled messages wait for E05. |

- A chosen date and time keeps its clock time when the time zone changes. "In 1 hour" and snoozes keep their instant. A 29 February birthday uses 28 February in other years.
- The encrypted list is the authority. Alarms only trigger a reconcile, which also runs on restart, app update, clock or zone change and when Connect opens.
- Exact timing needs Alarms & reminders access on Android 12 and newer. Without it, reminders can arrive late and the app says so.
- Checked on 16 December 2026 with a OnePlus CPH2707 on Android 16: all 5 reminder device tests pass, including delivery by a real system alarm. Restart, time zone change, denied alarm access, long idle periods, the lock screen itself and Android 10 still need a device check.
- `connectedDebugAndroidTest` uninstalls Connect and erases its data when it finishes. On a phone in use, install both APKs with `adb install -r` and run the reminder class with `adb shell am instrument`.

## Navigation and access checks

- Open `connect://open/` followed by activity, calls, messages, contacts, contacts/new, settings, setup, notifications, reminders or privacy. Links navigate only. Unknown paths are ignored.
- Deny access and continue. Verify that all four tabs work and Contacts allows an offline save. Enable device contacts from Settings → Default apps & access, then revoke it in Android Settings. Provider rows should disappear and local entries should remain.
- Open a form, enter a name and number, rotate, then save. Verify the timeline and return to Contacts. Check the same flow with dark appearance and large fonts.
- Test notification routing with `adb shell am start -a android.intent.action.VIEW -d connect://open/notifications dev.connect.app`. Repeat the command and press Back once.

No call, SMS or notification samples are inserted into live data. The sample activity feed is a Compose preview. The role prompts and system UI in the reference images are illustrative.

## Structure

`ConnectModel` only connects screens to the parts in `model/`: `History` (people, calls, messages), `Outbox` (sending), `Drafts`, `TrashBin`, `Profile` (settings, notes, contacts) and `ProviderChanges` (what changed on the phone). `AppGraph` holds the parts that must outlive a screen. The first five have plain JVM tests with fakes.
