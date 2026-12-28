# Callion

A privacy-first phone app for Android that replaces the dialer and the SMS app and puts an
on-device spam shield in front of both. Kotlin, Jetpack Compose (Material 3), Hilt, Coroutines/Flow,
Telecom + Telephony APIs, LiteRT, sherpa-onnx (Kokoro/Piper neural voice), SQLCipher + Android Keystore.
No `INTERNET` permission: the app cannot open a socket.

* **Dialer** (start tab): one screen with the T9 keypad over the call history (incoming, outgoing,
  missed). A typed number offers *Create new contact · Add to a contact · Send a message*. Filter
  pills *All · Missed · Voice notes · Contacts · Non-spam · Spam · Recordings*; a voice note plays what
  the caller recorded, and a recording replays the screened conversation aloud from its transcript.
  One tap on Search opens the keyboard, with contacts and call history listed apart. Contacts (create, choose the account, Phone / Email /
  Company toggles, share, favourite) and a Settings hub (Call Assist, General, Advanced, Management).
* **Messages:** full default-SMS app. Threads, unread counts, conversation view, scheduled send,
  delivery reports, notification reply, offline smishing filter, encrypted storage. New message has
  recipient chips and a *+* contact picker with Contacts and Groups tabs (bulk send = one text per
  person). Menu: Edit / Manage, Favourites, Block & filter, Recently deleted (30 days), Settings.
* **Shield:** master toggle, **Scam Guard** (OTP-on-call guard, Check anything, real helplines),
  sensitivity, the three Android roles, today's stats, offline readiness (including the neural voice
  integrity check).
* **Rules:** allow/block lists, number series, AI greeting script, voice style and speed.
* **Vault:** live privacy audit, offline AI call simulator, cryptographic wipe.

> **Package names.** The Play package (application id) is `com.callion.app`. The Kotlin code keeps
> its internal `com.altercall` namespace, which users never see. The app was called "Alter AI"
> before it was renamed for Play; nothing was published under the old id.

## Screens

Rendered from the real `presentation/ui/**` Compose code with `tools/ui-preview`.

| Dialer (start) | Recents | Messages | Conversation | Spam thread |
|---|---|---|---|---|
| ![](docs/screenshots/01_dialer.png) | ![](docs/screenshots/02_recents.png) | ![](docs/screenshots/03_messages.png) | ![](docs/screenshots/04_thread.png) | ![](docs/screenshots/05_thread_spam.png) |

| Shield | Role disclosure | Role fallback | Rules (voice) | Vault and simulator |
|---|---|---|---|---|
| ![](docs/screenshots/07_shield.png) | ![](docs/screenshots/08_role_disclosure.png) | ![](docs/screenshots/09_role_fallback.png) | ![](docs/screenshots/10_rules_full.png) | ![](docs/screenshots/11_vault_simulator.png) |

| Disclosure | SMS setup | Live AI screening | Take over | Incoming |
|---|---|---|---|---|
| ![](docs/screenshots/00_disclosure.png) | ![](docs/screenshots/06_messages_setup.png) | ![](docs/screenshots/12_live_screening.png) | ![](docs/screenshots/13_takeover.png) | ![](docs/screenshots/14_incoming.png) |

New in 1.0.6:

| Edit / Manage | New message | Picker: contacts | Picker: groups | Recently deleted |
|---|---|---|---|---|
| ![](docs/screenshots/16_messages_select.png) | ![](docs/screenshots/17_new_message.png) | ![](docs/screenshots/18_picker_contacts.png) | ![](docs/screenshots/19_picker_groups.png) | ![](docs/screenshots/28_recently_deleted.png) |

| Contacts | Contact | Create contact | Phone settings | Block & filter |
|---|---|---|---|---|
| ![](docs/screenshots/20_contacts.png) | ![](docs/screenshots/22_contact_detail.png) | ![](docs/screenshots/23_new_contact.png) | ![](docs/screenshots/24_settings_full.png) | ![](docs/screenshots/27_block_filter.png) |

New in 1.0.8:

| Caller ID (unknown number) | 1600 service line | Call waiting | On hold + Swap |
|---|---|---|---|
| ![](docs/screenshots/32_unknown_caller_id.png) | ![](docs/screenshots/33_service_line.png) | ![](docs/screenshots/34_call_waiting.png) | ![](docs/screenshots/35_on_hold_swap.png) |

| Conference | Choose SIM | Add call |
|---|---|---|
| ![](docs/screenshots/36_conference.png) | ![](docs/screenshots/37_choose_sim.png) | ![](docs/screenshots/38_one_call_add.png) |

New in 1.0.9 (Scam Guard):

| OTP during a call | Risk in a thread | Code hidden | Report | Check a link |
|---|---|---|---|---|
| ![](docs/screenshots/39_scam_guard_otp.png) | ![](docs/screenshots/40_thread_risk.png) | ![](docs/screenshots/41_thread_code_hidden.png) | ![](docs/screenshots/42_report_sheet.png) | ![](docs/screenshots/43_check_link.png) |

| Check a number | Real helplines | Risk in call history | Live screening risk | Guard on a call |
|---|---|---|---|---|
| ![](docs/screenshots/44_check_number.png) | ![](docs/screenshots/45_helplines.png) | ![](docs/screenshots/46_call_risk.png) | ![](docs/screenshots/47_live_risk.png) | ![](docs/screenshots/48_guard_watching.png) |

New in 1.1.0 (Smart inbox):

| Smart folders + Needs you | Transactions folder | Money | Auto-replies | Edit an auto-reply |
|---|---|---|---|---|
| ![](docs/screenshots/49_smart_inbox.png) | ![](docs/screenshots/50_folder_transactions.png) | ![](docs/screenshots/51_money.png) | ![](docs/screenshots/52_auto_replies.png) | ![](docs/screenshots/53_auto_reply_edit.png) |

New in 1.2.0 (call screen, sequential screening, copilot):

| Call controls + Bluetooth | More menu | Note during a call | Intent badge | Screening off | Call summary |
|---|---|---|---|---|---|
| ![](docs/screenshots/54_call_controls.png) | ![](docs/screenshots/55_call_more_menu.png) | ![](docs/screenshots/56_call_note.png) | ![](docs/screenshots/57_incoming_intent.png) | ![](docs/screenshots/58_shield_screening_off_full.png) | ![](docs/screenshots/59_call_summary_full.png) |

New in 1.3.0 (family safety, Indian scam scripts, Hindi screening, AI receptionist, encrypted backup):

