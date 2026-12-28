import androidx.compose.foundation.layout.Box
import com.altercall.presentation.ui.screens.FamilySafetyScreen
import com.altercall.presentation.ui.screens.FamilyActions
import com.altercall.presentation.ui.screens.BackupScreen
import com.altercall.presentation.ui.screens.BackupActions
import com.altercall.presentation.ui.screens.PasswordDialog
import com.altercall.presentation.ui.model.FamilyUiState
import com.altercall.presentation.ui.model.GuardianUi
import com.altercall.presentation.ui.model.ContactSuggestionUi
import com.altercall.presentation.ui.model.BackupUiState
import com.altercall.presentation.ui.components.AppTextScale
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import com.altercall.ai.LiveScreeningState
import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.ScreeningStateMachine
import com.altercall.domain.CallOutcome
import com.altercall.domain.CallerIntent
import com.altercall.domain.IntentResult
import com.altercall.domain.RuleType
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Sensitivity
import com.altercall.domain.Speaker
import com.altercall.presentation.ui.model.*
import com.altercall.search.SearchIndex
import com.altercall.presentation.ui.screens.*
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.theme.AlterTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

// Accessibility checks: PREVIEW_WIDTH_DP=360 PREVIEW_FONT_SCALE=2 render a small phone with the largest font.
private val W_DP = System.getenv("PREVIEW_WIDTH_DP")?.toIntOrNull() ?: 412
private const val H_DP = 915
private const val DENSITY = 2.5f
private val FONT_SCALE = System.getenv("PREVIEW_FONT_SCALE")?.toFloatOrNull() ?: 1f

fun main(args: Array<String>) {
    val out = File(args.firstOrNull() ?: "screenshots").apply { mkdirs() }
    val tall = mapOf("07_shield" to 2100, "58_shield_screening_off" to 2100, "59_call_summary" to 1500, "10_rules" to 1730, "11_vault_simulator" to 1400, "24_settings" to 1500, "80_strict_family" to 2100)
    // Optional second argument: only render shots whose name starts with it, or with any of a comma-separated list
    // (e.g. "2", "18_" or "01_,02_,77_").
    val only = args.getOrNull(1)?.split(',')?.filter { it.isNotBlank() }
    val jobs = shots().map { Triple(it.first, it.second, H_DP) } +
        shots().filter { it.first in tall }.map { Triple(it.first + "_full", it.second, tall.getValue(it.first)) }
    jobs.filter { job -> only == null || only.any { job.first.startsWith(it) } }.forEach { (name, content, hDp) ->
        ImageComposeScene(
            width = (W_DP * DENSITY).toInt(), height = (hDp * DENSITY).toInt(),
            // Shots show Callion's default font size (Settings › Font size › Standard) on a phone at FONT_SCALE.
            density = Density(DENSITY, com.altercall.domain.TextScale.effective(FONT_SCALE, com.altercall.domain.FontSizePreset.DEFAULT)),
        ) {
            AlterTheme { Box(Modifier.fillMaxSize().androidStatusBarPadding()) { content() } }
        }.use { scene ->
            // Step the frame clock at 60 fps for 1.5 s so enter/selection animations settle.
            var t = 0L
            // Each frame is a native Skia image (~13 MB); close it, or 90 frames a shot outgrow the container's memory.
            while (t < 1_500_000_000L) { scene.render(t).close(); t += 16_666_667L }
            val png = scene.render(t).use { it.encodeToData(EncodedImageFormat.PNG)!!.bytes }
            File(out, "$name.png").writeBytes(png)
            println("wrote $name.png")
        }
    }
}

private fun Modifier.androidStatusBarPadding() = this.padding(top = 0.dp)

private val sampleCalls = listOf(
    CallItemUi(1, "Ravi (Amazon delivery)", "+91 98201 44120", "Today 2:41 PM", ScreeningDecision.SCREEN_WITH_AI, CallOutcome.AI_ESCALATED, 0.41, CallerIntent.DELIVERY, "Caller ID not verified", "Ravi · Delivery — \"this is ravi from amazon, I have your parcel at the gate\"", "1m 12s"),
    CallItemUi(2, "+91 140 999 0004", "+91 140 999 0004", "Today 1:05 PM", ScreeningDecision.SCREEN_WITH_AI, CallOutcome.AI_REJECTED, 0.78, CallerIntent.SCAM_URGENCY, "4 calls from sequential numbers in 10 min", "Unknown caller · Possible scam — \"your KYC is pending, account will be blocked\"", "0m 24s"),
    CallItemUi(10, "+91 98450 77881", "+91 98450 77881", "Today 12:20 PM", ScreeningDecision.SCREEN_WITH_AI, CallOutcome.MESSAGE_TAKEN, 0.12, CallerIntent.UNKNOWN, "Caller ID not verified", null, "0m 48s",
        voiceNote = VoiceNoteUi(18_200, isNew = true)),
    CallItemUi(3, "+1 415 555 0199", "+1 415 555 0199", "Today 11:30 AM", ScreeningDecision.BLOCK, CallOutcome.BLOCKED, 0.97, null, "Carrier verification FAILED (likely spoofed)", null),
    CallItemUi(4, "Mom", "+91 98765 43210", "Today 9:12 AM", ScreeningDecision.ALLOW, CallOutcome.ALLOWED, 0.0, null, "Saved contact", null, "6m 40s"),
    CallItemUi(5, "Hidden number", null, "Yesterday 7:48 PM", ScreeningDecision.SCREEN_WITH_AI, CallOutcome.AI_REJECTED, 0.52, CallerIntent.SILENCE, "Caller ID hidden (restricted)", "Dead air for 6 s — robocall pattern", "0m 15s"),
    CallItemUi(6, "+91 140 222 3344", "+91 140 222 3344", "Yesterday 4:02 PM", ScreeningDecision.BLOCK, CallOutcome.BLOCKED, 1.0, null, "Blocked series +91140", null),
).map { it.copy(shortTime = it.timeLabel.substringAfter(' '), isContact = it.title == "Mom") } + listOf(
    CallItemUi(7, "Arjun Mehta", "+91 98765 40021", "Today 8:40 AM", ScreeningDecision.ALLOW, CallOutcome.MISSED, 0.0, null, "Saved contact", null,
        isContact = true, shortTime = "8:40 AM"),
    CallItemUi(8, "Priya (Clinic)", "+91 98111 22233", "Today 8:02 AM", ScreeningDecision.ALLOW, CallOutcome.ALLOWED, 0.0, null, "Outgoing call", null, "2m 05s",
        direction = com.altercall.domain.CallDirection.OUTGOING, isContact = true, shortTime = "8:02 AM"),
    CallItemUi(9, "+91 80 4567 1200", "+91 80 4567 1200", "Yesterday 6:15 PM", ScreeningDecision.ALLOW, CallOutcome.DECLINED, 0.08, null, "Caller ID not verified", null,
        shortTime = "Yesterday"),
)

private val transcript = listOf(
    TurnUi(Speaker.AI, "Hi, you've reached the AI call assistant for Deep. Please state your name and the reason for your call.", "2:41:03"),
    TurnUi(Speaker.CALLER, "Hi, this is Ravi from Amazon, I have your parcel at the gate.", "2:41:09", CallerIntent.DELIVERY),
    TurnUi(Speaker.AI, "Thank you. Please hold while I connect you.", "2:41:11"),
)

