<p align="center"><img src="design/logo/chirl-icon-512.png" width="112" alt="Chirl icon"></p>

# Chirl

Chirl is an Android phone, messages and contacts app that keeps one history per person: calls, texts, notes and reminders side by side.

It is in development (version 0.9.16) and not yet in the Play Store.

<p align="center">
<img src="design/store/01-activity.jpg" width="200" alt="Home: today's calls and texts, with a card to call back a missed call">
<img src="design/store/02-timeline.jpg" width="200" alt="Priya Nair's timeline: a reminder, a private note and texts together">
<img src="design/store/04-incoming.jpg" width="200" alt="Incoming call from Akash Mehta, with the last conversation shown above Answer">
<img src="design/store/07-dark.jpg" width="200" alt="The timeline in dark mode">
</p>

<p align="center"><sub>Every name, number and message in these pictures is made up.</sub></p>

## What it does

- Replaces the phone and SMS apps: calls, video calls, texts and photo messages.
- One timeline per person, with private notes and reminders.
- Finance texts, one-time codes and spam kept apart from conversations.
- Encrypted backup to a file you choose, by hand or daily or weekly.

## Privacy

Chirl has no Internet permission. Everything stays on the phone: no account, no contact uploads, no ads, no tracking.

The full policy is in [PRIVACY.md](PRIVACY.md).

## License

[GPL-3.0](LICENSE). You may use, change and share Chirl, and changes you share must stay under the same license.

## Development

This folder is the Android Studio project: one Kotlin/Compose app, package `app.chirl`. Version 1.0.0 is kept for the full release.

### Run