| Family safety | Add a guardian | Scam Guard + family | Scam Guard card | Suggested replies |
|---|---|---|---|---|
| ![](docs/screenshots/60_family_safety.png) | ![](docs/screenshots/61_family_add_guardian.png) | ![](docs/screenshots/62_scam_guard_guardian.png) | ![](docs/screenshots/63_shield_family_link.png) | ![](docs/screenshots/64_quick_replies.png) |

| Check: e-challan .apk | Backup | Backup password | Say for me (live call) | AI receptionist rules |
|---|---|---|---|---|
| ![](docs/screenshots/65_check_echallan_apk.png) | ![](docs/screenshots/66_backup.png) | ![](docs/screenshots/67_backup_password.png) | ![](docs/screenshots/68_call_say_for_me.png) | ![](docs/screenshots/69_receptionist_rules.png) |

New in 1.4.0 (guardian picker, secret vault, font size, voice preview fix):

| Contacts permission off | Secret vault: calls | Secret vault: contacts | Secret vault: apps | Vault tab |
|---|---|---|---|---|
| ![](docs/screenshots/70_guardian_picker_blocked.png) | ![](docs/screenshots/72_secret_vault_calls.png) | ![](docs/screenshots/73_secret_vault_contacts.png) | ![](docs/screenshots/74_secret_vault_apps_empty.png) | ![](docs/screenshots/75_vault_tab.png) |

New in 1.5.0 (screening by mode, family, in-call notes, voice notes):

| Voice note in the call history | Note during a call | Strict and family | Family safety | Choose family |
|---|---|---|---|---|
| ![](docs/screenshots/79_voice_note.png) | ![](docs/screenshots/56_call_note.png) | ![](docs/screenshots/80_strict_family_full.png) | ![](docs/screenshots/60_family_safety.png) | ![](docs/screenshots/81_family_picker.png) |

New in 1.4.1 – 1.4.3 (font size Compact / Standard / Large on Material 3 sizes, full-width one-tap dialer search,
keypad folds away on scroll):

| Font size (Compact) | Font size (Standard, default) | Font size (Large) | Dialer search |
|---|---|---|---|
| ![](docs/screenshots/78_font_size_compact.png) | ![](docs/screenshots/71_font_size.png) | ![](docs/screenshots/76_font_size_large.png) | ![](docs/screenshots/77_dialer_search.png) |

## Architecture

```
:core  (pure Kotlin, JVM-tested)              :app  (Android)
 ├─ domain/   models, E.164, RuleSnapshot,      ├─ security/   KeystoreManager, SqlCipherKeyProvider, SecureScreen,
 │            RoleRequestClassifier             │              BiometricGate, PrivacyAuditor
 ├─ ai/       SpamRiskEngine (calls)            ├─ data/local  calls DB + messages DB (two SQLCipher files, one key)
 │            IntentClassifier                  ├─ data/…      repositories, DataStore settings, purge Worker, wipe
 │            ScreeningStateMachine             ├─ ai/         LiteRtSpamModel, OfflineVoiceScreener, STT, VAD
 ├─ ai/sms/   SmsSpamClassifier, SmsSegments,   ├─ ai/tts/     NeuralTtsEngine, TtsModelStore, HybridVoiceOutput,
 │            MmsNotificationInd                │              PcmStreamPlayer, SherpaBackend (+ sherpa / stub source sets)
 ├─ ai/tts/   TtsTierPolicy, SentenceChunker,   ├─ telecom/    CallScreeningService, InCallService, RoleHelper, …
 │            VoiceCatalog                      ├─ sms/        SMS/MMS receivers, SmsSender, ScheduledSmsWorker,
 └─ security/crypto  AesGcmEnvelope             │              HeadlessSmsSendService, notifications, provider bridge
                                                └─ presentation/ ui/** (pure Compose) + ViewModels, NavHost, role flow
```

* **Decision cores are pure.** `SpamRiskEngine`, `SmsSpamClassifier`, `ScreeningStateMachine`,
  `TtsTierPolicy` and `RoleRequestClassifier` are deterministic functions of their inputs, so every
  decision is unit-tested and replayable.
* **Risk fusion runs in log-odds space** with a human-readable reason per contribution (calls:
  `prior + Σ signals + 0.8·logit(p_model)`; texts: links, shorteners, raw-IP links, risky TLDs,
  lure wording, sender type, contact, "you replied before"). Contacts and allow rules are hard
  allows; block rules are hard blocks.
* **Hot path has no DB I/O.** Rules come from an in-memory snapshot. Mode A has a 3.5 s budget
  inside Telecom's 5 s window and fails open.
* **One dialogue engine, two hosts.** The same `OfflineVoiceScreener` drives real calls and the
  simulator, and both speak through the same `HybridVoiceOutput`.

## Navigation and roles

* Bottom bar, left to right: Messages · Shield · **Dialer** (centre) · Rules · Vault.
  `startDestination = DIALER`, and the selected-tab fallback is also DIALER, so the bottom bar
  highlights Dialer on the first frame (no Shield → Dialer flicker). All five tabs use
  `popUpTo(start){saveState}` + `restoreState`.
* If the app crashes, the next launch shows the stack trace (or, on Android 11+, the native-crash /
  ANR / low-memory exit reason) with a *Copy details* button. It is stored only on the phone.
  On Android 12+ a native crash also shows the tombstone's signal, abort message and backtrace,
  plus the start-up steps (breadcrumbs) that ran before it.
* **Native crash-loop breaker** (`diagnostics/NativeGuard.kt`): loading or running the neural
  voice, LiteRT and opening SQLCipher run inside a guard that leaves a marker file while native code
  runs. If the process dies there (SIGABRT/SIGSEGV), the next launch turns that step off for this
  app version: the voice falls back to Piper or the system voice, spam scoring to rules only.
  One crash at most, never a loop. A new version, or importing a model, gives it another try.
* **sherpa-onnx callback contract**: the JNI looks the TTS callback up as
  `invoke([F)Ljava/lang/Integer;`. Kotlin 2 lambdas don't have that method, which made 1.0.1 abort
  (SIGABRT) on its first synthesis. Always pass `SherpaChunkCallback`, never a lambda.
* The call history lives under the Dialer's keypad (1.0.6 dropped the Keypad / Recents tabs).
  It is Callion's own encrypted log of the calls it handled, incoming and outgoing; the system call
  log is never read. "Recordings" means AI-screened calls with an on-device transcript, which the Play button
  replays in two voices. The one thing ever recorded is a voice note, after the caller has been told
  (see 1.5.0); your own conversations are not recorded, and Android doesn't let a third-party app do it.