private val liveTurns = listOf(
    LiveScreeningState.Turn(Speaker.AI, "Hi, you've reached the AI call assistant for Deep. Please state your name and the reason for your call.", 0),
    LiveScreeningState.Turn(Speaker.CALLER, "Hello, I'm calling from the clinic about your appointment tomorrow.", 0, CallerIntent.BANK_VERIFIED),
)

private val now = System.currentTimeMillis()

private val sampleThreads = listOf(
    ThreadItemUi("+919876543210", "Mom", "+91 98765 43210", "Reached home safe. Call me after your meeting 🙂", "9:41 AM", 2, SmsLabel.CLEAN, 0, false, false),
    ThreadItemUi("VM-HDFCBK", "VM-HDFCBK", null, "Rs 1,200.00 debited from A/c XX1234 on 09-Dec. Avl Bal Rs 8,400. Not you? Call 1800…", "9:02 AM", 1, SmsLabel.TRANSACTIONAL, 0, true, false),
    ThreadItemUi("+919820144120", "Arjun Mehta", "+91 98201 44120", "Scheduled: Happy birthday Arjun! 🎂 Dinner on me this weekend?", "Dec 12 9:00 AM", 0, SmsLabel.CLEAN, 1, false, false),
    ThreadItemUi("+14155550123", "+1 415 555 0123", null, "URGENT: your account will be suspended. Verify your details at bit.ly/3xYz now", "8:15 AM", 1, SmsLabel.SPAM, 0, false, false),
    ThreadItemUi("AX-AMAZON", "AX-AMAZON", null, "Your order #402-118 is out for delivery. Track: amzn.in/d/xyz", "Yesterday", 0, SmsLabel.TRANSACTIONAL, 0, true, false),
    ThreadItemUi("+12025550199", "+1 202 555 0199", null, "Unpaid toll of $3.75 due. Final notice: pay at http://ezdrive-pay.xyz/a to avoid fees", "Tue", 0, SmsLabel.SPAM, 0, false, false),
    ThreadItemUi("+919811122233", "Priya (Clinic)", "+91 98111 22233", "Confirmed for Thursday 4 PM, thanks!", "Mon", 0, SmsLabel.CLEAN, 0, false, true),
)

private val smartThreads = run {
    val c = com.altercall.ai.inbox.InboxCategory.entries
    listOf(
        sampleThreads[0].copy(category = c[0]),
        sampleThreads[1].copy(category = com.altercall.ai.inbox.InboxCategory.TRANSACTIONS),
        ThreadItemUi("JD-ICICIT-S", "JD-ICICIT-S", null, "483920 is the OTP for your ICICI Bank card txn of Rs 2,499 at FLIPKART. Do not share it with anyone.", "8:47 AM", 1, SmsLabel.TRANSACTIONAL, 0, true, false, category = com.altercall.ai.inbox.InboxCategory.OTP),
        sampleThreads[2].copy(category = com.altercall.ai.inbox.InboxCategory.PERSONAL),
        ThreadItemUi("AX-AIRTEL-S", "AX-AIRTEL-S", null, "Your Airtel postpaid bill of Rs 799 for 98XXXXX210 is due on 14-Dec-2026. Pay via Airtel Thanks app.", "8:30 AM", 0, SmsLabel.TRANSACTIONAL, 0, true, false, category = com.altercall.ai.inbox.InboxCategory.TRANSACTIONS),
        sampleThreads[4].copy(category = com.altercall.ai.inbox.InboxCategory.UPDATES),
        ThreadItemUi("VM-MYNTRA-P", "VM-MYNTRA-P", null, "End of Reason Sale! Flat 50-80% off on 5000+ brands. Shop now: myntr.in/x. T&C. To opt out SMS STOP to 56161", "Yesterday", 0, SmsLabel.CLEAN, 0, true, false, category = com.altercall.ai.inbox.InboxCategory.PROMOTIONS),
        sampleThreads[3].copy(category = com.altercall.ai.inbox.InboxCategory.SPAM),
        sampleThreads[6].copy(category = com.altercall.ai.inbox.InboxCategory.PERSONAL),
    )
}

private val smartState = MessagesUiState(
    threads = smartThreads, roleHeld = true, totalUnread = 5, spamCount = 1,
    folderCounts = mapOf(MessagesFilterUi.PERSONAL to 3, MessagesFilterUi.TRANSACTIONS to 2, MessagesFilterUi.OTP to 1, MessagesFilterUi.UPDATES to 1, MessagesFilterUi.PROMOTIONS to 1, MessagesFilterUi.SPAM to 1),
    folderUnread = mapOf(MessagesFilterUi.PERSONAL to 2, MessagesFilterUi.TRANSACTIONS to 1, MessagesFilterUi.OTP to 1),
    nudges = listOf(
        NudgeUi("a", true, "Credit card bill ₹12,340.50 due tomorrow", "From HDFC Bank", "VM-HDFCBK"),
        NudgeUi("b", true, "Bill ₹799 due in 2 days", "From AIRTEL", "AX-AIRTEL-S"),
        NudgeUi("c", false, "Reply to Priya (Clinic)?", "Their text from yesterday: Can you confirm Thursday 4 PM?", "+919811122233"),
    ),
    autoReplyNow = "\"Driving\" auto-reply is on until 7:00 PM",
)

private val moneyState = MoneyUiState(
    loading = false, months = listOf("Dec 2026", "Nov 2026", "Oct 2026"), month = 0,
    spent = "₹18,742.50", received = "₹85,000", spentCount = 14, receivedCount = 2,
    payees = listOf(
        PayeeUi("Rent · Sharma Properties", "₹9,500", 1f, 1), PayeeUi("Swiggy", "₹3,214", 0.34f, 6), PayeeUi("Amazon Pay", "₹2,499", 0.26f, 1),
        PayeeUi("Reliance Fresh", "₹1,860.50", 0.2f, 3), PayeeUi("Indian Oil", "₹1,000", 0.11f, 1),
    ),
    txns = listOf(
        MoneyTxnUi(1, "VM-HDFCBK", "Swiggy", "HDFC Bank · UPI · ••1234", "\u2212₹412", false, "12 Dec, 1:32 PM"),
        MoneyTxnUi(2, "AD-KOTAKB", "Kotak Mahindra Bank", "IMPS · ••5678 · Bal ₹1,02,345.67", "+₹80,000", true, "1 Dec, 10:05 AM"),
        MoneyTxnUi(3, "JD-ICICIT", "Amazon Pay", "ICICI Bank · Card · ••9012", "\u2212₹2,499", false, "9 Dec, 8:48 AM"),
        MoneyTxnUi(4, "VM-HDFCBK", "Rahul Kumar", "HDFC Bank · UPI · ••1234", "+₹5,000", true, "7 Dec, 9:15 PM"),
        MoneyTxnUi(5, "VM-HDFCBK", "Rent · Sharma Properties", "HDFC Bank · NEFT · ••1234", "\u2212₹9,500", false, "5 Dec, 11:00 AM"),
    ),
    scanned = 412,
)

private val autoRepliesState = AutoRepliesUiState(
    rules = listOf(
        AutoReplyUi(1, "Driving", "I'm driving right now. I'll get back to you when I stop.", "6:00 PM – 7:00 PM · Weekdays", "Missed calls and texts · contacts only", true, true),
        AutoReplyUi(2, "Sleeping", "I'm asleep. I'll reply in the morning. If it's urgent, call twice.", "11:00 PM – 7:00 AM · Every day", "Missed calls and texts · contacts only", false, false),
    ),
    presets = listOf("In a meeting"), reminders = true, repliesToday = 2,
)

