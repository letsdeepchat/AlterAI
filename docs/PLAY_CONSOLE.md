# Google Play Console: submission answers for Callion

These answers match the code in this repository as of v1.0.0. If you add `INTERNET`, any SDK,
or any off-device processing, they stop being true. Re-check them before every release.

## 0. Internal testing: first upload

Sideloaded APKs that declare SMS permissions are blocked by Play Protect ("App blocked to protect
your device") when they are opened from Drive, a browser, a chat app or a file manager. Installing
through a Play testing track avoids that. (For a quick check on your own phone, `adb install` from
a computer is not blocked either.)

### Build the signed bundle

```bash
tools/fetch_tts_models.sh                       # once: sherpa-onnx AAR + Kokoro/Piper into tts_assets/
export ALTERCALL_KEYSTORE=/path/to/alter-ai-upload.jks
export ALTERCALL_KEY_ALIAS=upload
export ALTERCALL_KEYSTORE_PASSWORD='…'  ALTERCALL_KEY_PASSWORD='…'   # same value for a PKCS12 keystore
./gradlew :app:bundleRelease -PversionCode=1 -PversionName=1.0.0
# -> app/build/outputs/bundle/release/app-release.aab
```

* R8 is on. The models go in the `tts_assets` **fast-follow** asset pack (1.2.0; install-time before). Play
  installs the app first and downloads the pack right after, on its own. The Play Store app does that download;
  Callion itself never downloads anything and has no `INTERNET` permission. Until the pack lands, the AI uses the
  system voice.
* Play splits the bundle per ABI, screen density and language. For a typical arm64 phone the
  download is about 220 MB: the voice pack is about 270 MB installed, the arm64 code split about 45 MB.
  Limits are 200 MB for the base module and 1.5 GB per asset pack, counted as compressed download.
* Every later upload needs a higher `-PversionCode`.
* All native libraries are 16 KB page-aligned, which Play requires for apps targeting Android 15+.

### Upload key

The keystore is your **upload key**. Play App Signing (on by default for new apps) re-signs the app
with a Google-held app signing key, so testers never see the upload key.

* Keep the `.jks` and its password out of git (`*.jks` and `*.keystore` are in `.gitignore`).
* Back up both in a password manager or another safe place. If the upload key is lost, the account
  owner can ask for an upload key reset in Play Console › Test and release › App integrity, using
  `upload_certificate.pem` from a new key. It is slow, so a backup is better.

### Play Console steps

1. **Create app:** Home › Create app. Name "Callion", default language English, App, Free. Accept
   the declarations. The package name `com.callion.app` is set by the first upload and can never change.
2. **Testers:** Test and release › Testing › Internal testing › Testers tab › Create email list.
   Add up to 100 Google accounts, including the one signed in to your phone. Save.
3. **Release:** Internal testing › Create new release. Keep "Google-generated app signing key" when
   asked. Upload `app-release.aab`. Release name `1.0.0 (1)`, short release notes. Next.
4. **Fix what the review page lists.** For this app expect:
   * *Sensitive permissions*: the SMS **Permissions Declaration Form** (section 2a below).
   * *Foreground service permissions*: phoneCall and microphone (section 2 text, with a video).
   * *Full-screen intent*: choose "Calling".
   * *App content*: privacy policy URL, ads (No), app access, target audience, data safety
     (section 1). Play does not ask for a store listing before an internal test.
5. **Roll out** to internal testing. Play can review the SMS declaration before testers get the
   build; allow a few days for the first one.
6. **Install:** Testers tab › "Copy link". Open it on the phone, signed in to a tester account,
   tap *Accept invite*, then *Download it on Google Play*. Play installs the app, then the voice pack straight after
   (Shield › Offline readiness shows the download until it is done).
7. **After install:** open Callion, tap *I understand, continue*, then on Shield tap *Set up* next
   to "Default Phone app" and "Default SMS app". The Offline readiness card's "Neural voice engine
   (Kokoro/Piper)" row shows "Kokoro-82M · ready" once the pack has been verified.

Internal testing has no minimum tester count or test period. Those (12 testers for 14 days on a
closed track) only apply before the first production release on new personal developer accounts.

## 1. Data safety form

Play's definition: data that is only processed on the device and never sent off it is **not
"collected"** (Play Console Help, *Provide information for Google Play's Data safety section*,
"Data that doesn't need to be disclosed: ... processed only on device"). Callion has no
`INTERNET` permission, so nothing can leave the device by construction.

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **No** |
| (Form ends here; the store listing shows) | "No data collected" · "No data shared with third parties" |

You still need these elsewhere in App content:

- **Privacy policy URL:** required because the app uses sensitive permissions
  (`READ_CONTACTS`, `RECORD_AUDIO`, and SMS through the default-SMS role). Host a page that says everything in section 4 below.
- **Ads:** "No, my app does not contain ads".
- **App access:** "All functionality is available without special access" (no login).
- **Target audience:** 18+ (avoids Families policy review of a call-handling app).
- **Data deletion:** not applicable because nothing is collected. In-app, Vault › "Wipe everything" does a cryptographic erase.

## 2. Sensitive permissions and declarations

| Permission / API | Declared? | Play declaration needed |
|---|---|---|
| `READ_SMS` / `RECEIVE_SMS` / `SEND_SMS` / `RECEIVE_MMS` / `RECEIVE_WAP_PUSH` | Yes, **granted only by `ROLE_SMS`** (never requested at runtime) | **Permissions Declaration Form → SMS: "Default SMS handler"** (text below) |
| `READ_CALL_LOG` / `WRITE_CALL_LOG` / `PROCESS_OUTGOING_CALLS` | **No** (stripped) | None. The app keeps its own encrypted log and never reads the system call log |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `AD_ID` | **No** (stripped) | None |
| `READ_CONTACTS` | Yes | Prominent disclosure (in-app, before the request) |
| `WRITE_CONTACTS` (1.0.6) | Yes | None. A normal runtime permission, asked for only when the user taps Save on *Create contact*, picks a contact in *Add to a contact*, or taps *Add to favorites*. Callion writes to Android's contacts and keeps no copy |
| `RECORD_AUDIO` | Yes | Prominent disclosure (in-app, before the request) |
| `CALL_PHONE` | Yes | Requested only when the user taps Call in the Dialer |
| `USE_FULL_SCREEN_INTENT` | Yes | **Full-screen intent declaration → "Calling"**. Auto-granted only to calling apps on Android 14+ |
| `FOREGROUND_SERVICE_PHONE_CALL` | Yes | **Foreground service declaration** (text below) |
| `FOREGROUND_SERVICE_MICROPHONE` | Yes | **Foreground service declaration** (text below) |
| `FOREGROUND_SERVICE_DATA_SYNC` (1.2.0) | Yes, **added by Google's Play asset delivery library** for its own `ExtractionForegroundService` (disabled until Play needs it) | If Play Console asks: **Foreground service declaration → dataSync** (text below) |
| `RoleManager.ROLE_CALL_SCREENING` | Requested | None (no restricted permission) |
| `RoleManager.ROLE_DIALER` | Requested | None, but the app must act as a real dialer: it handles `ACTION_DIAL` and has a full in-call UI |
| `RoleManager.ROLE_SMS` | Requested | Covered by the SMS declaration. The app must be a complete SMS app: it handles `SMS_DELIVER`, `WAP_PUSH_DELIVER`, `RESPOND_VIA_MESSAGE` and `SENDTO` |

1.0.8 adds no permission and no declaration. Call waiting, hold, swap, merge, conference and the SIM picker use the
`InCallService` that the dialer role already grants, and the caller ID (network caller name, TRAI 1600/1601/140
series, "introduced as") is read from the call itself and the app's own database. The Data safety answers above
stay the same.

1.0.9 (Scam Guard) adds no permission and no declaration either, and the Data safety answers stay the same:
nothing is collected or shared by the app. What changed in the manifest:

* a second full-screen activity (`ScamGuardActivity`, not exported) for the OTP-on-call warning. It uses the
  `USE_FULL_SCREEN_INTENT` permission that calling apps already hold, for the same "Calling" use: it only fires
  while a call is in progress or just ended;
* a `<queries>` entry for the government Sanchar Saathi app (`com.dot.app.sancharsaathi`), so *Report › Chakshu*
  can open it. Package visibility for one named package needs no declaration;
* a `SEND text/plain` intent filter labelled "Check with Callion", so a text or link can be shared to the app
  and checked on the phone.

Reports to TRAI 1909, Chakshu and 1930 are made by the user: Callion fills in an SMS draft, copies details to the
clipboard or opens the dialer, and the user sends them. That is user-initiated sharing with a destination the
user picks, which the Data safety form does not count as the app sharing data.

1.2.0 (call screen, sequential screening, copilot) adds:

* **Google's Play asset delivery library** (`com.google.android.play:asset-delivery-ktx`), so the voice models can
  be a fast-follow pack. It talks to the Play Store app on the phone over IPC to find the pack; it adds no
  `INTERNET` permission (the manifest still strips it and CI checks the merged manifest). It does bring
  `FOREGROUND_SERVICE_DATA_SYNC` (see the table) plus `WAKE_LOCK` and `RECEIVE_BOOT_COMPLETED` through WorkManager,
  which the app already used. Check its entry in Google's Play SDK Index before you fill in Data safety; Callion
  itself still collects and shares nothing.
* a **Quick Settings tile** (`ScreeningTileService`, `BIND_QUICK_SETTINGS_TILE`) for the call-screening switch. No
  declaration.
* *Add to calendar* opens the calendar app's own new-event screen (`ACTION_INSERT`), and *Save to notes* opens
  Android's share sheet. No calendar permission; nothing is written without the user saving it in that app.
* call notes, stored in the encrypted calls database (schema 4). The privacy policy line is in section 4.

1.3.0 (family safety, Indian scam scripts, Hindi screening, AI receptionist, encrypted backup) adds **no permission,
no SDK and no declaration**, and the manifest is unchanged. The Data safety answers stay the same: nothing is
collected or shared by the app. Three things to know:

* **Family guardian texts are SMS sent from the user's number** with the `SEND_SMS` permission the SMS role already
  grants. They go only to the one or two people the user adds in Shield › Scam Guard › Family safety, only after
  Scam Guard has warned about a code, a payment request or a debit during a call with an unknown number, at most one
  every 10 minutes and five a day. They never contain the code, the message or the full caller number. The SMS
  declaration text below now mentions them.
* **Encrypted backup** writes one file through Android's own file picker (Storage Access Framework), to a place the
  user picks, and reads one back the same way. No storage permission, nothing sent anywhere. The file is sealed
  with a password only the user knows (PBKDF2-SHA256, AES-256-GCM); Callion keeps no copy of the password. Moving a
  backup off the phone is something the user does themselves, which the Data safety form does not count as the
  app sharing data.
* **AI receptionist replies** are spoken to the caller by the same on-device voice that already screens calls. The
  "keep them busy" option for scam callers only ever says scripted filler lines and never shares anything.

1.4.0 (guardian picker, secret vault, font size, voice preview fix) adds **no permission, no SDK and no
declaration**. The Data safety answers stay the same: nothing is collected or shared by the app. What changed:

* **`<queries>` gains a launcher intent** (`ACTION_MAIN` with `CATEGORY_LAUNCHER`), so Vault › Secret vault › Apps
  can list the apps that have a launcher icon and open the ones the user pins as shortcuts. This is intent-based
  package visibility, not `QUERY_ALL_PACKAGES`, so the Package visibility declaration is not needed. The list stays
  on the phone. Callion does not hide, lock or block other apps, and the screen says that Android only lets the
  launcher, a Work profile or Private space hide apps.
* **Guardian picker** reads contacts with the `READ_CONTACTS` permission the app already had. The permission is now
  asked for on the *Add guardians* screen, when the user opens it, with a rationale and an *Open app settings* path
  after a permanent denial. Up to 30 guardians (was two); the alert limits are unchanged.
* **Secret vault.** The user's vault code is never stored, only a salted HMAC-SHA256 under a key sealed by the
  Android Keystore. The dialer checks it only on Callion's own keypad, and never for emergency numbers or carrier
  (USSD/MMI) codes. Private numbers, private notes and pinned apps are kept in the encrypted calls database
  (schema 5). Calls and texts with private numbers stay where they were and are only left out of the normal lists.
  The vault screen sets `FLAG_SECURE`. A forgotten code is reset after `BiometricPrompt` (fingerprint, face or the
  screen lock), which the app already used.
* **Font size** is a setting in the app's own DataStore.

1.5.0 (screening modes, voice notes, in-call notes) adds **no permission, no SDK and no new declaration**, and the Data
safety answers stay the same: nothing is collected or shared by the app. Two texts change, so update them in Play
Console before you roll this version out:

* **The microphone foreground service text below.** The app now stores one kind of audio: the voice note a caller leaves
  after the AI has asked for it and said that it is recorded. It is stored only on the phone, in the encrypted calls
  database.
* **The privacy policy** (section 4, points 1, 4 and 11).

Voice notes are recorded through the microphone while the caller is on the loudspeaker. Callion does not use the
Accessibility API and does not record the user's own conversations. In some places recording a call needs everyone's
consent; the prompt tells the caller before the beep, and the user can switch the AI off or pick another reply in Rules.

1.1.0 (Smart inbox) adds no permission and no declaration, and the Data safety answers stay the same. Smart
folders, the money inbox, bill reminders and auto-replies all work on the phone from messages Callion already stores.
Two things to keep in mind:

* **Auto-replies send SMS** with the `SEND_SMS` permission the SMS role already grants, only when the user has
  created and switched on a rule, only during the times they chose, and only to the person who just called or
  texted. This is part of being the default SMS handler; the declaration text below now mentions it.
* **Financial information.** The Money screen reads amounts from bank and UPI texts *on the device*. Nothing is
  collected or sent, so the Data safety form still says no collection. The privacy policy should say so in one line
  (see section 4).

A daily reminder uses WorkManager with the existing `RECEIVE_BOOT_COMPLETED`; no exact alarm is needed.

### SMS permissions declaration text

Core functionality: **Default SMS handler**.

> Callion is a complete replacement for the phone's messaging app. When the user chooses it as
> the default SMS app, it receives, displays, stores, sends and schedules text messages, shows
> delivery status, and replies from notifications. Every incoming message is checked on the
> device by an offline spam classifier, and messages judged as spam or phishing are filed in a
> separate Spam view. It also sorts texts into folders, shows bank and UPI payments and bills due from those
> texts, and, only when the user sets up an auto-reply rule (for example "Driving, 6 to 7 PM"), texts back a
> person who called or messaged during that time. If the user adds family guardians, it texts them to call the user
> when a one-time code or payment request arrives during a call with an unknown number; the code itself is never
> sent. Messages are stored only on the device in an encrypted database; the app
> has no internet permission, so no message content can leave the device. The SMS permissions
> are used only while Callion holds the default SMS role and are never requested otherwise.

Record a 30 to 60 second video: Shield › Default SMS app › disclosure → Android role sheet →
Messages list with unread counts → open a thread and send → a spam text arriving in the Spam pill.
Play reviewers reject SMS declarations whose video does not show the app *as* the default handler.

### 2a. Permissions Declaration Form: answers

Play Console › App content › **Sensitive app permissions** › SMS and Call Log permissions. The field
labels in Play Console can differ slightly from these; the answers stay the same.

| Form question | Answer |
|---|---|
| Permissions your app uses | SMS: `READ_SMS`, `RECEIVE_SMS`, `SEND_SMS`, `RECEIVE_MMS`, `RECEIVE_WAP_PUSH`. Call Log: **none** |
| Core functionality | **Default SMS handler** |
| Does the app become the default SMS handler before using these permissions? | **Yes.** They are granted by `ROLE_SMS` and never requested at runtime |
| Describe how the app uses the permissions | The "SMS permissions declaration text" above |
| Video | Link to the 30 to 60 second video above (YouTube unlisted or a Drive link anyone can view) |
| Instructions for reviewers | "Open the app, tap *I understand, continue*, then on the Shield tab tap *Set up* next to Default SMS app and pick Callion in the Android dialog. Messages then lists, sends and receives texts. No login is needed." |

**Why there is no Call Log declaration, even though Callion is a dialer:** the default Phone role
does not need `READ_CALL_LOG` or `WRITE_CALL_LOG`. Callion keeps its own encrypted call history
(Dialer › Recents) from the calls it handles, and the manifest strips both Call Log permissions and
`PROCESS_OUTGOING_CALLS`. So the Call Log part of the form stays empty. If a future version reads
the system call log, add `READ_CALL_LOG`, declare it here as **Default Phone handler**, and update
this file.

`ROLE_DIALER` and `ROLE_CALL_SCREENING` themselves need no declaration form. The dialer role only
needs the app to be a real dialer (it handles `ACTION_DIAL` and has a full in-call UI), which the
reviewer sees in the video.

### Foreground service declaration text

> **phoneCall:** While Callion is the user's default phone app, it answers an unknown or
> suspected-spam caller on the user's behalf, speaks a greeting, and decides whether to ring the
> user. The phoneCall foreground service runs only for the duration of that live call, and
> shows an ongoing CallStyle notification with "Take over" and "Hang up" actions. It stops when
> the call is handed to the user or ends.
>
> **microphone:** During that same live call, the device microphone is used for on-device
> speech recognition of the caller's reply. If the caller isn't connected, the service tells them that they can
> leave a recorded voice note and records it for up to 60 seconds. The voice note is stored only on the device, in
> an encrypted database, for the user to play back; no audio is ever transmitted. The service is
> user-visible through the call notification. It stops when the call is handed over or ends.

Record a 30 to 60 second video: incoming unknown call → notification "AI screening …" → live
transcript → the caller leaves a voice note → it plays in the call history. Upload it with the declaration.

> **dataSync (1.2.0, only if Play Console asks):** Callion's offline voice models are delivered as a Google Play
> fast-follow asset pack. Google's Play asset delivery library declares a dataSync foreground service that the Play
> Store can start to move that pack into the app's private storage after install or update. Callion's own code never
> starts it, downloads nothing itself and has no internet permission.

## 3. Prominent disclosure: where it lives

`presentation/ui/screens/DisclosureAndScaffold.kt › ProminentDisclosure`, gated in
`MainActivity`. It is a full-screen, in-app screen with an affirmative "I understand, continue"
button. It is shown **before** any runtime permission prompt. In addition,
`RoleDisclosureDialog` repeats the sentence immediately before **every**
`RoleManager.createRequestRoleIntent` (Dialer, Call screening and SMS), so the disclosure is
adjacent to the request, as Play's prominent-disclosure policy asks. Text, verbatim:

> Callion processes calls and messages locally on-device for spam protection. Contacts, call
> logs, and SMS remain encrypted locally and are never uploaded.

## 4. Privacy policy: required statements

1. What is processed: incoming and outgoing call numbers, caller-ID presentation, carrier
   verification status, contact display names and photos (looked up in memory), caller speech
   during AI screening, voice notes callers choose to leave (1.5.0), and the sender, text and time of SMS/MMS messages while Callion is the
   default SMS app.
   Contacts you create, numbers you add to a contact and favourites you set are written to
   Android's own contacts, in the account you choose (for example your Google account, which
   then syncs them as it does for any contacts app). Callion keeps no copy.