* **Call teardown** (`AlterInCallService.endSession` / `teardownAll`): on `STATE_DISCONNECTED` or
  `onCallRemoved`, whichever comes first, the callback is unregistered, the session is dropped,
  the screener and its voice output are released, `CallManager` publishes `null` (idle) so
  `InCallActivity` calls `finishAndRemoveTask()`, and the call and foreground-service
  notifications are cancelled, then cancelled again 750 ms later in case a late `notify` raced the
  first cancel (Android 15 otherwise keeps a dead call notification).
* **Caller names in call notifications** (`CallLabels`, 1.0.7): Android 12+ rejects a call-style notification whose
  caller has no name. Voicemail calls have an empty number, so 1.0.6 crashed when you called voicemail. Every call
  now has a name (Voicemail, Conference call, the contact, the number or "Unknown caller"), and if Android still
  rejects the style, the notification falls back to plain buttons.
* **Several calls at once** (`MultiCall`, 1.0.8): `MultiCall.plan` turns the live Telecom calls into what the
  call screen offers, and is unit-tested on its own.
  * A second incoming call plays the call-waiting tone instead of the ringtone, and offers
    *Decline*, *Hold & answer* (Telecom holds the current call) or *End & answer*.
  * With one call on hold, a bar at the top shows it with *Swap* (`Call.unhold()` on the held call).
  * *Merge* appears when the network allows it (`CAPABILITY_MERGE_CONFERENCE`, or a conferenceable call),
    and uses `Call.conference()` or `mergeConference()`. A conference lists its people with *Private*
    (`splitFromConference`) and *End*, each shown only when the carrier allows it.
  * *Add call* opens the dialer with the first call still live; Telecom holds it when the new call starts.
  * Dual-SIM phones set to "Ask every time" show a *Call using* SIM picker
    (`STATE_SELECT_PHONE_ACCOUNT` → `phoneAccountSelected`).
  * Conference legs are not logged as separate calls, and AI screening never offers these controls.
* **Offline caller ID** (`CallerInfo`, `NumberSeries`, 1.0.8): no server, no lookup, nothing leaves the phone.
  * *Name from your network*: the caller name the carrier sends with the call
    (`Call.Details.callerDisplayName`, CNAP). India's DoT requires it on 4G/5G from November 2026, and other
    carriers send it where they support it. It is shown only when presentation is allowed and it is not just the
    number, and it is saved with the call so Recents shows it too.
  * *Introduced as …*: the name and reason an unknown caller gave the AI on an earlier screened call.
  * *TRAI series*: 1600xx (banks, insurers, government) and 1601xx (other businesses) are labelled as service
    lines and always ring. TRAI forbids tagging or filtering them, so `SpamRiskEngine` allows them before any
    prefix rule (an exact number the user blocked still blocks). 140xx promotional numbers are labelled and
    add to the spam score.
* **Role flow** (`presentation/RoleFlow.kt`, used by Shield and Messages):
  1. `RoleDisclosureDialog` with the exact prominent-disclosure sentence, then "Continue".
  2. `RoleManager.createRequestRoleIntent` through an `ActivityResultLauncher`, timed.
  3. `RoleHelper.classify()`: held → granted; `RESULT_CANCELED` in under 700 ms → the system
     ignored the request (sideloaded/closed-test builds on some Android 14–16 skins, or two prior
     denials); slower cancel → the user declined.
  4. Declined → snackbar with a "Settings" action. Ignored or role unavailable →
     `RoleFallbackDialog` with steps → `Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS` (falls back
     to app details, then Settings).
  5. `LifecycleEventEffect(ON_RESUME)` re-reads `RoleManager.isRoleHeld` so "Set up" flips to
     "Active" when the user comes back from the role sheet or Settings.
* Manifest: `InCallService` with `IN_CALL_SERVICE_UI`/`RINGING` metadata, `CallScreeningService`,
  DIAL (with and without `tel:`) and VIEW `tel:`; for SMS: `SMS_DELIVER` receiver
  (`BROADCAST_SMS`), `WAP_PUSH_DELIVER` receiver (`BROADCAST_WAP_PUSH`), `RESPOND_VIA_MESSAGE`
  service (`SEND_RESPOND_VIA_MESSAGE`) and SENDTO/VIEW for `sms:`/`smsto:`/`mms:`/`mmsto:`.

## Messages

