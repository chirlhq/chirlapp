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

## Milestone status

| Task | Implementation |
|---|---|
| A01 | Compose, Material 3, serializable routes, previews with fixture feeds. First run starts with skippable setup. |
| A02 | Android contacts and notification requests, access refresh on resume, separate dialer and SMS role checks. The dialer role is optional. Connect leaves SMS delivery with the existing messaging app. |
| A03 | Activity, Calls, Messages, Contacts, nested pages, single-top external intents and state restoration. |
| A04 | Repository boundaries and typed content states. Contacts read the Android provider when allowed. Locally created contacts and preferences persist offline. Calls and messages expose access limitations, while unused feeds return empty states. |
| A05 | Authenticated AES-GCM encrypted app files under noBackupFilesDir, non-exportable Android Keystore keys, no Internet permission. No cloud sync or analytics. |
| A06 | Outlined forms, validation, avatar, keyboard actions, discard confirmation, pinned action tray, SIM selector and reusable actions. |

## M1 preview scope

- Contacts and timelines support favourites, preferred numbers, local editing, device contact editor handoff, history filters and encrypted private notes. Local entries stay in Connect unless explicitly copied. Provider merges and number changes need further testing.
- Activity includes recent contacts and missed-call follow-up. The notification centre can dismiss missed-call entries independently of the source history. Pip poses remain incomplete.
- Calls use the current dialer by default. Opting into the Android dialer role enables Telecom integration and call history with the appropriate grants. Exercise incoming calls and notification controls on an emulator. Multi-SIM, Bluetooth and locked-screen behaviour need hardware testing.
- In the preview build, Messages saves encrypted text drafts per recipient. The system SMS app handles final review, recipient confirmation, sending and delivery. Photos are temporary. The debug build has native SMS, described below. Video opens WhatsApp for the user to initiate the call.

## Native SMS, debug build only

| Task | Implementation |
|---|---|
| E01 | Conversations with sender, preview, unread count and time. Compose to a contact, number or `sms:` link. |
| E02 | Threads with day separators, and drafts and sending SIM kept per conversation. |
| E03 | Send, receive, long texts, delivery reports, retry and duplicate protection. "Delivered" needs a report for every part. After a restart an unanswered send is marked "May not have sent" and is never resent automatically. |
| E06 | Alerts per conversation with Reply and Mark read. Lock-screen alerts hide the content. New texts do not disturb a draft or the scroll position. |
| E04, E05 | Photo messages and scheduled texts are not built. |

- The SMS permissions and services are in `app/src/debug`, and `sms_ready` is off elsewhere. Android therefore cannot make the preview build the SMS app. Move them to `src/main` only when photo messages can be received, because a default SMS app that cannot do so loses them.
- Use an emulator. `SmsGatewayTest` takes the SMS role and sends texts, and skips itself on a physical device. Simulate a text with `adb emu sms send 5555210102 "Hello"`.
- Checked on 16 December 2026 on an Android 15 emulator: all 21 device tests pass, plus offline failure and retry by hand. 10,000 texts load in about 125 ms. Two SIMs, real carriers, declining a call with a text and Android 10 have not been checked.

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