2. Where: only on the device. The app has no internet permission.
3. Storage: call records, transcripts, voice notes, rules and messages are stored in SQLCipher AES-256
   databases. Their key is wrapped by a non-exportable Android Keystore key. Messages are copied
   to Android's shared SMS store only when the user taps "Copy to Android SMS store".
4. Retention: call transcripts, voice notes and spam texts are kept 7, 30 or 90 days (user-selectable),
   enforced by a daily on-device purge job. A call the user typed a note for stays in the history with that note. Normal conversations are kept until the user deletes
   them; deleted conversations stay in Messages › Recently deleted for 30 days, then are erased.
   Messaging groups (names and member numbers) stay in the encrypted messages database until the
   user deletes them.
5. Sharing: none. There are no analytics, ads or crash reporting. The only Google library is Play asset
   delivery (1.2.0), which asks the Play Store app on the phone where the voice pack is.
6. Deletion: Vault › Wipe everything, or uninstall the app.
7. Smart inbox (1.1.0): folders, the Money screen (amounts, payees and balances read from bank and UPI texts) and
   bill reminders are worked out on the device from messages already stored there and are not saved anywhere else.
   Auto-reply rules and the time of the last automatic reply to each number are kept in the encrypted messages
   database. An auto-reply is an ordinary text sent from the user's number, only under a rule the user switched on.