private val threadMessages = listOf(
    MessageUi(1, "Hey! Are we still on for dinner this weekend?", "7:58 PM", false, MessageStatusUi.RECEIVED, "Monday, Dec 8"),
    MessageUi(2, "Yes! Saturday 8 PM at the usual place?", "8:03 PM", true, MessageStatusUi.DELIVERED),
    MessageUi(3, "Perfect. I'll book a table 🙌", "8:04 PM", false, MessageStatusUi.RECEIVED),
    MessageUi(4, "Can you send me the address again?", "10:12 AM", false, MessageStatusUi.RECEIVED, "Today"),
    MessageUi(5, "12th Main, Indiranagar. Near the metro.", "10:15 AM", true, MessageStatusUi.FAILED),
    MessageUi(6, "12th Main, Indiranagar. Near the metro.", "10:16 AM", true, MessageStatusUi.SENT),
    MessageUi(7, "Happy birthday Arjun! 🎂 Dinner on me this weekend?", "Fri Dec 12, 9:00 AM", true, MessageStatusUi.SCHEDULED),
)

private val voiceOptions = listOf(
    VoiceOptionUi("kokoro:af_heart", "Heart", "US · warm, expressive (default)", "American English · Kokoro"),
    VoiceOptionUi("kokoro:af_bella", "Bella", "US · bright, friendly", "American English · Kokoro"),
    VoiceOptionUi("kokoro:af_nicole", "Nicole", "US · soft, calm", "American English · Kokoro"),
    VoiceOptionUi("kokoro:af_sarah", "Sarah", "US · neutral, professional", "American English · Kokoro"),
    VoiceOptionUi("kokoro:am_michael", "Michael", "US · male, steady", "American English · Kokoro"),
    VoiceOptionUi("kokoro:am_adam", "Adam", "US · male, deep", "American English · Kokoro"),
    VoiceOptionUi("kokoro:bf_emma", "Emma", "UK · clear, polished", "British English · Kokoro"),
    VoiceOptionUi("kokoro:bf_isabella", "Isabella", "UK · gentle", "British English · Kokoro"),
    VoiceOptionUi("kokoro:bm_george", "George", "UK · male, formal", "British English · Kokoro"),
    VoiceOptionUi("kokoro:bm_lewis", "Lewis", "UK · male, relaxed", "British English · Kokoro"),
    VoiceOptionUi("piper:default", "Piper", "Fast fallback voice", "Fast fallback · Piper"),
)

private val readiness = ReadinessUi(
    Check.OK, Check.WARN, Check.OK, Check.OK,
    "Offline Android voice available (used only if the neural voice can't run)", "No on-device pack — VAD fallback active",
    "LiteRT · 14 features · ready", "SQLCipher AES-256 · key in TEE",
    neural = Check.OK, neuralDetail = "Kokoro-82M · ready · SHA-256 verified · bundled · 152 MB · RTF 0.31",
)

private val menu = listOf(HeaderAction("Manage rules") {}, HeaderAction("Privacy audit") {})

/** A dialog drawn in-scene (desktop Dialog would open a separate window): scrim + the real dialog body. */
@Composable
private fun DialogFrame(behind: @Composable () -> Unit, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, confirm: String, body: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        behind()
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Surface(shape = RoundedCornerShape(28.dp), color = AlterColors.Card, contentColor = AlterColors.TextPrimary, modifier = Modifier.padding(28.dp)) {
                Column(Modifier.padding(24.dp)) {
                    Icon(icon, null, tint = AlterColors.Emerald, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.height(14.dp))
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.height(14.dp))
                    body()
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {}) { Text("Not now") }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {}) { Text(confirm) }
                    }
                }
            }
        }
    }
}

private val shieldState = ShieldUiState(
    aiEnabled = true, screeningRoleHeld = true, dialerRoleHeld = true, smsRoleHeld = false, sensitivity = Sensitivity.BALANCED,
    readiness = readiness, blockedToday = 7, screenedToday = 3, totalToday = 15, spamTextsToday = 4,
)


private val samplePeople = listOf(
    ContactUi(1, "Aarav Shah", "+91 98200 11223"), ContactUi(2, "Arjun Mehta", "+91 98765 40021"),
    ContactUi(3, "Deepa Iyer", "+91 99000 31415"), ContactUi(4, "Mom", "+91 98765 43210"),
    ContactUi(5, "Priya (Clinic)", "+91 98111 22233"), ContactUi(6, "Rahul Verma", "+91 98450 77881"),
    ContactUi(7, "Sneha Kapoor", "+91 97300 55002"),
)

private val sampleContactRows = listOf(
    ContactRowUi(4, "Mom", "+91 98765 43210", null, null, null, true),
    ContactRowUi(1, "Aarav Shah", "+91 98200 11223", "aarav@example.com", "Infosys", null, false),
    ContactRowUi(2, "Arjun Mehta", "+91 98765 40021", null, null, null, true),
    ContactRowUi(3, "Deepa Iyer", null, "deepa.iyer@example.com", null, null, false),
    ContactRowUi(8, "HDFC Bank Helpdesk", "1800 202 6161", null, "HDFC Bank", null, false),
    ContactRowUi(5, "Priya (Clinic)", "+91 98111 22233", null, "Rao Clinic", null, false),
    ContactRowUi(6, "Rahul Verma", "+91 98450 77881", "rahul@example.com", null, null, false),
)

private val settingsState = CallSettingsUi(
    blockedCount = 3, callCount = 42, appVersion = "1.0.6", homeCountry = "91", voicemailNumber = "+91 98765 00000",
    smsRoleHeld = true, spamTexts = 12,
)