Use JDK 21 and the Android 37.0 SDK with build tools 36.0.0. The app supports Android 10 (API 29) and newer. Compose stays on BOM 2026.09.00 because later releases need SDK 37.1. Set ANDROID_HOME or use Android Studio's local.properties. The Gradle wrapper is included.

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n app.chirl/.MainActivity
```

The connected suite requires a disposable emulator or test device on Android 10 or newer. It creates a synthetic local contact. Use a clean emulator for first-run checks.

### Release

`./gradlew bundleRelease` makes the Google Play bundle, signed with the upload key in `~/.chirl`. Every publishing step is in [PLAY.md](PLAY.md).

### Judge speed and motion with the preview build

Debug builds are unoptimised and drop frames when a screen first opens. `./gradlew assemblePreview` makes an optimised build at `app/build/outputs/apk/preview/app-preview.apk`. It uses the debug key, so `adb install -r` replaces a debug build and keeps its data. Do not distribute it.

Spring settings live in `Motion.kt`. Lower the first `spring` value for more bounce, and raise the second for more speed. Reduce motion turns them off.

### Change an illustration

The drawings are made in `design/hairline`, one `.js` file each. Open a `hairline-*.html` page to see one move. After an edit, run `look.sh` (it needs the hairline-create skill, Node and Chrome), then `node design/hairline/export.mjs`, which rewrites `art/ArtPaths.kt`. The launcher icon is separate: edit `ic_launcher_foreground.xml` and `ic_launcher_monochrome.xml` by hand. Screens show them with `EmptyState` in `art/EmptyState.kt`.

### Milestone status

| Task | Implementation |
|---|---|
| A01 | Compose, Material 3, serializable routes, previews with fixture feeds. First run starts with skippable setup. |
| A02 | Android contacts and notification requests, access refresh on resume, separate dialer and SMS role checks. Both roles are optional. Until Chirl is the SMS app, the existing app keeps all texts. |
| A03 | Activity, Calls, Messages, Contacts, nested pages, single-top external intents and state restoration. |
| A04 | Repository boundaries and typed content states. Contacts read the Android provider when allowed. Locally created contacts and preferences persist offline. Calls and messages expose access limitations, while unused feeds return empty states. |
| A05 | Authenticated AES-GCM encrypted app files under noBackupFilesDir, non-exportable Android Keystore keys, no Internet permission. No cloud sync or analytics. |
| A06 | Outlined forms, validation, avatar, keyboard actions, discard confirmation, pinned action tray, SIM selector and reusable actions. |

### M1 preview scope

- Contacts: favourites, several numbers with a main one, photos, ringtone and SIM per person, block, mute, share, import and export of .vcf files, duplicate finder and merge. Phone contacts are edited in the phone’s own editor. Local entries stay in Chirl.
- Activity shows at most one suggestion: a missed call, then an unanswered text, then a bill due soon. A dial attempt nobody answered does not clear it. The notification centre lists calls and updates, and dismissing one never touches the call or text.
- Calls use the current dialer by default. Opting into the Android dialer role enables Telecom integration and call history with the appropriate grants. Exercise incoming calls and notification controls on an emulator. Multi-SIM, Bluetooth and locked-screen behaviour need hardware testing.
- The keypad finds people while you type, by the letters on the keys, by initials or by any part of a number (`phone/KeypadSearch.kt`). A number copied in the last ten minutes can be pasted with one tap; Chirl reads it only then. Holding 0 types +, holding delete clears the number, and Call with nothing typed brings back the last number called.
- The call screen shows the person, why they may be calling (a missed call, a last text) and one tray with the buttons. Slide or tap to answer. It silences ringing, sends a reply when declining, and switches between two calls. While you call someone, one tap texts them a reason, and you can choose a text or a reminder for when nobody answers. During a call, notes keep the time they were written (`phone/CallPanels.kt`). A locked phone hides the history. After a call one page offers a note, a reminder and a text (`phone/CallAfter.kt`). While the phone is at the ear a proximity lock turns the screen off. The emulator only has a speaker, so this needs a real phone.
- On a wide screen, such as an unfolded phone, the list stays on the left and what you open appears on the right (`Panes.kt`).
- Shared pieces live in `Parts.kt` and `Joined.kt`, and people's colours in `Faces.kt`. A new screen uses these and draws nothing of its own. `tools/gallery.sh OUT` takes a picture of every screen with made-up people.
- Swiping a conversation to call or archive is off until turned on in Inbox rules, because a sideways swipe moves between tabs (`SwipeRow.kt`).
- Appearance: system, light or dark, wallpaper colours on Android 12 and newer, and a pure black dark theme.
- A text from an unsaved ordinary number is marked as a possible scam when it tells a known story, presses you and wants something (`smart/Scam.kt`). Its links stay off until you tap Not a scam. The rules are fixed and can miss one.
- Until Chirl is the SMS app, Messages saves encrypted text drafts and the system SMS app sends them. Video opens WhatsApp for the user to initiate the call.

### Texts and photo messages

| Task | Implementation |
|---|---|
| E01 | Conversations with sender, preview, unread count and time. Compose to a contact, number or `sms:` link. |
| E02 | Threads with day separators, and drafts and sending SIM kept per conversation. |
| E03 | Send, receive, long texts, delivery reports, retry and duplicate protection. "Delivered" needs a report for every part. After a restart an unanswered send is marked "May not have sent" and is never resent automatically. |
| E06 | Alerts per conversation with Reply and Mark read. Lock-screen alerts hide the content. New texts do not disturb a draft or the scroll position. |
| E04 | Up to four photos from the system picker, with preview, remove, caption and a note that it sends as MMS. Photos shrink to the carrier's size limit and lose their location data. Downloads start by themselves, except while roaming. A failed one waits for a tap and is also tried again. |
| E05 | Scheduled texts with a set SIM. One that is more than 10 minutes late is held and needs a tap. Never sent twice. |
| Emoji | Picker with recent emoji. A message of one to three emoji is drawn large. |
| Delete | Hold a message or conversation to select it, then delete one or many. Deleted messages stay encrypted in Trash for 30 days, photos included, and can be restored. `Trash.kt` checks the copy before it removes an original, and finishes interrupted work at the next start. Uninstalling Chirl deletes Trash. |
| Codes | Login and delivery codes are recognised on the phone with fixed rules (`smart/Codes.kt`). The alert is named after the sender, such as Quikpy login code. It has Copy code and Delete, and shows a countdown if the text says how long the code lasts. The code never appears on the lock screen. Codes that arrive while Chirl is the SMS app move to Trash after 24 hours, except from saved contacts. Older ones wait for "Delete old codes". |
| RCS | Not available. Android has no public RCS API, and the permission it needs is only given to system and carrier apps. Groups work as MMS, where everyone sees every reply. |

- Android's MMS service does the network work. `MmsPdu.kt` reads and writes the message format, because Android hides its own. Some carriers do not offer MMS, and Chirl then says so before sending.
- Before making Chirl the SMS app on a phone with Google Messages, turn off RCS chats there. Otherwise RCS messages keep going to Google Messages.
- Use an emulator. `SmsGatewayTest` and `MmsGatewayTest` take the SMS role and send messages, and skip themselves on a physical device. Simulate a text with `adb emu sms send 5555210102 "Hello"`.
- `MmsGatewayTest` needs `python3 tools/fake_mmsc.py` running on the computer, and MMS enabled on the emulator: `adb root`, then `adb shell cmd phone cc set-value enabledMMS true`. Also set `mmsc` of the active row in the emulator's `carriers` table to `http://10.0.2.2:8099/mmsc`, or receipts go to the real carrier address. Undo with `cmd phone cc clear-values` and `adb unroot`.
- Checked on 16 December 2026 on an Android 15 emulator: all 30 device tests pass, with a stand-in carrier server for photos. The optimised build was also used by hand to send emoji and a photo. Later the same day, 9 more tests for Trash passed, including a stop at each step of deleting and restoring. The photo transfer tests were not repeated after that change. 10,000 texts load in about 125 ms. Two SIMs, real carriers, Android handing a real photo notice to Chirl, declining a call with a text and Android 10 have not been checked.

### M2 progress

| Task | Implementation |
|---|---|
| F01 | Reminders from a timeline, unsaved number, private note, birthday, bill, summary, a suggestion or the Reminders page. Birthday reminders need a birthday saved in Chirl, since device contact birthdays are not read. |
| F02 | Due and upcoming lists with done, snooze, edit, cancel and Undo. Scheduled texts have their own list. |