* **Storage.** Messages live only in `messages.db`, a second SQLCipher file that uses the same
  per-install Keystore-wrapped key. They are not written to Android's shared SMS store, which is
  what makes "SMS remain encrypted locally" true. Trade-off: other SMS apps can't see them. Two
  explicit actions bridge that: **Import from Android SMS store** (copies history in, de-duplicated)
  and **Copy to Android SMS store** (copies Callion's messages out before switching apps; those
  copies are protected only by Android's file encryption).
* **Spam.** Every incoming text gets an offline verdict: Clean, Bank · OTP, Suspicious or Spam.
  Bank, OTP and delivery alerts are labelled "transactional" and never auto-filed as spam unless
  they also carry a strong phishing signal; their content is hidden on the lock screen. Spam is
  filed silently (one low-priority summary). Links are never auto-linked. "Mark as spam" also adds
  a block rule for the number, so calls from it are blocked too.
* **Sending.** `SmsManager` multipart with per-part sent/delivered callbacks, a "Sending… / Sent /
  Delivered ✓✓ / Not sent · tap to retry" status, and a GSM-7 / Unicode segment counter.
* **Scheduled send** uses WorkManager (survives reboot, no extra permission). It can run a few
  minutes late in Doze; exact timing would need `SCHEDULE_EXACT_ALARM`, which Play restricts to
  alarm and calendar apps.
* **Notifications** use `MessagingStyle` with inline reply and mark-as-read.

## Scam Guard (1.0.9)

Everything runs on the phone; the app still has no `INTERNET` permission. Code: `core/.../ai/guard`
(pure Kotlin, unit-tested in `ScamGuardTest`) and `app/.../guard`.

* **OTP-on-call guard.** When an OTP, a UPI collect request or a "money debited" alert arrives while
  you're on a call with a number that isn't in your contacts (or up to 3 minutes after it ends),
  the code is masked in the notification and the thread, and a full-screen red warning offers
  *Hang up now*, *Call 1930* and *I asked for this code*. Outgoing calls to a verified bank
  helpline don't trigger it (those IVRs do send OTPs). Toggle: Shield › Scam Guard.
* **Explainable risk index.** One 0 to 99 score from the existing call and SMS models plus a
  tactic detector (authority claim, threat, urgency, secret request, isolation, money request,
  remote access, reward, impersonation) in English, Hinglish and Hindi. Shown as
  "Risk 92/100 · Detected: Authority claim + Threat + Secret request (OTP)" with one recommended
  action, in threads, call history and live AI screening. Log-odds fusion with combination bonuses
  (for example authority + threat, the "digital arrest" pattern).
* **Verified senders and helplines.** A bundled table of bank, payments and government sender IDs,
  official domains and helplines (`VerifiedDirectory`). Numbers were taken only from each
  organisation's own site; where sources disagreed (Axis, Paytm, Google Pay) the number is left out.
  Threads from a known sender ID show "Known sender · Bank"; calls from an official helpline say so.
* **One-tap reporting.** TRAI 1909 (prefilled text in Callion's composer, the user sends it),
  Chakshu (details copied, opens the Sanchar Saathi app or sancharsaathi.gov.in in the browser)
  and 1930 (details copied, dialer opens). Callion sends nothing by itself; a local count is kept.
* **Check anything.** Paste, or *Share › Check with Callion* from any app: a number (your own
  history and rules with it), a link (look-alike brand, cheap TLD, shortener, raw IP, punycode,
  `.apk`; the link is never opened) or a whole message.

## Smart inbox (1.1.0)

All on the phone, from the encrypted `messages.db`; the app still has no `INTERNET` permission. Code:
`core/.../ai/inbox` (pure Kotlin, unit-tested in `SmartInboxTest`) and `app/.../inbox`.

* **Smart folders.** Messages gets Personal, Transactions, OTPs, Updates, Offers and Spam pills next to All,
  Scheduled and Favourites (`InboxCategorizer`). Contacts and threads you've replied to are Personal; codes are
  OTPs; debits, credits, bills, EMIs and balances from business senders are Transactions; deliveries and bookings
  are Updates. Plain marketing (a DLT `-P` header, an opt-out line or sale copy with no scam tactic) goes to Offers
  even when the filter marked it spam, so Spam keeps only the dangerous ones and anything you marked yourself.
  Empty folders are hidden.
* **Money.** Messages › ⋮ › Money (or the card at the top of Transactions) reads bank, card, UPI and wallet texts
  from the last 3 months (`MoneyParser`): spent and received per month, the top 5 payees and every transaction,
  each linking back to its text. It is deliberately conservative: OTPs, payment requests, "will be debited", due
  reminders, failed or reversed payments and "cashback, claim now" lures are not counted. A bank alert and a UPI
  app's note about the same payment count once (`MoneyDedupe`: same amount and direction, different sender, within
  10 minutes).
* **Needs you.** At the top of All: bills, card dues, EMIs, recharges and premiums due today to 3 days ahead
  (`DueParser` reads dates like 13/12/2026, 13-Dec-26 and 5th Jan), and personal texts that have waited 20 hours to
  7 days for a reply (`NudgeEngine`). Each can be dismissed. A daily WorkManager job sends one "Reminders"
  notification around 9 AM (never between 10 PM and 7 AM; private on the lock screen). Switch: Messages › ⋮ ›
  Auto-replies & reminders › Reminders.
* **Auto-replies.** Rules such as *Driving* (weekdays 6 to 7 PM), *In a meeting* and *Sleeping* (overnight), or
  your own: name, message (up to 300 characters), times, days, missed calls and/or texts, contacts only. During a
  rule Callion texts back a missed call (one that rang, not one it screened or blocked) or a text, as a normal SMS
  from your number (`AutoReplier`). `AutoReplyPolicy` keeps it safe: ordinary mobile numbers only (never sender
  IDs, short codes or service numbers), never spam or blocked numbers, contacts only unless you change it, and at
  most one reply per person every 30 minutes. A banner on Messages shows when a rule is on.
* **Schema 4** adds two tables (`auto_reply_rules`, `auto_reply_log`) by AutoMigration 3 → 4; existing messages
  are untouched.

## Screening modes, voice notes, in-call notes, search and text size (1.5.0)

**Who the AI answers** (`core/.../ai/CallPipeline`, `CallPipelineTest`, and whole calls in `InCallServiceTest`):

| Caller | Strict | Balanced (default) | Contacts only |
|---|---|---|---|
| Emergency number, or its call back | rings | rings | rings |
| Family | rings | rings | AI, unless also a saved contact |
| Saved contact | AI | rings | rings |
| Allow list, TRAI 1600/1601 | AI | rings | AI |
| Everyone else, near-certain spam included | AI | AI | AI |
| A number you blocked | declined | declined | declined |

* **Family** is the list in Shield › Family safety › Family (up to 20 people, picked from contacts or typed, landlines
  too) plus the family guardians. A family number whose caller ID the carrier reports as faked goes to the AI.
  Strict with an empty list says so on Shield, with a button to fill it.
* **Intent and spam risk** (`ConnectPolicy`). The number's risk score is weighed with what the caller says. A
  believable reason (delivery, appointment, family) connects below 0.70 risk; from there on the caller is asked for a
  voice note, whatever they claim. Someone who twice doesn't say what they want is connected only in Balanced and only
  below 0.35, or when they are a saved contact. Sales and scams follow the receptionist rules (hang up by default).
* **When the AI can't take a call** (no microphone permission, battery saver, another call in progress), near-certain
  spam is declined and everyone else rings. With only the call-screening role, contacts and family always ring.
* **Upgrades.** Strict used to let contacts ring. A phone where the user picked Strict keeps it with the new meaning;
  where elder mode had picked it, it becomes Contacts only (`ScreeningSchema`), and elder mode now uses that.

**Voice notes** (`ai/voicenote`, `telecom/VoiceNoteKeeper`). Every screened call that isn't connected or ended by a rule
finishes with a request for a voice note: name, reason, how urgent, "it will be recorded". A beep, then up to 60
seconds, ending 4 seconds after the caller stops; hanging up while talking keeps it too. If the AI connects a caller
and nobody picks up for 30 seconds, it goes back to the caller and asks as well.

* Stored as 16 kHz mono µ-law in a `voice_notes` row of the encrypted database, tied to its call and deleted with it;
  levelled first, because it is heard through the loudspeaker. Never a file, never in memory longer than needed.
* A notification says who and how long at once, and gains the text when the phone can recognise it offline (Android 13+
  with an offline language pack). The history row, the Voice notes pill, the opened call and the secret vault have a
  player; *New* stays until it has been played. The vault lock and private numbers apply.
* **It depends on the phone.** The recording goes through the microphone (see Platform constraints 1 and 2). Android
  can hand an ordinary app pure silence during a mobile call. Callion detects that (`SpeechEndpointer.BLOCKED`), never
  files an empty note, rings the user instead and says so on Shield.

**Notes during a call** (`CallNotePanel`). More › Take a note covers the call screen, takes the cursor and opens the
keyboard at once. Saved 300 ms after you stop typing, with the state shown under the field, and once more when the call
ends. Below it: notes from earlier calls, this caller's first (hidden while the phone is locked). Calls with a note of
your own survive the retention clean-up; what the caller said in them does not.

**Dialer search.** Contacts and call history are indexed in memory (`SearchIndex`) and searched off the main thread:
with 10,000 entries the slowest keystroke in `SearchIndexTest` took 13 ms on the build machine. Results are two
sections, or one with the *All · Contacts · Call history* pills.

**Text size.** Every screen, menu, dialog and sheet now goes through one scale (`TextScale`: phone size × preset,
clamped to 0.8–2.0). Elder mode picks Large instead of multiplying on top. The setting carries a schema version
(`FontSizeSchema`), so sizes saved by any earlier version are reset to Standard once.

**Schema 6** of `altercall.db` adds `voice_notes` and `family_members` by AutoMigration 5 → 6 (`CallDatabaseMigrationTest`).

## Call screen, sequential screening and copilot (1.2.0)

Everything here runs on the phone; the app still has no `INTERNET` permission. Code: `core/.../ai/CallPipeline`,
`core/.../ai/IntentPredictor`, `core/.../ai/copilot` (pure Kotlin, unit-tested) and `app/.../telecom`.

* **Call screen.** Mute, Speaker and Hold, then Keypad, Bluetooth and More, stay on screen. Bluetooth moves the
  call to a headset or car kit and shows its name (`CallEndpoint` on Android 14+, `CallAudioState` before); with no
  device connected it opens Bluetooth settings. More holds Add call, View contact or Add to contacts, Take a note,
  Block number (unknown callers, with a confirmation) and Merge when there is no held-call bar. *Record call* is
  listed but switched off with the reason: Android doesn't let a dialer that isn't part of the system record call
  audio, so Callion never pretends to. Merge moved onto the held-call bar next to Swap.
* **Sequential screening.** Every incoming call goes through the same steps, in order, and a step that settles
  the call means the later ones never run (`CallPipeline`):
  (Which caller goes where changed in 1.5.0; the table above is the current one.)
  1. *Identify:* a saved contact rings at once; nothing is scored and nothing of the AI is loaded.
  2. *Switch:* with call screening off, every call rings. Numbers you blocked are still declined.
  3. *Rules:* your block list and near-certain spam are declined; your allow list, trusted series and TRAI
     1600/1601 lines ring; every other caller goes to the AI.
  4. *Readiness:* no microphone permission, battery saver or another call in progress means the call rings
     (fail open).
  5. *Verify:* the neural voice loads while the caller still hears ringing (3.5 s budget, else the system voice),
     the AI asks who is calling and why, then rings you, takes a voice note or hangs up. The voice is freed as soon as
     the AI is done.

  The switch is in Shield (*Screen unknown callers*), Settings › AI call screening and a Quick Settings tile
  (*AI screening*). It needs the spam filter on; turning screening on turns the filter on too. Sensitivity still
  sets how readily spam is declined without the AI and how texts are filtered.
* **Memory.** The neural voice (about 150 to 250 MB) is no longer loaded at app start or when Telecom binds the
  call service. It is loaded only in step 5, without re-running the speed benchmark, and released after the call.
  Previews and the simulator unload it after 60 s idle. Shield shows it as *on standby*.
* **Intent badge.** Before an unknown caller is answered, `IntentPredictor` guesses *Likely delivery*, *Likely bank
  or finance*, *Likely promotional* or *Likely personal* from clues already on the phone: a text in the last 48 h
  that mentions the number (also masked, like 98xxxxx210), the number series, a known helpline, what the caller
  said on an earlier screened call, texts from the number and whether you replied. It shows nothing when the clues
  are weak, and the badge gives the strongest clue.
* **Copilot.** Take a note during a call (More › Take a note); it is saved with the call. After a call with a note
  or an AI-screened part, `CallCopilot` writes a short summary and action items (call back, pay, send, meet,
  delivery, to-do) with times read from the text ("tomorrow at 5 pm", "by the 20th"), shown as a quiet notification
  and in Recents. Each action has *Add to calendar* (the calendar app's own new-event screen, no calendar
  permission) and the summary has *Save to notes* (Android's share sheet). Nothing syncs. For a call the AI flagged
  as a scam, payment actions are dropped and a warning is shown instead.
* **What it reads.** Only the screened part of a call: Android doesn't give a third-party dialer the audio of a
  normal call, so there is no transcript of the conversation after you pick up. Summaries are extractive and
  rule-based in this release; an on-device LLM is planned for the next one.
* **Schema 4** of `altercall.db` (the calls database; `messages.db` has its own numbering) adds `call_records.note` by AutoMigration 3 → 4.

## Family safety, scam scripts, Hindi, receptionist and backup (1.3.0)

Still all on the phone: no `INTERNET`, no new permission, no server. Code: `core/.../ai/guard/FamilyGuardian`,
`core/.../ai/sms/SmsSpamClassifier` (`ScamScript`), `core/.../ai/IntentClassifier`, `core/.../ai/receptionist`,
`core/.../ai/inbox/SmartReplies` and `core/.../backup/BackupCrypto` (pure Kotlin, unit-tested), plus
`app/.../guard/GuardianNotifier` and `app/.../data/backup/BackupManager`.

* **Family safety** (Shield › Scam Guard › Family safety). Up to two guardians (30 since 1.4.0). When Scam Guard warns about a code,
  a UPI request or a debit during a call with an unknown number, Callion texts them from the user's own SIM:
  "Callion: Asha got a one-time code during a call from an unknown number ending 2110 at 6:14 PM. It may be a scam.
  Please call Asha now." Never the code, the message or the full number; at most one text per 10 minutes and five a
  day. The warning screen gets a *Call Rahul (family)* button. *Send a test text* tells the guardian what to expect.
* **Elder mode.** Large text everywhere in Callion, Balanced screening moved to Contacts only (since 1.5.0; Strict before),
  call screening and guardian alerts switched on. Turning it off puts each setting back unless the user
  changed it meanwhile.
* **Indian scam scripts.** `SmsSpamClassifier` (rules version 4) names twelve scripts with a plain reason each:
  e-challan with an `.apk`, TRAI/DoT disconnection, digital arrest, AnyDesk or screen sharing, electricity cut-off,
  parcel on hold, reward points, tax refund links, stock-tips groups, review jobs, no-CIBIL loans and fake 5G/eSIM
  upgrades. A text that warns *about* these scams (bank, police, TRAI, Sanchar Saathi) is not filed as spam. Hindi
  and Hinglish lures count too.
* **Hindi and Hinglish callers.** `IntentClassifier.normalize` used to drop every letter outside a to z, so a Hindi
  transcript read as silence. It now keeps Devanagari, and every caller type has Hinglish and Hindi cues ("parcel
  gate pe hai", "OTP batao", "khata band ho jayega"). A strong money or code demand outweighs family words, which
  is how the "your son is in trouble" scam sounds.
* **AI receptionist** (Rules). Per caller type: ring me, take a message, say a line and hang up (deliveries: "leave
  it at the door / with the guard"), decline, or for scams *keep them busy*: a slow, polite listener for up to about
  three minutes that never shares anything. Family and friends always ring. During screening the call screen offers
  *Say for me* lines picked for what the caller said; the ones that hang up afterwards carry an end-call mark. A new
  outcome, *AI replied*, shows in Recents.
* **Suggested replies.** In a conversation with a person, up to three short replies in English, Hinglish or Hindi
  (gender-neutral), from their last text. Never for codes, banks, businesses or spam. A tap fills the box; nothing is
  sent until Send.
* **Encrypted backup** (Messages › ⋮ › Backup & restore). Texts, favourites, groups, guardians, auto-replies and
  settings in one file, saved and opened with Android's file picker. Format: `CALLIONBK` header (version,
  iterations, salt, IV) used as AES-GCM associated data; PBKDF2-HMAC-SHA256 with 600,000 iterations; AES-256-GCM over
  gzipped JSON. Wrong passwords and other files are refused; restore adds only what is missing.
* **Schema 5** of `messages.db` adds `guardians` and `guardian_alerts` by AutoMigration 4 → 5. `altercall.db` is
  unchanged since 1.2.0.

## Guardian picker, secret vault, font size and voice preview (1.4.0)

Still no `INTERNET` and no new permission. Pure Kotlin, unit-tested in `:core`: `domain/PhoneKey`,
`ai/guard/GuardianPicker`, `security/vault/SecretDialCode`, `security/vault/PrivateNumbers` and `domain/TextSize`.

* **Add guardians from contacts** (Family safety › Add guardians). Opens a searchable, multi-select list of the
  phone's contacts; `READ_CONTACTS` is asked for only here, with a rationale card and an *Open app settings* card
  after a permanent denial. Each number of a contact is its own checkbox with its type (Mobile, Work…). Numbers are
  compared in E.164 form, so a number already saved shows *Already added*, and the same number twice is one row.
  Selected people show as chips; *Add N guardians* saves them in one Room transaction. *Add number manually* stays
  for numbers that aren't contacts. Up to 30 guardians.
* **Voice preview fixed.** 1.2.0 made the neural engine load on demand, but Rules › Preview still waited only
  2.5 s for it and then played the Android system voice, so every voice sounded the same. Preview now waits for the
  chosen voice (loading, stop and cancel states, up to 45 s), plays the exact speaker or shows why it can't (for
  example a Piper voice on a phone with only Kokoro), and caches clips by voice, speed and text. A call that started
  on the system voice switches to the neural voice as soon as it is ready. Debug builds log
  `speak voiceId=… source=… sid=… exact=… cache=hit|miss|bypass` for every utterance.
* **Secret vault.** Vault › Secret vault sets a code of 4 to 12 digits; you open the vault by dialling
  `#<code>#` on Callion's keypad (on the last `#` or on Call). Only an HMAC-SHA256 of a random salt and the code is
  stored, under a key sealed by the Android Keystore. Emergency numbers and carrier codes (`*#06#`, `*#*#…#*#*`,
  `**21*…#`) are refused as codes and never checked. The vault holds private contacts (their calls and texts leave
  Recents, Messages, Contacts and keypad suggestions), private notes and shortcuts to other apps. It uses
  `FLAG_SECURE` and locks when Callion goes to the background, the screen turns off, or *Lock* is tapped. A
  forgotten code is replaced after the phone's screen lock or fingerprint. After five wrong codes in ten minutes,
  codes are not checked for a while.
* **Apps can't be hidden by another app.** Android lets only the launcher, a Work profile or Private space
  (Android 15+) hide an app. The vault's app list is shortcuts only, and says so.
* **Clearer Vault tab and receptionist rules.** The privacy check is a plain list (data sent, internet, SMS,
  call log, key storage, retention) instead of raw values. Rules show one card per caller type with an icon, the
  current choice and a one-line explanation of each option.
* **Font size** (Settings › Font size, also under Accessibility): Compact, Standard or Large with a live preview,
  applied at once to every Callion screen on top of the system font size, and multiplied by elder mode. The type
  scale was rebalanced (body 14 to 15 sp, list titles 15 sp, secondary 12.5 sp, labels 11 to 12 sp, titles 18 to
  20 sp).
* **Schema 5** of `altercall.db` adds `vault_numbers`, `vault_notes` and `vault_apps` by AutoMigration 4 → 5.

## Font size, dialer search and keypad (1.4.1 – 1.4.3)

* **Font size (1.4.3).** Each preset multiplies the type scale in `Theme.kt` (`domain/TextSize.kt`), which is written
  at the Standard size in Material 3 mobile proportions, in sp, so the phone's font size and density still apply:

  | Preset | Scale | Body / list titles | Screen titles | Captions |
  |---|---|---|---|---|
  | Compact | 0.9× | 13.5 sp | 18 sp | ≈11 sp |
  | Standard (default) | 1.0× | 15 sp | 20 sp (18 sp sub-screens) | 12–12.5 sp |
  | Large | 1.2× | 18 sp | 24 sp | ≈15 sp |

  1.4.1 and 1.4.2 had shrunk every tier twice (Compact 0.85×, Standard 0.92×, Large 1.0×, Compact as default), so 1.4.3
  starts every install again at Standard: a one-time DataStore migration deletes the older values before the first read (since 1.5.0 by schema version,
  `data/prefs/FontSizeSchema`). A choice made after that is kept across restarts and updates. A value that can't be read is Standard; a
  settings file DataStore can't parse is replaced by empty settings (`ReplaceFileCorruptionHandler`) and a failed read
  gives the defaults, instead of a crash. Changing the size rescales every screen at once (only `LocalDensity`'s
  font scale changes). Since 1.5.0 elder mode picks Large instead of adding 20 % on top. Segmented choices (font size, retention…)
  tell TalkBack which one is selected.
* **Dialer search** is a full-width pill while open: the three-dot menu steps aside (it's back when search closes),
  and the hint "Search calls & contacts" and the input stay on one line, ending in "…" rather than wrapping on a
  narrow phone with a large font. Since 1.4.3 one tap on Search is enough: the field takes focus and the keyboard
  opens after the first frame; the arrow or Back closes it, clearing focus and hiding the keyboard. Messages search
  is unchanged.
* **Keypad folds away on scroll.** The first vertical drag of the call history hides the keypad (250 ms slide and
  fade); the call history's bottom padding moves with it so the list doesn't jump. The dial-pad button brings it
  back. Only the finger counts, not a fling still running or a sideways swipe.

## Neural voice (Kokoro / Piper via sherpa-onnx)

* `NeuralTtsEngine` wraps sherpa-onnx `OfflineTts` on one dedicated thread. Since 1.2.0 it loads on demand:
  for a call, while the caller still hears ringing (`loadForCall`), and it is released when the AI is done. Before
  1.2.0 it was pre-warmed at app start and kept in memory.
* **Tier policy:** Kokoro-82M (int8) if it is installed, passes SHA-256 verification and its
  measured real-time factor is ≤ 0.8; otherwise Piper VITS (`en_GB-vctk-medium`, 109 speakers); otherwise the Android
  system voice as a **silent** fallback. Low-RAM phones (< 3 GB) prefer Piper. RTF is benchmarked
  once per model and app version.
* **Streaming:** text is split into sentences (the first one short), each chunk is synthesised
  while the previous one plays, and float PCM streams into an `AudioTrack` with
  `USAGE_VOICE_COMMUNICATION` on calls and `USAGE_ASSISTANT` in the simulator and preview.
* **Voices:** Rules › Voice style & speed offers Kokoro Heart (default), Bella, Nicole, Sarah,
  Michael, Adam, Emma, Isabella, George, Lewis and the Piper fallback; speed 0.75–1.35×; "Preview"
  plays the greeting, "Simulator" opens it in the Vault call simulator. The robotic system voice is not selectable.
  `VoiceRouting` maps a chip onto whichever engine is loaded: with Kokoro, the chip's own speaker,
  phonemised per call in its accent (`en-us`, or `en-gb-x-rp` for the British voices: espeak-ng has
  no voice named `en-gb`, and asking sherpa for one aborts the process); with Piper, the VCTK speaker
  of the same accent and gender that the Piper manifest's `voice_map` assigns to the chip
  (`tools/make_tts_manifest.py`), pace-matched to Kokoro. Rules shows what the chip plays as.
* **Integrity:** each model directory carries a `manifest.json` with the size and SHA-256 of every
  file. A missing or modified file marks the model corrupt and the Shield readiness row turns red.

### Getting the engine and models in (never at runtime)

```bash
tools/fetch_tts_models.sh   # on a dev/CI machine: sherpa-onnx AAR + Kokoro int8 + Piper VCTK (109 speakers)
```

| Build | Command | Where the models go |
|---|---|---|
| Play (AAB) | `./gradlew :app:bundleRelease` | `tts_assets` **fast-follow asset pack** (1.2.0): Play installs the lean app, then downloads the pack right after on its own. The Play Store app does the transfer (`VoicePack` only finds the files); Callion has no INTERNET permission. The system voice is used until it lands |
| Sideload APK | `./gradlew :app:assembleDebug -PbundleTtsModels=true -Pabis=arm64-v8a` | inside the APK's assets |
| Test phone, small APK | `./gradlew :app:assembleDebug`, then Rules › *Import voice model (.zip)* with `build/tts-import/kokoro.zip` | copied into app-private storage after SHA-256 verification |
| No models | plain build | stub backend; the app speaks with the system voice |

**Size impact (measured with sherpa-onnx 1.12.40):** sherpa-onnx + ONNX Runtime native libraries
add about 35 MB for arm64-v8a (25–41 MB per ABI). Kokoro int8 multi-language v1.0 is about 190 MB
with its espeak-ng data, lexicons and jieba dictionary; Piper `en_GB-vctk-medium` is about 95 MB with its
espeak-ng data (it replaced the one-speaker `amy-low`, 81 MB, in 1.0.3 so every voice chip has its own fallback speaker). A Play asset pack keeps this out of the base APK; for sideloading,
`-Pabis=arm64-v8a` keeps only one ABI.

| Debug APK | Size |
|---|---|
| `./gradlew :app:assembleDebug` (all four ABIs, no models) | 251 MB |
| `./gradlew :app:assembleDebug -PbundleTtsModels=true -Pabis=arm64-v8a` | 349 MB |

Debug APKs are not minified, so about 65 MB of each is dex (mostly `material-icons-extended`);
a release build with R8 drops most of that.

## Platform constraints

These are Android platform limits on stock, non-rooted devices for any app that is not a
privileged system app. The code works within them and does not fake around them.

1. **No call-uplink injection or downlink capture.** Writing TTS into the uplink, or reading
   caller audio from the modem, needs `CAPTURE_AUDIO_OUTPUT` or
   `AudioSource.VOICE_CALL`/`VOICE_DOWNLINK`. Those are signature|privileged permissions.
   Google's Pixel Call Screen uses privileged platform hooks. A Play-distributed app cannot.
2. **What Callion does instead is an acoustic bridge** (`telecom/CallAudioRouter.kt`):
   * The call is routed to the loudspeaker.
   * TTS plays as `USAGE_VOICE_COMMUNICATION`, and the device mic carries it to the caller.
   * Local STT hears the caller through the speaker and mic.
   * Consequence: **the uplink mic must be open while the AI speaks and listens**, so room
     sound can reach the caller during those turns. The spec's "mute the mic so the caller
     can't hear the room" is applied at every other moment: answer, thinking, and holding for
     the user.
   * `InCallService.setMuted(true)` is a global mic mute on most devices. It would also
     silence our own recogniser, so the mic cannot be muted *while* listening.
   * Platform AEC/NS on the voice path can attenuate TTS on some OEM builds. Test on your
     target devices.
3. **`SpeechRecognizer` cannot consume call audio directly.** It records from the mic.
   * On API 31+ the app uses `createOnDeviceSpeechRecognizer` when available, otherwise
     `EXTRA_PREFER_OFFLINE`.
   * With no offline language pack, it falls back to an energy-based VAD. Dead-air and
     "a human spoke" are still detected, but there is no transcript, so the caller counts as
     vague: connected or asked for a voice note by risk and mode (1.5.0).
4. **Mode A cannot hold a conversation.** `CallScreeningService` can only allow, silence,
   reject or skip notification. AI conversation requires Mode B (`ROLE_DIALER`).
5. **Background mic access** is covered by the `phoneCall|microphone` foreground service,
   which Android permits only for the default dialer, and by InCallService's
   background-activity-start exemption. Validate this on Android 14 to 16 devices, because
   OEM behaviour varies.
6. **Call waiting is never auto-answered.** Answering would put the user's active call on hold.
   The second call plays the call-waiting tone and waits for *Hold & answer* or *End & answer*.
7. **Default SMS app duties.** As the SMS role holder Callion receives `SMS_DELIVER`, must handle
   "respond via message" and `SENDTO`, and Android no longer writes our sent messages to its
   shared store. Callion keeps all of them in its own encrypted database instead (see Messages).
8. **MMS is not downloaded yet.** The `WAP_PUSH_DELIVER` notification is decoded and shown as a
   placeholder ("Picture / group message"), so nothing vanishes silently, but the picture or group
   text itself is not fetched. Downloading needs `SmsManager.downloadMultimediaMessage` plus an
   M-Retrieve.conf parser; that is the next piece of work. Until then, don't make Callion the SMS
   app on a phone that relies on group MMS.
9. **SMS permissions come from the role, not a prompt.** `READ_SMS`/`RECEIVE_SMS`/`SEND_SMS`/
   `RECEIVE_MMS`/`RECEIVE_WAP_PUSH` must be *declared* (the role can only grant declared
   permissions). They are granted when the user picks Callion as SMS app and revoked when they
   pick another. The app never calls `requestPermissions` for them.
10. **No recording of your conversations and no call-audio noise filter.** Both need the call's audio stream
    (`AudioSource.VOICE_CALL`/`VOICE_DOWNLINK`, `CAPTURE_AUDIO_OUTPUT`), which only the phone maker's own dialer
    gets. Play bans the accessibility-service workaround. Noise suppression on calls is done by the phone's
    voice hardware already. ("Recordings" in Recents are the on-device transcripts of AI-screened calls.)
    A **voice note** (1.5.0) is what a caller records for the AI, through the loudspeaker and microphone. Android's
    [Sharing audio input](https://developer.android.com/media/platform/sharing-audio-input) page lists only
    accessibility services and privileged apps as able to capture audio during a call, so some phones will give
    Callion silence. It is then treated as "can't hear", never as "said nothing". **Test it on your own phone.**
11. **No online caller-name lookup.** A Truecaller-style directory needs a server, the `INTERNET` permission
    (which the manifest strips) and a new Data safety declaration. Callion's caller ID stays offline.

## On-device model (placeholder)

`app/src/main/assets/spam_model.tflite` is a 2.6 KB LiteRT MLP with 14 metadata features
(`core/.../FeatureExtractor.kt`). **It was trained on synthetic data** by
`tools/train_spam_model.py`: AUC 0.926 on a synthetic holdout, with exact TFLite/Keras parity.
It encodes the same priors as the rules. It is a wiring and shape placeholder, not a production
classifier.

To replace it:
1. Swap `simulate()` for real labelled features.
2. Keep `FEATURE_NAMES` and `FEATURE_VERSION` in sync with `FeatureExtractor`.
3. Retrain.

The app refuses to load a model whose feature contract mismatches (`LiteRtSpamModel.Status.CONTRACT_MISMATCH`)
and scores with rules only.

The transcript intent classifier (`IntentClassifier`) is a weighted, word-boundary-aware
lexicon with a softmax and a rejection class. It has a `TextIntentModel` hook for a learned
text model.

## Security

* **SQLCipher key:**
  * A 256-bit `SecureRandom` key is generated on first launch.
  * It is sealed with AES-256-GCM by a non-exportable AndroidKeyStore key (StrongBox, falling
    back to TEE).
  * The envelope is versioned with a fresh IV and purpose-bound AAD, and stored in a
    dedicated DataStore file. `EncryptedSharedPreferences` is not used.
  * The key is passed in raw-key form `x'…'`, which skips SQLCipher's 256k-iteration PBKDF2.
    The PBKDF2 adds nothing for a full-entropy key and would cost hundreds of ms inside
    Telecom's deadline.
  * Intermediate key copies are zeroed. SQLCipher keeps one copy for connection-pool reopen.
* **Lock-screen access:** `setUserAuthenticationRequired(false)` and
  `setUnlockedDeviceRequired(false)` are set so screening works on a locked, ringing phone.
  Viewing transcripts can be gated by `BiometricPrompt`.
* **Screen protection:** `FLAG_SECURE` (ref-counted) is applied on Messages, every conversation,
  Dialer › Recents (transcripts), Vault and the in-call screens.
* **Cryptographic wipe:** destroys the Keystore key **first**, which makes both databases (calls
  and messages), their WAL files and any flash-remapped blocks unrecoverable. It then deletes the files.
* **Network isolation:**
  * No `INTERNET` permission, so `socket()` is denied for the UID.
  * Library-merged network permissions are stripped with `tools:node="remove"`.
  * Cleartext is disabled and system CAs are the only trust anchors.
  * The Vault shows the kernel's per-UID `TrafficStats` counters, a measured "0 bytes", not a
    hard-coded one.
  * CI fails if `INTERNET` or call-log permissions appear in the merged manifest, or if SMS
    permissions appear without the ROLE_SMS components.
* **Backups:** `allowBackup=false`, and the data-extraction rules exclude everything.

## Build

```bash
# Android build (needs Android SDK 36 + Google Maven)
./gradlew :core:test :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
# APK -> app/build/outputs/apk/debug/app-debug.apk

# With the neural voice (see "Getting the engine and models in")
tools/fetch_tts_models.sh && ./gradlew :app:assembleDebug -PbundleTtsModels=true -Pabis=arm64-v8a

# Signed Play bundle for internal testing (models in the fast-follow asset pack).
# Upload key via ALTERCALL_KEYSTORE / _KEYSTORE_PASSWORD / _KEY_ALIAS / _KEY_PASSWORD;
# see docs/PLAY_CONSOLE.md › "Internal testing: first upload".
./gradlew :app:bundleRelease -PversionCode=1 -PversionName=1.0.0

# Verification builds that need only Maven Central
gradle -p tools/verify-core :core:test
gradle -p tools/verify-android-subset test
gradle -p tools/ui-preview run            # re-renders docs/screenshots

# Retrain the placeholder call-spam model
python -m venv .venv && .venv/bin/pip install tensorflow-cpu numpy
.venv/bin/python tools/train_spam_model.py
```

## Play Store

Data safety answers, the SMS and Phone permission declarations, the foreground-service text and a
release checklist are in [`docs/PLAY_CONSOLE.md`](docs/PLAY_CONSOLE.md). Short version: nothing is
collected as Play defines it (everything stays on the device); SMS permissions are used only as the
default SMS handler; call-log permissions are not declared; a prominent disclosure precedes every
permission and role request.