private fun newShots(): List<Pair<String, @Composable () -> Unit>> = listOf(
    "16_messages_select" to {
        MainScaffold(Tab.MESSAGES, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            MessagesScreen(MessagesUiState(threads = sampleThreads.mapIndexed { i, t -> t.copy(favourite = i == 0) }, roleHeld = true, totalUnread = 4,
                spamCount = 2, scheduledCount = 1, favouriteCount = 1, selecting = true, selected = setOf("+919876543210", "AX-AMAZON")), MessagesActions(), menu, p)
        }
    },
    "17_new_message" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            ThreadScreen(ThreadUiState(isNew = true, recipients = samplePeople.take(2), draft = "Team dinner moved to 8:30 tonight!"), ThreadActions(), p)
        }
    },
    "18_picker_contacts" to {
        Surface(color = AlterColors.Card, modifier = Modifier.fillMaxSize().padding(top = 60.dp)) {
            ContactPickerContent(ContactPickerUi(contacts = samplePeople, total = samplePeople.size, loading = false,
                selected = setOf("+91 98765 40021", "+91 99000 31415")), ThreadActions())
        }
    },
    "19_picker_groups" to {
        Surface(color = AlterColors.Card, modifier = Modifier.fillMaxSize().padding(top = 60.dp)) {
            ContactPickerContent(ContactPickerUi(contacts = samplePeople, total = samplePeople.size, loading = false, tab = PickerTab.GROUPS,
                selected = setOf("+91 98765 40021"), groups = listOf(
                    ContactGroupUi("app:1", "Family", samplePeople.filter { it.name in setOf("Mom", "Deepa Iyer") }),
                    ContactGroupUi("app:2", "Badminton club", samplePeople.drop(3)),
                    ContactGroupUi("device:7", "Coworkers", samplePeople.take(3), deviceLabel = true),
                )), ThreadActions())
        }
    },
    "20_contacts" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p ->
            ContactsScreen(ContactsUiState(contacts = sampleContactRows, total = sampleContactRows.size, loading = false), ContactsActions(), p)
        }
    },
    "21_contacts_filtered" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p ->
            val f = setOf(ContactKindFilter.COMPANY)
            ContactsScreen(ContactsUiState(filters = f, contacts = filterContactRows(sampleContactRows, "", f), total = sampleContactRows.size, loading = false), ContactsActions(), p)
        }
    },
    "22_contact_detail" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p ->
            ContactDetailScreen(ContactDetailUi(1, "Aarav Shah", "Infosys", "Product manager", null, true,
                listOf(LabeledValueUi("Mobile", "+91 98200 11223"), LabeledValueUi("Work", "+91 80 4116 0000")),
                listOf(LabeledValueUi("Work", "aarav@example.com")), listOf("Google · deep@gmail.com"), loading = false), ContactDetailActions(), p)
        }
    },
    "23_new_contact" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p ->
            NewContactScreen(NewContactUi(first = "Ravi", phone = "+91 98201 44120", accounts = listOf(
                AccountUi("com.google|deep@gmail.com", "Google · deep@gmail.com"), AccountUi("device", "Phone (this device only)"),
            ), accountKey = "com.google|deep@gmail.com"), NewContactActions(), p)
        }
    },
    "24_settings" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p -> SettingsScreen(SettingsPage.MAIN, settingsState, SettingsActions(), p) }
    },
    "25_settings_caller_id" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p -> SettingsScreen(SettingsPage.CALLER_ID, settingsState, SettingsActions(), p) }
    },
    "26_settings_quick_responses" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p -> SettingsScreen(SettingsPage.QUICK_RESPONSES, settingsState, SettingsActions(), p) }
    },
    "27_block_filter" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            BlockFilterScreen(listOf(
                BlockedNumberUi(1, "+91140", "Telemarketing series (TRAI 140)", true),
                BlockedNumberUi(2, "+14155550199", "Spoofed IRS caller", false),
                BlockedNumberUi(3, "+919988776655", null, false),
            ), 12, "Balanced", BlockFilterActions(), p)
        }
    },
    "28_recently_deleted" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            RecentlyDeletedScreen(listOf(
                TrashItemUi("JM-OFFERS", "JM-OFFERS", "Flat 60% OFF on everything! Shop now…", 4, "Yesterday", 29),
                TrashItemUi("+919811122233", "Priya (Clinic)", "Confirmed for Thursday 4 PM, thanks!", 12, "Dec 2", 21),
            ), TrashActions(), p)
        }
    },
    "29_messages_settings" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p -> SettingsScreen(SettingsPage.MESSAGES, settingsState, SettingsActions(), p) }
    },
    "30_recordings" to {
        MainScaffold(Tab.DIALER, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            DialerHomeScreen(
                false, {}, false, {}, DialerUiState(), KeypadActions(),
                ActivityUiState(ActivityFilterUi.RECORDINGS, sampleCalls.filter { matchesCallFilter(it, ActivityFilterUi.RECORDINGS) }, playingId = 1), RecentsActions(), menu, p,
            )
        }
    },
    "31_incoming_swipe" to {
        InCallScreen(InCallUiState(label = "+91 80 4567 1200", number = "+91 80 4567 1200", phase = InCallPhase.RINGING, riskScore = 0.31,
            reason = "Caller ID not verified", gesture = com.altercall.domain.AnswerGesture.SWIPE,
            quickResponses = com.altercall.domain.QuickResponses.DEFAULTS), {}, {}, {}, {}, {}, {}, {}, {})
    },
    // ── 1.0.8: several calls, SIM choice, offline caller ID ──
    "32_unknown_caller_id" to {
        InCallScreen(InCallUiState(label = "RAHUL KUMAR", number = "+91 98450 77881", phase = InCallPhase.RINGING, riskScore = 0.12,
            callerInfo = listOf("Name from your network", "Introduced as Rahul · Delivery on an earlier call")), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "33_service_line" to {
        InCallScreen(InCallUiState(label = "+91 1600 123 456", phase = InCallPhase.RINGING,
            callerInfo = listOf("Bank, insurer or government service line (1600 series)")), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "34_call_waiting" to {
        InCallScreen(InCallUiState(label = "Priya Sharma", number = "+91 98111 22233", phase = InCallPhase.RINGING,
            otherCalls = listOf(OtherCallUi("Mom", "On call")), waitingBehind = "Mom"), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "35_on_hold_swap" to {
        InCallScreen(InCallUiState(label = "Priya Sharma", number = "+91 98111 22233", phase = InCallPhase.ACTIVE, elapsedLabel = "00:48",
            otherCalls = listOf(OtherCallUi("Mom", "On hold")), canSwap = true, canMerge = true), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "36_conference" to {
        InCallScreen(InCallUiState(label = "Conference call", phase = InCallPhase.ACTIVE, elapsedLabel = "03:10", canAddCall = true,
            participants = listOf(ConferenceMemberUi(1, "Mom", true, true), ConferenceMemberUi(2, "Priya Sharma", true, true))),
            {}, {}, {}, {}, {}, {}, {}, {})
    },
    "37_choose_sim" to {
        InCallScreen(InCallUiState(label = "Arjun Mehta", number = "+91 98765 40021", phase = InCallPhase.DIALING,
            sims = listOf(SimOptionUi("1", "SIM 1 · Jio 4G"), SimOptionUi("2", "SIM 2 · airtel"))), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "38_one_call_add" to {
        InCallScreen(InCallUiState(label = "Mom", number = "+91 98765 43210", phase = InCallPhase.ACTIVE, elapsedLabel = "01:05", canAddCall = true),
            {}, {}, {}, {}, {}, {}, {}, {})
    },
    // ── 1.0.9: Scam Guard ──
    "39_scam_guard_otp" to {
        val body = "123456 is your OTP for a transaction of Rs 49,999 at PAYU. Do not share it with anyone. -HDFC Bank"
        val d = com.altercall.ai.guard.OtpGuard.decide(body, com.altercall.ai.guard.CallContext(onCall = true, endedAgoMs = 0, callerKnown = false,
            callerLabel = "+91 98301 22110", callerNumber = "+919830122110", outgoing = false))!!
        ScamGuardScreen(ScamGuardUi(d.kind, d.title, d.advice, d.maskedBody, sender = "AX-HDFCBK", callerLabel = d.callerLabel, live = d.live), ScamGuardActions())
    },
    "40_thread_risk" to {
        val body = "Dear customer your SBI YONO account will be blocked today. Update PAN immediately at https://sbi-kyc-update.top/login or call 9830122110"
        val risk = com.altercall.ai.guard.RiskExplainer.explain(0.93, com.altercall.ai.guard.TacticDetector.detect(body, com.altercall.ai.guard.TextSource.SMS),
            listOf("Link sbi-kyc-update.top looks like SBI but isn't SBI's site", "Claims to be SBI but isn't from an SBI sender ID"), com.altercall.ai.guard.RiskContext.SMS)
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            ThreadScreen(ThreadUiState(key = "+919830122110", title = "+91 98301 22110", subtitle = "Spam",
                messages = listOf(MessageUi(1, body, "10:02 AM", false, MessageStatusUi.RECEIVED, "Today")),
                label = SmsLabel.SPAM, labelReason = "Look-alike bank link", risk = risk), ThreadActions(), p)
        }
    },
    "41_thread_code_hidden" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            ThreadScreen(ThreadUiState(key = "HDFCBK", title = "AX-HDFCBK", subtitle = "Known sender · HDFC Bank",
                messages = listOf(MessageUi(1, com.altercall.ai.guard.OtpGuard.mask("123456 is your OTP for a transaction of Rs 49,999 at PAYU. Do not share it with anyone. -HDFC Bank"),
                    "10:04 AM", false, MessageStatusUi.RECEIVED, "Today", guarded = true)),
                label = SmsLabel.CLEAN, knownSender = "HDFC Bank"), ThreadActions(), p)
        }
    },
    "42_report_sheet" to {
        Surface(color = AlterColors.Card, modifier = Modifier.fillMaxSize().padding(top = 300.dp)) {
            Column(Modifier.padding(top = 20.dp)) { ReportOptions("+91 98301 22110", 2) {} }
        }
    },
    "43_check_link" to {
        val input = "https://sbi-kyc-update.top/login"
        MainScaffold(Tab.SHIELD, {}, showBottomBar = false) { p ->
            CheckScreen(CheckUiState(input, com.altercall.ai.guard.CheckAnything.check(input)), CheckActions(), p)
        }
    },
    "44_check_number" to {
        val input = "+91 98301 22110"
        MainScaffold(Tab.SHIELD, {}, showBottomBar = false) { p ->
            CheckScreen(CheckUiState(input, com.altercall.ai.guard.CheckAnything.check(input), listOf(
                com.altercall.ai.guard.CheckFact("Callion rejected 2 calls from it", false),
                com.altercall.ai.guard.CheckFact("1 of its 1 text were filed as spam", false),
            )), CheckActions(), p)
        }
    },
    "45_helplines" to {
        MainScaffold(Tab.SHIELD, {}, showBottomBar = false) { p -> HelplinesScreen({}, {}, p) }
    },
    "46_call_risk" to {
        val turns = listOf(
            TurnUi(Speaker.AI, "Hi, this is Callion answering for Deep. Who's calling, and what's it about?", "1:05 PM"),
            TurnUi(Speaker.CALLER, "This is inspector Sharma from the cyber crime department. Your Aadhaar is linked to a money laundering case.", "1:05 PM"),
            TurnUi(Speaker.CALLER, "Tell me the OTP you just received to verify, and don't tell anyone about this call.", "1:06 PM"),
        )
        val risk = com.altercall.ai.guard.RiskExplainer.forCall(0.78, listOf("4 calls from sequential numbers in 10 min"),
            turns.filter { it.speaker == Speaker.CALLER }.map { it.text })
        MainScaffold(Tab.DIALER, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            DialerHomeScreen(
                false, {}, false, {}, DialerUiState(), KeypadActions(),
                ActivityUiState(ActivityFilterUi.ALL, sampleCalls.drop(1).take(3), expandedId = 2, transcript = turns, risk = risk), RecentsActions(), menu, p,
            )
        }
    },
    "47_live_risk" to {
        val now = 0L
        val live = LiveScreeningState(phase = LiveScreeningState.Phase.LISTENING, turns = listOf(
            LiveScreeningState.Turn(Speaker.AI, "Hi, this is Callion answering for Deep. Who's calling?", now),
            LiveScreeningState.Turn(Speaker.CALLER, "Main bank se bol raha hoon, aapka account block ho jayega. Abhi OTP batao.", now, CallerIntent.SCAM_URGENCY),
        ))
        InCallScreen(InCallUiState(label = "+91 98301 22110", phase = InCallPhase.AI_SCREENING, riskScore = 0.64, reason = "Caller ID not verified",
            live = live, risk = com.altercall.ai.guard.RiskExplainer.forCall(0.64, listOf("Caller ID not verified"),
                listOf("Main bank se bol raha hoon, aapka account block ho jayega. Abhi OTP batao."), live = true)),
            {}, {}, {}, {}, {}, {}, {}, {})
    },
    "48_guard_watching" to {
        InCallScreen(InCallUiState(label = "+91 98301 22110", number = "+91 98301 22110", phase = InCallPhase.ACTIVE, elapsedLabel = "02:14",
            guardWatching = true, callerInfo = listOf("Not in your contacts")), {}, {}, {}, {}, {}, {}, {}, {})
    },
    // ── 1.1.0 Smart inbox ──
    "49_smart_inbox" to {
        MainScaffold(Tab.MESSAGES, {}, badges = mapOf(Tab.MESSAGES to 5)) { p -> MessagesScreen(smartState, MessagesActions(), menu, p) }
    },
    "50_folder_transactions" to {
        MainScaffold(Tab.MESSAGES, {}, badges = mapOf(Tab.MESSAGES to 5)) { p ->
            MessagesScreen(smartState.copy(filter = MessagesFilterUi.TRANSACTIONS,
                threads = smartThreads.filter { it.category == com.altercall.ai.inbox.InboxCategory.TRANSACTIONS }), MessagesActions(), menu, p)
        }
    },
    "51_money" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p -> MoneyScreen(moneyState, MoneyActions(), p) }
    },
    "52_auto_replies" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p -> AutoRepliesScreen(autoRepliesState, AutoRepliesActions(), p) }
    },
    "53_auto_reply_edit" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            AutoRepliesScreen(autoRepliesState, AutoRepliesActions(), p)
            AutoReplyDialog(com.altercall.ai.inbox.AutoReplyPresets.DRIVING.toDraft(), {}, {}, {}, {}, {})
        }
    },
    // ── 1.2.0: call screen, sequential screening, copilot ──
    "54_call_controls" to {
        InCallScreen(InCallUiState(label = "+91 98201 44120", number = "+91 98201 44120", phase = InCallPhase.ACTIVE, elapsedLabel = "01:12",
            bluetoothAvailable = true, bluetoothOn = true, bluetoothName = "Pixel Buds", canAddCall = true,
            callerInfo = listOf("Not in your contacts")), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "55_call_more_menu" to {
        InCallScreen(InCallUiState(label = "+91 98201 44120", number = "+91 98201 44120", phase = InCallPhase.ACTIVE, elapsedLabel = "01:12",
            bluetoothAvailable = false, canAddCall = true, callerInfo = listOf("Not in your contacts")),
            {}, {}, {}, {}, {}, {}, {}, {}, menuOpenInitially = true)
    },
    "56_call_note" to {
        InCallScreen(InCallUiState(label = "Ravi (Amazon delivery)", number = "+91 98201 44120", phase = InCallPhase.ACTIVE, elapsedLabel = "02:40",
            known = true, note = "Parcel at the gate. Call back tomorrow at 5 pm to reschedule", noteKey = 1, noteSave = NoteSaveUi.SAVED),
            {}, {}, {}, {}, {}, {}, {}, {}, noteOpen = remember { mutableStateOf(true) }, recentNotes = RecentNotesUi(listOf(
                RecentNoteUi(11, "Ravi (Amazon delivery)", "Tuesday", "Leaves parcels with the guard after 6 pm", thisCaller = true),
                RecentNoteUi(12, "Priya (Clinic)", "Yesterday", "Reports are ready. Bring the old prescription and the insurance card"),
                RecentNoteUi(13, "+91 98450 77881", "20 Dec", "Plumber, comes at 5, 500 rupees"),
            )))
    },
    // ── 1.5.0: voice notes, family who ring through in Strict ──
    "79_voice_note" to {
        MainScaffold(Tab.DIALER, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            val item = sampleCalls.first { it.voiceNote != null }
            DialerHomeScreen(
                false, {}, false, {}, DialerUiState(), KeypadActions(),
                ActivityUiState(ActivityFilterUi.ALL, listOf(item) + sampleCalls.filter { it.id != item.id }, expandedId = item.id, newVoiceNotes = 1,
                    voicePlayback = VoicePlaybackUi(item.id, playing = true, positionMs = 7_000, durationMs = 18_200),
                    transcript = listOf(
                        TurnUi(Speaker.AI, "Hi, you've reached the AI call assistant for Deep. Please state your name and the reason for your call.", "12:20 PM"),
                        TurnUi(Speaker.CALLER, "Haan, Deep se baat karni thi.", "12:20 PM", CallerIntent.UNKNOWN),
                        TurnUi(Speaker.AI, ScreeningStateMachine.Script("Deep").voiceNotePrompt, "12:21 PM"),
                    )), RecentsActions(), menu, p,
            )
        }
    },
    "80_strict_family" to {
        MainScaffold(Tab.SHIELD, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            androidx.compose.foundation.layout.Column(Modifier.padding(p)) {
                ShieldScreen(shieldState.copy(sensitivity = Sensitivity.STRICT, familyCount = 3), {}, {}, {}, {})
            }
        }
    },
    "81_family_picker" to {
        MainScaffold(Tab.SHIELD, {}, showBottomBar = false) { p ->
            GuardianPickerScreen(pickerState.copy(kind = PickKind.FAMILY, max = 20, remaining = 19), GuardianPickerActions(), p)
        }
    },
    "57_incoming_intent" to {
        InCallScreen(InCallUiState(label = "+91 98201 44120", number = "+91 98201 44120", phase = InCallPhase.RINGING, riskScore = 0.08,
            predicted = "Likely delivery", predictedWhy = "A delivery text mentioned this number today",
            callerInfo = listOf("Not in your contacts")), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "58_shield_screening_off" to {
        MainScaffold(Tab.SHIELD, {}, badges = mapOf(Tab.MESSAGES to 4)) { p -> ShieldScreen(shieldState.copy(screeningOn = false), {}, {}, {}, {}, p) }
    },
    "59_call_summary" to {
        MainScaffold(Tab.DIALER, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            val item = sampleCalls.first().copy(note = "Parcel at the gate. Call back tomorrow at 5 pm to reschedule")
            DialerHomeScreen(
                false, {}, false, {}, DialerUiState(), KeypadActions(),
                ActivityUiState(ActivityFilterUi.ALL, listOf(item) + sampleCalls.drop(1), expandedId = 1, transcript = transcript, missedCount = 1,
                    copilot = com.altercall.ai.copilot.CallCopilot.summarize(com.altercall.ai.copilot.CallCopilot.Input(
                        who = "Ravi (Amazon delivery)", intent = CallerIntent.DELIVERY,
                        callerLines = listOf("This is Ravi from Amazon, I have your parcel at the gate.", "Please pay 499 cash on delivery."),
                        note = item.note, endedAt = 1_765_530_000_000L, flagged = false,
                    ))),
                RecentsActions(), menu, p,
            )
        }
    },
    // ── 1.3.0 Family safety, scam scripts, suggested replies, encrypted backup ──
    "60_family_safety" to {
        MainScaffold(Tab.SHIELD, {}, showBottomBar = false) { p ->
            FamilySafetyScreen(familyState, FamilyActions(), p)
        }
    },
    // 1.4.0: "Add guardians" opens a multi-select contact picker (typing a number is the small secondary option).
    "61_family_add_guardian" to {
        MainScaffold(Tab.SHIELD, {}, showBottomBar = false) { p -> GuardianPickerScreen(pickerState, GuardianPickerActions(), p) }
    },
    "62_scam_guard_guardian" to {
        val body = "123456 is your OTP for a transaction of Rs 49,999 at PAYU. Do not share it with anyone. -HDFC Bank"
        val d = com.altercall.ai.guard.OtpGuard.decide(body, com.altercall.ai.guard.CallContext(onCall = true, endedAgoMs = 0, callerKnown = false,
            callerLabel = "+91 98301 22110", callerNumber = "+919830122110", outgoing = false))!!
        AppTextScale(com.altercall.domain.FontSizePreset.LARGE) { // elder mode
            ScamGuardScreen(ScamGuardUi(d.kind, d.title, d.advice, d.maskedBody, sender = "AX-HDFCBK", callerLabel = d.callerLabel, live = d.live,
                guardianName = "Rahul", guardiansTexted = "Rahul and Priya"), ScamGuardActions())
        }
    },
    "63_shield_family_link" to {
        // Shield › Scam Guard card, which sits below the 1.2.0 screening card (07_shield_full shows the whole page).
        MainScaffold(Tab.SHIELD, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            androidx.compose.foundation.layout.Column(Modifier.padding(p).padding(horizontal = 16.dp, vertical = 12.dp)) {
                ScamGuardCard(otpGuard = true, reportsMade = 2, onToggleOtpGuard = {}, onCheck = {}, onHelplines = {}, onFamily = {})
            }
        }
    },
    "64_quick_replies" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            ThreadScreen(ThreadUiState(key = "+919876543210", title = "Mom", subtitle = "+91 98765 43210",
                messages = listOf(
                    MessageUi(1, "Beta lunch kiya?", "1:05 PM", true, MessageStatusUi.DELIVERED, "Today"),
                    MessageUi(2, "Kahan ho? Khana ready hai, sab wait kar rahe hain", "8:12 PM", false, MessageStatusUi.RECEIVED),
                ),
                label = SmsLabel.CLEAN, quickReplies = com.altercall.ai.inbox.SmartReplies.suggest("Kahan ho? Khana ready hai, sab wait kar rahe hain")),
                ThreadActions(), p)
        }
    },
    "65_check_echallan_apk" to {
        val input = "Your vehicle challan of Rs 2,000 is pending. Download mParivahan.apk from this link to pay: http://rto-pay.in/m.apk"
        MainScaffold(Tab.SHIELD, {}, showBottomBar = false) { p ->
            CheckScreen(CheckUiState(input, com.altercall.ai.guard.CheckAnything.check(input)), CheckActions(), p)
        }
    },
    "66_backup" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            BackupScreen(BackupUiState(onPhone = "4,812 texts in 213 conversations",
                result = "Backup saved: 4,812 texts, 2 guardians, 1 auto-reply and your settings. Keep the password safe."), BackupActions(), p)
        }
    },
    "67_backup_password" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            BackupScreen(BackupUiState(onPhone = "4,812 texts in 213 conversations"), BackupActions(), p)
            PasswordDialog("Choose a backup password", "Choose where to save", needConfirm = true, onConfirm = {}, onDismiss = {})
        }
    },
    "68_call_say_for_me" to {
        InCallScreen(InCallUiState(label = "+91 98201 44120", number = "+91 98201 44120", phase = InCallPhase.AI_SCREENING,
            callerInfo = listOf("Not in your contacts"),
            live = com.altercall.ai.LiveScreeningState(
                phase = com.altercall.ai.LiveScreeningState.Phase.LISTENING, level = 0.35f,
                turns = listOf(
                    com.altercall.ai.LiveScreeningState.Turn(com.altercall.domain.Speaker.AI, "Hi, this is Asha's assistant. May I know who's calling and why?", 0),
                    com.altercall.ai.LiveScreeningState.Turn(com.altercall.domain.Speaker.CALLER, "Amazon se delivery hai, parcel le ke gate pe khada hoon", 1, CallerIntent.DELIVERY),
                ),
                intent = com.altercall.domain.IntentResult(CallerIntent.DELIVERY, 0.86),
            )), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "70_guardian_picker_blocked" to {
        MainScaffold(Tab.SHIELD, {}, showBottomBar = false) { p ->
            GuardianPickerScreen(GuardianPickerUi(access = ContactsAccess.BLOCKED, remaining = 28), GuardianPickerActions(), p)
        }
    },
    "71_font_size" to {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides Density(DENSITY, com.altercall.domain.TextScale.effective(FONT_SCALE, com.altercall.domain.FontSizePreset.STANDARD)),
        ) {
            MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p ->
                SettingsScreen(SettingsPage.FONT_SIZE, CallSettingsUi(fontSize = com.altercall.domain.FontSizePreset.STANDARD), SettingsActions(), p)
            }
        }
    },
    "72_secret_vault_calls" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p -> SecretVaultScreen(vaultState, SecretVaultActions(), p) }
    },
    "73_secret_vault_contacts" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p -> SecretVaultScreen(vaultState.copy(section = VaultSection.CONTACTS), SecretVaultActions(), p) }
    },
    "74_secret_vault_apps_empty" to {
        MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p -> SecretVaultScreen(vaultState.copy(section = VaultSection.APPS), SecretVaultActions(), p) }
    },
    "75_vault_tab" to {
        MainScaffold(Tab.VAULT, {}) { p ->
            VaultScreen(
                VaultUiState(privacy = PrivacyUi(0, 0, false, sms = SmsAccessUi.ROLE_ONLY, callLogDeclared = false, keyStorage = KeyStorageUi.SECURE_HARDWARE, retentionDays = 30)),
                {}, {}, {}, {}, p,
                secretVault = {
                    SecretVaultSetupCard(SecretVaultSetupUi(codeSet = true, itemCount = 6, setLabel = "Code set 2 Dec 2026", verifiedLabel = "Code verified 18 Dec, 9:41 AM"), VaultSetupActions())
                },
            )
        }
    },
    "77_dialer_search" to {
        MainScaffold(Tab.DIALER, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            DialerHomeScreen(
                true, {}, true, {}, DialerUiState(), KeypadActions(),
                ActivityUiState(ActivityFilterUi.ALL, sampleCalls, missedCount = 1), RecentsActions(), menu, p, query = "ar",
                search = searchDialer("ar", SearchScope.ALL, SearchIndex(samplePeople, ContactUi::name, ContactUi::number), SearchIndex(sampleCalls, CallItemUi::title, CallItemUi::number)),
            )
        }
    },
    "78_font_size_compact" to {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides Density(DENSITY, com.altercall.domain.TextScale.effective(FONT_SCALE, com.altercall.domain.FontSizePreset.COMPACT)),
        ) {
            MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p ->
                SettingsScreen(SettingsPage.FONT_SIZE, CallSettingsUi(fontSize = com.altercall.domain.FontSizePreset.COMPACT), SettingsActions(), p)
            }
        }
    },
    "76_font_size_large" to {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides Density(DENSITY, com.altercall.domain.TextScale.effective(FONT_SCALE, com.altercall.domain.FontSizePreset.LARGE)),
        ) {
            MainScaffold(Tab.DIALER, {}, showBottomBar = false) { p ->
                SettingsScreen(SettingsPage.FONT_SIZE, CallSettingsUi(fontSize = com.altercall.domain.FontSizePreset.LARGE), SettingsActions(), p)
            }
        }
    },
    "69_receptionist_rules" to {
        MainScaffold(Tab.RULES, {}) { p ->
            androidx.compose.foundation.layout.Column(Modifier.padding(p).padding(horizontal = 16.dp, vertical = 12.dp)) {
                ReceptionistCard(com.altercall.ai.receptionist.ReceptionistRules(
                    delivery = com.altercall.ai.receptionist.RuleAction.ReplyAndEnd(com.altercall.ai.receptionist.ReceptionistRules.DELIVERY_REPLIES.first()),
                    scams = com.altercall.ai.receptionist.RuleAction.KeepBusy,
                )) {}
            }
        }
    },
)

