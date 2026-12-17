CHIRL · PUBLISHING ON GOOGLE PLAY · 17 DEC 2026

# PLAY.md

> how Chirl goes from this folder to the Play Store.
> a checklist, in order. not legal advice.
> last checked with version 0.9.16, build 31.

## what this file is

Every step to put Chirl on Google Play: who does it, what to type, what to check.

`you` means the account owner. `dev` means whoever builds the app.

## why not just share the apk

- Play Protect blocks apps sent through WhatsApp, a browser or a file manager when they ask to read texts. India is one of the countries where this is enforced. There is no appeal: the rule is about the permission, not the app.
- The shared file was signed with a test key, so Android sees an unknown developer.
- From January 2027 Google also makes apps from unverified developers wait 24 hours before installing.
- Apps installed from Google Play get none of this.

## the steps

### 1. create the developer account

Who: you.

- Go to https://play.google.com/console and sign up.
- Pick a **personal** account. An organisation account needs a registered company and a D-U-N-S number.
- Pay the one-time fee of $25.
- Verify your identity with a government ID. This can take a few days.
- Use a Google account you will keep for years. The app is tied to it.

### 2. keep the upload key safe

Who: you.

The key is already made. It lives outside the project, readable only by your Mac user:

| File | What it is |
| --- | --- |
| `~/.chirl/chirl-upload.jks` | the upload key |
| `~/.chirl/keystore.properties` | its passwords and alias |

Its SHA-256 fingerprint:

```
01:EF:78:27:95:7E:16:75:09:F8:A5:A7:C3:E2:A3:FE:98:6B:61:8B:A3:0B:E7:33:D2:73:8D:84:9B:0C:07:F7
```

- Copy both files into a password manager or an encrypted drive today.
- Never commit them, email them or paste them anywhere. `.gitignore` already blocks `*.jks`.
- Play keeps its own key for what users install. This one only proves an upload came from you. If it is lost, Play Console can reset it, which takes days.
- To keep the key somewhere else, point `CHIRL_SIGNING` at the properties file.

### 3. build the bundle

Who: dev.

```sh
./gradlew bundleRelease
```

- Output: `app/build/outputs/bundle/release/app-release.aab`.
- Check it is signed with the upload key: `keytool -printcert -jarfile app/build/outputs/bundle/release/app-release.aab` must show the fingerprint from step 2. No fingerprint means `~/.chirl/keystore.properties` was not found.
- The Play build differs from the debug and preview builds:
  - call recording is off, because Android lets only built-in apps record calls;
  - the system-only `CAPTURE_AUDIO_OUTPUT` permission is removed;
  - code is shrunk and optimised by R8.
- Raise `versionCode` in `app/build.gradle.kts` before every upload. Play refuses a number it has seen.
- Keep `versionName` below 1.0.0 until step 8.

### 4. create the app

Who: you.

In Play Console, **Create app**:

| Field | Answer |
| --- | --- |
| App name | Chirl |
| Default language | English (United States) |
| App or game | App |
| Free or paid | Free |

The package name `app.chirl` is set by the first upload and can never change.

### 5. answer the app content questions

Who: you. Answers drafted here.

In Play Console, **Policy and programs** → **App content**:

| Question | Answer |
| --- | --- |
| Privacy policy | `https://github.com/chirlhq/chirlapp/blob/main/PRIVACY.md` |
| Ads | No, the app has no ads |
| App access | All functionality is available without special access |
| Target audience | 13–15, 16–17 and 18 and over. Not under 13 |
| Content rating | Fill the questionnaire honestly. Category: communication. Users can exchange messages: yes, through texts |
| Data safety: does the app collect or share user data | No |
| Government app | No |
| Financial features | None. Sorting bank texts is not a financial service |
| Health | No |
| News | No |

Why data safety is "No": Google counts data as collected only when it leaves the phone. Chirl has no Internet permission and Android cloud backup is off, so nothing leaves.

### 6. declare the sensitive permissions

Who: you, with a video from dev.

Play shows these forms after the first upload, under **App content**.

**SMS and call log.**

- Permissions: `READ_SMS`, `SEND_SMS`, `RECEIVE_SMS`, `RECEIVE_MMS`, `RECEIVE_WAP_PUSH`, `READ_CALL_LOG`, `WRITE_CALL_LOG`.
- Core use: **default SMS handler** and **default Phone handler**.
- Video, 30 to 90 seconds, uploaded to YouTube as unlisted:
  1. open Chirl on a fresh install;
  2. Chirl asks to become the default phone app and the default SMS app; accept both;
  3. open a conversation and send a text;
  4. open a person's timeline with calls and texts;
  5. place a call from Chirl.
- Record it on a test phone or emulator with made-up contacts. Never show real numbers or messages.
- Review can take several weeks. Until it passes, the release waits.

**Full-screen intent.**

- Use: **calling**. Chirl shows incoming calls on the lock screen.

**Exact alarms.**

- No form. Chirl uses `SCHEDULE_EXACT_ALARM`, which the person allows in Android's settings.

### 7. run a closed test

Who: you and 12 friends.

New personal accounts must do this before going public.

- **Test and release** → **Testing** → **Closed testing** → create a track.
- Upload the `.aab` from step 3.
- Add testers: a list of their Google account emails, or a Google Group.
- Send them the opt-in link. Each one opens it, accepts, then installs Chirl from the Play Store.
- At least **12 testers** must stay opted in for **14 days in a row**.
- Ask them to use it for real and send feedback. Google asks about the test when you apply.
- Testers install from Play, so they get no Play Protect warning.

### 8. release to everyone

Who: you, then dev.

- After 14 days, **Apply for production** and answer Google's questions about the test.
- Dev sets `versionName = "1.0.0"`, raises `versionCode`, builds again.
- Upload to **Production** and roll out.

## what still needs making

| Item | Who | Status |
| --- | --- | --- |
| App icon | done | `design/logo/chirl-icon-512.png`, 512×512 |
| Feature graphic | done | `design/store/feature-graphic.jpg`, 1024×500 |
| Phone screenshots | done | 7 in `design/store/`, 1080×1920, made-up data |
| Short and full description | done | in [STORE.md](STORE.md) |
| Permission video | dev | see step 6 |
| Support email | you | shown on the store page |

## rules

- Never upload a debug or preview build. They are signed with the test key.
- Never commit anything from `~/.chirl`.
- Never reuse a `versionCode`.
- Never show real contacts, numbers or messages in screenshots or videos.
- Push to GitHub only through `git subtree split` of this folder.

—
if a step here turns out wrong, fix this file the same day.
