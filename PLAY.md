CHIRL · PUBLISHING ON GOOGLE PLAY · 17 DEC 2026

# PLAY.md

> how Chirl goes from this folder to the Play Store.
> a checklist, in order. not legal advice.
> last checked with version 0.9.17, build 32.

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

Questions asked during sign-up:

| Question | Answer |
| --- | --- |
| Account type | Personal |
| Will you earn money from apps | No, or "I don't know yet" |
| App categories you plan to publish | None of the above |
| Trader status (EU) | I'm not a trader. Chirl is free, with no ads or purchases. A trader's address, phone and email are shown publicly in the EU |

If sign-up fails with an error starting `OR_`, it comes from Google Payments:

- use one Google account in a private window, with ad blockers off;
- at https://pay.google.com set the profile to India, Individual, with the name and address from your ID;
- use a Visa or Mastercard with international payments switched on, not a prepaid card;
- wait an hour and try again; if it still fails, contact Play Console support with the code.

Status, 17 Dec 2026: account created and identity approved.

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
| Package name | `app.chirl`, then **Check availability**. It can never change |
| Default language | English (United States) – en-US |
| App or game | App |
| Free or paid | Free |
| Developer Programme Policies | tick |
| Play app signing Terms of Service | tick. Google keeps the key users' copies are signed with |
| US export laws | tick. Chirl only uses Android's built-in encryption |

If the package name is taken, stop: the app's code must change to match a new one.

Status, 17 Dec 2026: app created.

### 5. answer the app content questions

Who: you. Answers drafted here.

In Play Console, **Policy and programs** → **App content**.

**Privacy policy.** `https://github.com/chirlhq/chirlapp/blob/main/PRIVACY.md`

**Ads.** No, the app has no ads.

**Sign-in details** (once called App access). Is any part of your app restricted: **No**. Chirl has no account, payment, code or fingerprint lock. Its only lock checks hide codes and call details while the phone itself is locked.

**Content rating.**

| Question | Answer |
| --- | --- |
| Email | the account owner's email |
| Category | Social or communication. Google's examples include SMS |
| Violence, sexual content, language, drugs, gambling, horror | No to all |
| Users can interact or exchange content | Yes, through texts and photo messages |
| Shares the user's location with other users | No |
| Purchase digital goods | No |
| Block users or content | Yes. Chirl blocks numbers |
| Report users or content | No. Marking spam stays on the phone; no report is sent |
| Chat moderation | No. There is no server |
| Interactions limited to invited friends | No. Anyone with the number can call or text |
| Unrestricted Internet access | No |

**Target audience and content.**

| Question | Answer |
| --- | --- |
| Target age | **16–17 and 18 and over**. Never a group under 13 (5 and under, 6–8, 9–12): that brings the Families policy, which an app that reads texts and calls cannot meet. The summary must not say "9 and older" |
| Expert Approved programme | Do not include. It is for children's apps, and only appears when a child age group is ticked |

If the Expert Approved page or a Families question appears, a child age group is still ticked. Go back and untick it.

**Data safety.**

| Question | Answer |
| --- | --- |
| Does the app collect or share required user data | No |
| Families policy commitment | should not appear. If it does, fix the target age first |
| Badges: independent security review, UPI payments verified | skip. Neither applies |

Why "No": Google counts data as collected only when it leaves the phone. Chirl has no Internet permission and Android cloud backup is off, so nothing leaves.

**Other declarations.**

| Question | Answer |
| --- | --- |
| Government app | No |
| Financial features | None. Sorting bank texts is not a financial service |
| Health | No |
| News | No |

Status, 17 Dec 2026: all 15 changes sent for review: closed test 0.9.16 (build 31) to the "Beta" email list, store listing, app content, SMS and call log, full-screen intent (calls, pre-granted: yes), advertising ID (no).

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

## updating the closed test

Who: dev builds, you upload.

1. Raise `versionCode` by one and set the new `versionName` in `app/build.gradle.kts`.
2. Run `./gradlew bundleRelease`. The file is `app/build/outputs/bundle/release/app-release.aab`.
3. In Play Console: **Test and release** → **Testing** → **Closed testing** → the Chirl testers track → **Create new release**.
4. Upload the `.aab`, paste the release notes, **Save**, **Review release**, **Start rollout**.
5. Testers get the update from the Play Store. The 14 days keep counting.

Release notes for 0.9.17 (build 33), under 500 characters:

```
Messages now sorts itself: Personal, Money, Updates and Offers.
Trips: trains, flights and buses from your booking texts, with PNR and berth.
Card dues: what each credit card owes and when, cleared once you pay.
Deliveries: on the way, arriving today, or missed.
Undo for delete, archive, pin, mute and block.
Chirl keeps your tab, filter and place when you come back.
Faster lists, and new texts show at once.
Swipe between tabs. Clearer code alerts and call controls.
```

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
