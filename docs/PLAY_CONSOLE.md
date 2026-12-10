# Google Play Console: submission answers for Alter AI

These answers match the code in this repository as of v1.0.0. If you add `INTERNET`, any SDK,
or any off-device processing, they stop being true. Re-check them before every release.

## 1. Data safety form

Play's definition: data that is only processed on the device and never sent off it is **not
"collected"** (Play Console Help, *Provide information for Google Play's Data safety section*,
"Data that doesn't need to be disclosed: ... processed only on device"). Alter AI has no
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
| `RECORD_AUDIO` | Yes | Prominent disclosure (in-app, before the request) |
| `CALL_PHONE` | Yes | Requested only when the user taps Call in the Dialer |
| `USE_FULL_SCREEN_INTENT` | Yes | **Full-screen intent declaration → "Calling"**. Auto-granted only to calling apps on Android 14+ |
| `FOREGROUND_SERVICE_PHONE_CALL` | Yes | **Foreground service declaration** (text below) |
| `FOREGROUND_SERVICE_MICROPHONE` | Yes | **Foreground service declaration** (text below) |
| `RoleManager.ROLE_CALL_SCREENING` | Requested | None (no restricted permission) |
| `RoleManager.ROLE_DIALER` | Requested | None, but the app must act as a real dialer: it handles `ACTION_DIAL` and has a full in-call UI |
| `RoleManager.ROLE_SMS` | Requested | Covered by the SMS declaration. The app must be a complete SMS app: it handles `SMS_DELIVER`, `WAP_PUSH_DELIVER`, `RESPOND_VIA_MESSAGE` and `SENDTO` |

### SMS permissions declaration text

Core functionality: **Default SMS handler**.

> Alter AI is a complete replacement for the phone's messaging app. When the user chooses it as
> the default SMS app, it receives, displays, stores, sends and schedules text messages, shows
> delivery status, and replies from notifications. Every incoming message is checked on the
> device by an offline spam classifier, and messages judged as spam or phishing are filed in a
> separate Spam view. Messages are stored only on the device in an encrypted database; the app
> has no internet permission, so no message content can leave the device. The SMS permissions
> are used only while Alter AI holds the default SMS role and are never requested otherwise.

Record a 30 to 60 second video: Shield › Default SMS app › disclosure → Android role sheet →
Messages list with unread counts → open a thread and send → a spam text arriving in the Spam pill.
Play reviewers reject SMS declarations whose video does not show the app *as* the default handler.

### Foreground service declaration text

> **phoneCall:** While Alter AI is the user's default phone app, it answers an unknown or
> suspected-spam caller on the user's behalf, speaks a greeting, and decides whether to ring the
> user. The phoneCall foreground service runs only for the duration of that live call, and
> shows an ongoing CallStyle notification with "Take over" and "Hang up" actions. It stops when
> the call is handed to the user or ends.
>
> **microphone:** During that same live call, the device microphone is used for on-device
> speech recognition of the caller's reply (no audio is stored or transmitted). The service is
> user-visible through the call notification. It stops when the call is handed over or ends.

Record a 30 to 60 second video: incoming unknown call → notification "AI screening …" → live
transcript → "Take Over Call". Upload it with the declaration.

## 3. Prominent disclosure: where it lives

`presentation/ui/screens/DisclosureAndScaffold.kt › ProminentDisclosure`, gated in
`MainActivity`. It is a full-screen, in-app screen with an affirmative "I understand, continue"
button. It is shown **before** any runtime permission prompt. In addition,
`RoleDisclosureDialog` repeats the sentence immediately before **every**
`RoleManager.createRequestRoleIntent` (Dialer, Call screening and SMS), so the disclosure is
adjacent to the request, as Play's prominent-disclosure policy asks. Text, verbatim:

> Alter AI processes calls and messages locally on-device for spam protection. Contacts, call
> logs, and SMS remain encrypted locally and are never uploaded.

## 4. Privacy policy: required statements

1. What is processed: incoming caller number, caller-ID presentation, carrier verification
   status, contact display names (looked up in memory), caller speech during AI screening, and
   the sender, text and time of SMS/MMS messages while Alter AI is the default SMS app.
2. Where: only on the device. The app has no internet permission.
3. Storage: call records, transcripts, rules and messages are stored in SQLCipher AES-256
   databases. Their key is wrapped by a non-exportable Android Keystore key. Messages are copied
   to Android's shared SMS store only when the user taps "Copy to Android SMS store".
4. Retention: call transcripts and spam texts are kept 7, 30 or 90 days (user-selectable),
   enforced by a daily on-device purge job. Normal conversations are kept until the user deletes
   them.
5. Sharing: none. There are no third-party SDKs, analytics, ads or crash reporting.
6. Deletion: Vault › Wipe everything, or uninstall the app.

## 5. Pre-submission checklist

- [ ] `./gradlew :app:assembleRelease` with R8 enabled; install the release build and run it once.
- [ ] CI's merged-manifest check passes (no `INTERNET`/call-log permission; SMS permissions only
      alongside the default-SMS components).
- [ ] Data safety form says **No collection**, and the privacy policy URL is live.
- [ ] SMS Permissions Declaration Form: Default SMS handler, with the video.
- [ ] Full-screen intent declaration is set to Calling.
- [ ] Foreground service declarations for phoneCall and microphone, with the video.
- [ ] Screenshots show the disclosure screen and the role-request flow.
- [ ] Neural voice: ship the models as the `tts_assets` **install-time** asset pack in the AAB
      (no runtime download). Base APK stays small; Play installs the pack with the app.
- [ ] Test on at least one Pixel and one Samsung device: Mode A block/silence; Mode B AI screening,
      including the acoustic-bridge limitation described in the README; SMS send/receive,
      delivery reports, notification reply, and switching back to another SMS app after
      "Copy to Android SMS store".
- [ ] `targetSdk` matches Play's current requirement (36 here).