// ── 1.4.0 guardian picker, font size, secret vault, privacy check ──
private val pickerContacts = com.altercall.ai.guard.GuardianPicker.build(
    listOf(
        com.altercall.ai.guard.PhoneRow(1, "Aarav Kapoor", "+91 98111 22334", "Mobile", isPrimary = true),
        com.altercall.ai.guard.PhoneRow(2, "Meera Iyer", "+91 99876 54321", "Mobile"),
        com.altercall.ai.guard.PhoneRow(2, "Meera Iyer", "022 2654 1100", "Work"),
        com.altercall.ai.guard.PhoneRow(3, "Neighbour Sunil", "+91 90040 11223", "Home"),
        com.altercall.ai.guard.PhoneRow(4, "Priya (daughter)", "+91 98200 11223", "Mobile"),
        com.altercall.ai.guard.PhoneRow(5, "Rahul (son)", "+91 98123 45678", "Mobile"),
        com.altercall.ai.guard.PhoneRow(5, "Rahul (son)", "+91 70450 99881", "Work"),
        com.altercall.ai.guard.PhoneRow(6, "Dr. Kavita Rao", "+91 98330 77661", "Mobile"),
        com.altercall.ai.guard.PhoneRow(7, "Zoya Khan", "+91 98190 44120", "Mobile"),
    ),
    listOf("+919812345678"), "91",
)
private val pickerState = GuardianPickerUi(
    access = ContactsAccess.GRANTED, contacts = pickerContacts, totalContacts = pickerContacts.size,
    selected = listOf("Meera Iyer" to 0, "Neighbour Sunil" to 0, "Priya (daughter)" to 0, "Rahul (son)" to 1).map { (name, i) ->
        val n = pickerContacts.first { it.name == name }.numbers[i]
        PickedGuardianUi(n.key, name, n.number)
    },
    remaining = 29,
)
private val vaultState = SecretVaultUi(
    section = VaultSection.CALLS, itemCount = 6, verifiedLabel = "Code verified 9:41 AM",
    contacts = listOf(VaultContactUi("+919845012345", "Dr. Anand (clinic)", 3, 1), VaultContactUi("+919900112233", "Kiran", 2, 2)),
    calls = listOf(
        VaultCallUi(1, "Dr. Anand (clinic)", "+91 98450 12345", com.altercall.domain.CallDirection.INCOMING, VaultCallStatus.ANSWERED, "9:41 AM", "4 min 12 s", null),
        VaultCallUi(2, "Kiran", "+91 99001 12233", com.altercall.domain.CallDirection.OUTGOING, VaultCallStatus.OUTGOING, "Yesterday, 6:05 PM", "12 min 40 s", "Talked about the surprise party on Saturday"),
        VaultCallUi(3, "Dr. Anand (clinic) · Reception desk, Bandra West branch", "+91 98450 12345", com.altercall.domain.CallDirection.INCOMING, VaultCallStatus.MISSED, "12 Mar, 11:20 AM", null, null),
        VaultCallUi(4, "+91 99001 12233", null, com.altercall.domain.CallDirection.INCOMING, VaultCallStatus.MESSAGE, "9 Mar, 8:02 PM", "48 s", "Asked you to call back about the results"),
    ),
    threads = listOf(VaultThreadUi("+919900112233", "Kiran", "Don't tell anyone yet!", "8:15 AM", 1)),
    notes = listOf(VaultNoteUi(1, "Gift ideas", "Watch strap, concert tickets", "Yesterday, 10:12 PM")),
)