8. Call notes and summaries (1.2.0): notes the user types during a call are stored with that call in the encrypted
   calls database. Call summaries and action items are worked out on the device from the note and the AI-screened
   part of the call. They leave the phone only if the user taps Add to calendar or Save to notes, which hands them
   to an app the user picks.

9. Family safety and backup (1.3.0): the names and numbers of the family guardians the user adds (up to 30 since
   1.4.0), and the time and kind of each alert sent to them, are stored in the encrypted messages database. A guardian alert is an ordinary text sent
   from the user's number and never contains the code, the message or the full caller number. A backup is a file
   the user saves through Android's file picker, encrypted with a password only they know; Callion does not send it
   anywhere and keeps no copy of the password.

10. Secret vault (1.4.0): the numbers the user marks as private, the notes they write in the vault and the apps they
   pin there are stored in the encrypted calls database. The vault code itself is never stored, only a salted, keyed
   hash of it. Calls and texts with private numbers stay in the same encrypted databases and are only hidden from the
   normal lists. Vault › Wipe everything erases all of it.

11. Voice notes and family (1.5.0): when the AI answers a call and doesn't connect it, it tells the caller they can leave
   a voice note and that it is recorded. The recording (up to 60 seconds) and, where the phone can recognise speech
   offline, its text are stored with that call in the encrypted calls database and deleted with it. The names and
   numbers the user adds to the family list, who ring through in Strict, are stored in the same database.