- A chosen date and time keeps its clock time when the time zone changes. "In 1 hour" and snoozes keep their instant. A 29 February birthday uses 28 February in other years.
- The encrypted list is the authority. Alarms only trigger a reconcile, which also runs on restart, app update, clock or zone change and when Chirl opens.
- Exact timing needs Alarms & reminders access on Android 12 and newer. Without it, reminders can arrive late and the app says so.
- Checked on 16 December 2026 with a OnePlus CPH2707 on Android 16: all 5 reminder device tests pass, including delivery by a real system alarm. Restart, time zone change, denied alarm access, long idle periods, the lock screen itself and Android 10 still need a device check.
- `connectedDebugAndroidTest` uninstalls Chirl and erases its data when it finishes. On a phone in use, install both APKs with `adb install -r` and run the reminder class with `adb shell am instrument`.

### Video, finance, backup and recording

| Task | Implementation |
|---|---|
| Video calls | Carrier video (ViLTE) through Android's call system when the SIM offers it: start, switch from voice, accept or refuse a request, camera off, flip, back to voice. WhatsApp is a hand-off and needs a tap. |
| F03 | Payments and bills are read from bank texts with fixed rules (`smart/Money.kt`, `smart/Ledger.kt`). Only service senders count, never a person. Unknown values say so, and each one can be corrected. No balance is guessed. |
| C02 | Search understands phrases such as "missed calls" or "UPI payments today" (`smart/Query.kt`, `smart/Find.kt`). Other words search people, texts, notes and reminders. |
| G02, G03 | An encrypted `.chirl` file with Chirl's contacts, notes, reminders, scheduled texts, settings and, if you leave them on, texts (`model/Vault.kt`, `data/Archive.kt`). It can run daily or weekly while the phone charges and is not in use (`data/BackupPlans.kt`). Android forgets the schedule when an app is force-stopped, so Chirl sets it again when it opens. The passphrase is never stored, only the key made from it. Saving reads the file again to check it. Restoring shows what it adds, replaces nothing, pauses scheduled texts and rolls back on failure. Photo messages follow the backup, each locked on its own, so only one is in memory at a time (`data/PhotoBox.kt`). A message already on the phone is not added twice, and only the SMS app can add texts. Calls, phone contacts and recordings are not in it. A backup with photos needs this version or newer to open. |
| G04 | Quick dial and Next reminder widgets. Quick Settings tiles for the keypad and for silencing unknown callers (`phone/Tiles.kt`). |
| H01 | Android gives call audio only to apps that came with the phone (`CAPTURE_AUDIO_OUTPUT`). Chirl shows Record only when that is granted, so **an ordinary install cannot record calls**. Recording asks for everyone's consent each time and stops on hold, video, a new participant or the end of the call. |
| H02 | Audio files from other apps can be added to a person on any phone. They are encrypted in pieces (`recording/SealedAudio.kt`) and linked to a call when the time fits. |
| H03 | Off until turned on. Summaries quote the main sentences, plans and questions from a chat or recording (`smart/Gist.kt`). This is fixed rules, not a language model. Recordings need Android 13 and a speech recogniser on the phone; Chirl never uses one on the internet. Nothing is sent or saved without a tap. |

- Debug builds contain a pretend carrier for an emulator: `adb shell am broadcast -n app.chirl/.fake.FakeCarrierControl -a setup`, then `ring --es number 5555210102`, `video`, `record`, `speech`, `end` or `remove`. Numbers ending in 9 refuse video.
- Checked on 17 December 2026 on an Android 15 emulator, by hand and with 38 device tests: the features above, dark theme, 160% text, 200% text on a 320 dp wide screen, a first run with all access refused, access removed later, restoring into an empty app, reminders after a restart and a time zone change, and spoken names on the controls of 16 screens.
- **Not checked, and needed before 1.0.0:** real calls and carriers, carrier video, real photo messages, two real SIMs, Bluetooth and headsets, the ear sensor, recording on a phone that allows it, real speech recognition, TalkBack by ear, and Android 10.

### Navigation and access checks

- Open `chirl://open/` followed by activity, calls, messages, contacts, contacts/new, settings, setup, notifications, reminders or privacy. Links navigate only. Unknown paths are ignored.
- Deny access and continue. Verify that all four tabs work and Contacts allows an offline save. Enable device contacts from Settings → Default apps & access, then revoke it in Android Settings. Provider rows should disappear and local entries should remain.
- Open a form, enter a name and number, rotate, then save. Verify the timeline and return to Contacts. Check the same flow with dark appearance and large fonts.
- Test notification routing with `adb shell am start -a android.intent.action.VIEW -d chirl://open/notifications app.chirl`. Repeat the command and press Back once.

No call, SMS or notification samples are inserted into live data. The sample activity feed is a Compose preview. The role prompts and system UI in the reference images are illustrative.

### Structure

`ConnectModel` only connects screens to the parts in `model/`: `History` (people, calls, messages), `Outbox` (sending), `Drafts`, `TrashBin`, `Profile` (settings, notes, contacts) and `ProviderChanges` (what changed on the phone). `AppGraph` holds the parts that must outlive a screen. The first five have plain JVM tests with fakes.