private val familyState = FamilyUiState(
    family = listOf(GuardianUi("+91 98765 43210", "Mom"), GuardianUi("022 2654 1100", "Home landline")),
    elderMode = true, guardianAlerts = true, ownerName = "Asha",
    guardians = listOf(GuardianUi("+91 98123 45678", "Rahul (son)"), GuardianUi("+91 98200 11223", "Priya (daughter)")),
    preview = com.altercall.ai.guard.GuardianAlerts.alert("Asha", com.altercall.ai.guard.SensitiveKind.OTP, "+919830122110", 1_765_543_440_000L,
        java.util.TimeZone.getTimeZone("Asia/Kolkata")),
    lastAlert = "Test text 2 days ago, to Rahul (son), Priya (daughter)",
)

private fun shots(): List<Pair<String, @Composable () -> Unit>> = baseShots() + newShots()

private fun baseShots(): List<Pair<String, @Composable () -> Unit>> = listOf(
    "00_disclosure" to { ProminentDisclosure({}, {}) },
    "01_dialer" to {
        MainScaffold(Tab.DIALER, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            DialerHomeScreen(
                true, {}, false, {},
                DialerUiState(input = "98765 4", contacts = listOf(
                    ContactUi(1, "Mom", "+91 98765 43210"), ContactUi(2, "Arjun Mehta", "+91 98765 40021"),
                )), KeypadActions(),
                ActivityUiState(ActivityFilterUi.ALL, sampleCalls, missedCount = 1), RecentsActions(), menu, p,
            )
        }
    },
    "02_recents" to {
        MainScaffold(Tab.DIALER, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            DialerHomeScreen(
                false, {}, false, {}, DialerUiState(), KeypadActions(),
                ActivityUiState(ActivityFilterUi.ALL, sampleCalls, expandedId = 1, transcript = transcript, missedCount = 1), RecentsActions(), menu, p,
            )
        }
    },
    "03_messages" to {
        MainScaffold(Tab.MESSAGES, {}, badges = mapOf(Tab.MESSAGES to 4)) { p ->
            MessagesScreen(MessagesUiState(threads = sampleThreads, roleHeld = true, totalUnread = 4, spamCount = 2, scheduledCount = 1), MessagesActions(), menu, p)
        }
    },
    "04_thread" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            ThreadScreen(ThreadUiState(key = "+919820144120", title = "Arjun Mehta", subtitle = "+91 98201 44120", messages = threadMessages,
                label = SmsLabel.CLEAN, draft = "See you at 8! I'll grab the table near the window."), ThreadActions(), p)
        }
    },
    "05_thread_spam" to {
        MainScaffold(Tab.MESSAGES, {}, showBottomBar = false) { p ->
            ThreadScreen(ThreadUiState(key = "+14155550123", title = "+1 415 555 0123", subtitle = "Spam",
                messages = listOf(MessageUi(1, "URGENT: your account will be suspended. Verify your details at bit.ly/3xYz now", "8:15 AM", false, MessageStatusUi.RECEIVED, "Today")),
                label = SmsLabel.SPAM, labelReason = "Shortened link hides the destination"), ThreadActions(), p)
        }
    },
    "06_messages_setup" to {
        MainScaffold(Tab.MESSAGES, {}) { p -> MessagesScreen(MessagesUiState(roleHeld = false), MessagesActions(), menu, p) }
    },
    "07_shield" to {
        MainScaffold(Tab.SHIELD, {}, badges = mapOf(Tab.MESSAGES to 4)) { p -> ShieldScreen(shieldState, {}, {}, {}, {}, p) }
    },
    "08_role_disclosure" to {
        DialogFrame({ MainScaffold(Tab.SHIELD, {}) { p -> ShieldScreen(shieldState, {}, {}, {}, {}, p) } },
            Icons.Filled.VerifiedUser, roleDisclosureTitle(RoleKind.SMS), "Continue") { RoleDisclosureBody(RoleKind.SMS) }
    },
    "09_role_fallback" to {
        DialogFrame({ MainScaffold(Tab.SHIELD, {}) { p -> ShieldScreen(shieldState, {}, {}, {}, {}, p) } },
            Icons.Filled.Settings, roleFallbackTitle(RoleKind.DIALER), "Open settings") { RoleFallbackBody(RoleKind.DIALER, RoleFallbackReason.IGNORED) }
    },
    "10_rules" to {
        MainScaffold(Tab.RULES, {}) { p ->
            RulesScreen(RulesUiState(
                rules = listOf(
                    RuleUi(1, RuleType.PREFIX_BLOCK, "+91140", "Telemarketing series (TRAI 140)"),
                    RuleUi(2, RuleType.BLOCK, "+14155550199", "Spoofed IRS caller"),
                    RuleUi(3, RuleType.ALLOW, "+919820144120", "Building security"),
                ),
                sensitivity = Sensitivity.BALANCED, userName = "Deep",
                greeting = ScreeningStateMachine.Script.DEFAULT_GREETING, retentionDays = 30, biometricLock = true,
                voice = VoiceUi(voiceOptions, "kokoro:af_heart", 1.05f, "Kokoro-82M · ready", "SHA-256 verified · bundled · 152 MB · RTF 0.31", Check.OK),
            ), { _, _, _ -> }, {}, { _, _ -> }, {}, {}, p)
        }
    },
    "11_vault_simulator" to {
        MainScaffold(Tab.VAULT, {}) { p ->
            VaultScreen(VaultUiState(
                privacy = PrivacyUi(0, 0, false, sms = SmsAccessUi.ROLE_ONLY, callLogDeclared = false,
                    keyStorage = KeyStorageUi.STRONGBOX, retentionDays = 30),
                simulator = SimulatorUiState(running = true, live = LiveScreeningState(
                    phase = LiveScreeningState.Phase.THINKING, turns = liveTurns,
                    intent = IntentResult(CallerIntent.BANK_VERIFIED, 0.83, listOf("clinic", "appointment")),
                    sttMode = LiveScreeningState.SttMode.ON_DEVICE, voiceLabel = "Kokoro · Heart",
                )),
            ), {}, {}, {}, {}, p)
        }
    },
    "12_live_screening" to {
        InCallScreen(InCallUiState(
            label = "+91 98201 77310", number = null, phase = InCallPhase.AI_SCREENING, elapsedLabel = "00:14",
            riskScore = 0.46, live = LiveScreeningState(
                phase = LiveScreeningState.Phase.LISTENING, turns = liveTurns.take(1),
                partial = "Hello, I'm calling from the clinic about", level = 0.6f,
            ),
        ), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "13_takeover" to {
        InCallScreen(InCallUiState(
            label = "Clinic (Dr. Rao)", number = "+91 98201 77310", phase = InCallPhase.AI_ESCALATED, elapsedLabel = "00:21",
            riskScore = 0.22, summary = "Unknown caller · Bank / institution — \"calling from the clinic about your appointment tomorrow\"",
            live = LiveScreeningState(phase = LiveScreeningState.Phase.ESCALATED, turns = liveTurns + LiveScreeningState.Turn(Speaker.AI, "Thank you. Please hold while I connect you.", 0),
                intent = IntentResult(CallerIntent.BANK_VERIFIED, 0.83)),
        ), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "14_incoming" to {
        InCallScreen(InCallUiState(label = "Arjun Mehta", number = "+91 98765 40021", phase = InCallPhase.RINGING), {}, {}, {}, {}, {}, {}, {}, {})
    },
    "15_ongoing" to {
        InCallScreen(InCallUiState(label = "Mom", number = "+91 98765 43210", phase = InCallPhase.ACTIVE, elapsedLabel = "04:32", speaker = true), {}, {}, {}, {}, {}, {}, {}, {})
    },
)