## 5. Pre-submission checklist

- [ ] `./gradlew :app:bundleRelease` signed with the upload key; install it from the internal
      testing link and run it once (R8 is on, so test the Play build, not a debug APK).
- [ ] CI's merged-manifest check passes (no `INTERNET`/call-log permission; SMS permissions only
      alongside the default-SMS components).
- [ ] Data safety form says **No collection**, and the privacy policy URL is live.
- [ ] SMS Permissions Declaration Form: Default SMS handler, with the video.
- [ ] Full-screen intent declaration is set to Calling.
- [ ] Foreground service declarations for phoneCall and microphone, with the video.
- [ ] Screenshots show the disclosure screen and the role-request flow.
- [ ] Neural voice: ship the models as the `tts_assets` **fast-follow** asset pack in the AAB. The app never
      downloads anything; Play delivers the pack right after install. Check Shield shows the voice as on standby
      once it has arrived.
- [ ] Voice notes: call the test phone from an unsaved number, leave one, and play it back. Do this on each phone brand
      you support: some give an ordinary app silence during a call, and Shield then says so.
- [ ] Test on at least one Pixel and one Samsung device: Mode A block/silence; Mode B AI screening,
      including the acoustic-bridge limitation described in the README; SMS send/receive,
      delivery reports, notification reply, and switching back to another SMS app after
      "Copy to Android SMS store".
- [ ] `targetSdk` matches Play's current requirement (36 here).
