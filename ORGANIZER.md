CHIRL · SMS ORGANIZER · 20 DEC 2026

# ORGANIZER.md

> how Chirl sorts texts, finds parcels, trips and card dues, and keeps offers quiet.
> built for India first. everything runs on the phone.
> first shipped in version 0.9.17, build 32.

## why

Microsoft SMS Organizer closes on 17 January 2027. Its users want three things: texts sorted for them, offers that stay quiet, and reminders from the texts they already get. Chirl does this with fixed rules, never a guess sent to a server. Chirl has no Internet permission.

## the steps

### 1. sort every text into a lane

Messages has four lanes: **Personal · Money · Updates · Offers**. Personal opens first.

The rules, first match wins (`smart/Lanes.kt`, `laneOf`):

| # | When | Lane |
| --- | --- | --- |
| 1 | the person moved this sender | their choice |
| 2 | saved contact | Personal |
| 3 | sender ends in `-P` | Offers |
| 4 | ends in `-T` | Money, or Updates when it is a login code |
| 5 | ends in `-S` or `-G` | Updates, or Money when it reports a payment |
| 6 | other business sender: a code | Updates |
| 7 | other business sender: a payment or bill | Money |
| 8 | other business sender: sales words | Offers |
| 9 | other business sender | Updates |
| 10 | a full phone number | Personal |

- `-P`, `-T`, `-S` and `-G` are TRAI's labels for promotional, transactional, service and government senders.
- Sales words: "% off", cashback, sale, voucher, coupon, pre-approved, T&C, shop now, apply now, discount, offer.
- A person's text is never read for sales words. A friend writing "50% off at the mall" stays Personal.
- A conversation takes the lane most of its last five received texts have (`threadLane`), so a bank that sends codes and payments stays in Money.

### 2. let the person move a sender

- Long-press a conversation, then **Move**, then a lane.
- Saved in settings as `lanes`, by address, and kept in backups.
- New texts from that sender follow the choice, notifications included.

### 3. keep offers quiet

- Texts in Offers use the **Offers** notification channel: low importance, no sound, no pop-up.
- The person can turn the channel off in Android's settings.
- Codes keep their own alert in every lane.

### 4. clear old offers

- Offers lane → **Clear old offers**: Never (default), after 7 days, after 30 days.
- Saved as `offersFor`. Runs at most once a day, when a text arrives (`sms/OfferCleanup.kt`).
- Only senders with letters are touched, so no text from a person is ever removed.
- Removed texts go to Chirl's Trash and can be restored.
- Starred texts are skipped. The same is true for old codes (`sms/CodeCleanup.kt`).

### 5. show deliveries

- Updates lane → **Deliveries** card, from shop and courier texts of the last 14 days (`smart/Deliveries.kt`).
- Stages: On the way, Arriving today, Delivered, Delivery missed.
- One row per order, at its newest stage. Missed first, then today, then the rest.
- A parcel delivered more than a day ago leaves the card.
- Shows the item or order number, the expected day, and the sender ID as written, such as `JM-SHOPIX-S`.

### 6. show trips

- Updates lane → **Trips** card, from railway, airline and bus booking texts (`smart/Trips.kt`).
- A booking always names its PNR. A ten-digit PNR with no other clue is a train.
- Reads the train or flight number, from and to (`BCT-NDLS`, `DEL to BOM`, `Pune to Goa`), the day, the time, and the berth or seat.
- One row per PNR. A later text, such as "chart prepared", fills in only what it says. The rest comes from the earlier ones.
- Soonest first. A trip leaves the card once its day has passed. A cancelled one shows as cancelled until then.

### 7. show card dues

- Money lane → **Card dues** card, from credit card statements (`cardDues` in `smart/Ledger.kt`).
- One row per card, from its newest statement: total, minimum, due day.
- Payments to that card after the statement that add up to the total clear it.
- An unpaid card stays three days past its due day, in the error colour.

### 8. star a text

- Hold a text in a conversation, then **Star**. The star icon beside the lane title opens **Starred** (`chat/Starred.kt`).
- Tap a starred text to open the conversation at that text.
- Saved as `stars`, by address and time, because Android gives a restored text a new row. Kept in backups.

### 9. swipe a conversation

- Inbox rules → **Swipe a conversation**. Right calls, left archives, with Undo. Off by default, because a sideways swipe moves between tabs.
- A bank, a shop, a group and a likely scam cannot be called by a swipe.
- Saved as `rowSwipes`.

### 10. show only unread

- **Unread** beside the lane title hides conversations with nothing new. It stays on in every lane until it is turned off.
- Saved with the screen, not in settings (`model/Places.kt`).

### 11. welcome a person who switches

- Shown once, after setup, when SMS access is on (`MoveIn.kt`). It counts the texts in each lane.
- With SMS Organizer installed it adds what cannot be moved: stars, reminders, and texts that are only in its Google Drive backup.
- Chirl looks for that one app by name and reads nothing from it.

### 12. warn about a scam

- Shown under a text that looks like one, with the reasons (`smart/Scam.kt`, `scamSigns`).
- Only for an ordinary phone number that is not saved. A business sender or a contact is never marked.
- The text must tell a known story (bank or KYC, electricity, parcel, police), press you, and want a link, a call or a code. A prize or easy money needs no pressing.
- Links in it stay off. **Block** stops the number. **Not a scam** turns the links on and is saved as `trusted`.
- The rules can miss a scam.

### 13. test with made-up texts only

- Rules: `LanesTest`, `DeliveriesTest`, `TripsTest`, `CardDuesTest` and `ScamTest`, written test-first.
- Screens: on the emulator, with `adb emu sms send` from made-up senders such as `AD-SHOPIX-P`, `JM-NOVABK-T`, `JM-SHOPIX-S`.
- Never a real sender's text in a test, a screenshot or a log.

## next

| Version | What |
| --- | --- |
| 0.9.18 | movie and event tickets, boarding gate and delay changes |
| 0.9.19 | a Today card on Activity |
| later | senders outside India: names and short codes, "Reply STOP", other languages |

## rules

- Fixed rules only. The same text always lands in the same lane.
- The person's choice always beats a rule.
- Nothing leaves the phone.
- Show sender IDs as Android gives them. Never shorten `JM-JIONET-S`.

—
if a rule here changes, change this file and its test the same day.
