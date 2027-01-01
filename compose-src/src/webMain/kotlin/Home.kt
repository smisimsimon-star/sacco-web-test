package app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


@Composable
fun Glass(solid: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = if (solid) 1f else if (GroupImage.bitmap != null) 0.85f else 0.55f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
    ) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
fun Page(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawCircle(Color(0x591D9E75), size.width * 0.45f, Offset(size.width, size.height * 0.05f))
            drawCircle(Color(0x597F77DD), size.width * 0.5f, Offset(0f, size.height * 0.5f))
            drawCircle(Color(0x59EF9F27), size.width * 0.4f, Offset(size.width, size.height * 0.95f))
        },
    ) {
        GroupImage.bitmap?.let {
            androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun Item(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label, Modifier.fillMaxWidth()) }
}

@Composable
private fun Line(title: String, value: String, note: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title)
        Spacer(Modifier.width(8.dp))
        Help(title, note)
        Spacer(Modifier.weight(1f))
        Text(value)
    }
}

@Composable
fun Home(session: Session, onSignOut: () -> Unit) {
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var options by remember { mutableStateOf<JSONObject?>(null) }
    var extra by remember { mutableStateOf<JSONObject?>(null) }
    var screen by remember { mutableStateOf("home") }
    var category by remember { mutableStateOf("") }
    var access by remember { mutableStateOf(noAccess) }

    LaunchedEffect(attempt) {
        failed = false
        access = withContext(Dispatchers.IO) { runCatching { loadAccess(session) }.getOrDefault(noAccess) }
        options = withContext(Dispatchers.IO) { runCatching { recordOptions(session) }.getOrNull() }
        data = withContext(Dispatchers.IO) { runCatching { memberHome(session) }.getOrNull() }
        failed = data == null
        GroupImage.bitmap = withContext(Dispatchers.IO) { GroupImage.load(session) }
        extra = withContext(Dispatchers.IO) { runCatching { homeExtras(session) }.getOrNull() }
    }

    val current = options
    if (screen == "record" && current != null) {
        RecordPayment(session, current) { screen = "home"; attempt++ }
        return
    }
    if (screen == "checks") {
        MoneyChecksPage(session) { screen = "home"; attempt++ }
        return
    }
    if (screen == "shareopening") {
        ShareOpeningPage(session) { screen = "home"; attempt++ }
        return
    }
    if (screen in communityScreens) {
        CommunityPage(session, screen) { screen = "home"; attempt++ }
        return
    }
    if (screen in extraScreens) {
        ExtraPage(session, screen, access) { screen = "home"; attempt++ }
        return
    }
    if (screen == "payouts") {
        PayoutsPage(session) { screen = "home"; attempt++ }
        return
    }
    if (screen == "approvals") {
        ApprovalsPage(session) { screen = "home"; attempt++ }
        return
    }
    if (screen.startsWith("a:")) {
        ActionsPage(session, screen.drop(2)) { screen = "home"; attempt++ }
        return
    }
    if (screen == "members") {
        MembersPage(session) { screen = "home"; attempt++ }
        return
    }
    if (screen == "leaders") {
        LeadersPage(session) { screen = "home" }
        return
    }
    if (screen == "archive") {
        MemberArchivePage(session) { screen = "home"; attempt++ }
        return
    }
    if (screen == "complaints") {
        ComplaintsPage(session) { screen = "home" }
        return
    }
    if (screen == "downloads") {
        DownloadsPage(session) { screen = "home"; attempt++ }
        return
    }
    if (screen == "privacy") {
        PrivacyPage(session) { screen = "home" }
        return
    }
    if (screen == "help") {
        HelpPage(session) { screen = "home" }
        return
    }
    if (screen == "mine") {
        MyMoney(session, data, { screen = it }) { screen = "home" }
        return
    }
    if (screen.startsWith("s:")) {
        SettingsScreen(session, screen.drop(2)) { screen = "home"; attempt++ }
        return
    }

    val pick: (String) -> Unit = { go ->
        when {
            go.startsWith("c:") -> category = go.drop(2)
            go == "refresh" -> attempt++
            go == "signout" -> { GroupImage.bitmap = null; onSignOut() }
            else -> screen = go
        }
    }
    BackHandler(enabled = category.isNotEmpty()) { category = "" }
    Page {
        val d = data
        if (category.isNotEmpty()) {
            Text(category, style = MaterialTheme.typography.headlineMedium)
            if (category == "Settings") ToolSearch(access, current?.optBoolean("allowed") == true, pick)
            if (category == "Money" && access.has("ledger.read_all")) GroupMoney(session, attempt)
            TileGrid(tiles(category, current?.optBoolean("allowed") == true, access), pick)
            TextButton(onClick = { category = "" }) { Text("Back") }
        } else {
            Glass {
                Text(if (d == null) "Welcome" else d.optString("group"), style = MaterialTheme.typography.titleLarge)
                if (d != null) Text(d.optString("name"))
            }
            if (d != null) {
                PrivacyPrompt(session) { screen = "privacy" }
                Offers(session, attempt) { attempt++ }
                Approvals(extra) { screen = "approvals" }
                OwnPayments(session, attempt) { attempt++ }
                if (access.official) Button(onClick = { screen = "mine" }, modifier = Modifier.fillMaxWidth()) { Text("My profile") }
                else {
                Glass {
                    Text("My savings")
                    Text(privateMoney(d.optLong("savings")), style = MaterialTheme.typography.headlineLarge)
                    Eye(!Privacy.hideMoney) { Privacy.hideMoney = !Privacy.hideMoney }
                }
                    Button(onClick = { screen = "mine" }, modifier = Modifier.fillMaxWidth()) { Text("My profile") }
                }
            } else if (failed) {
                Text("Could not load your records. Check your internet, then open Settings and tap Refresh.")
            } else {
                CircularProgressIndicator()
            }
            if (d != null) MyWork(access, current?.optBoolean("allowed") == true, pick)
            val shown = categories.filter { tiles(it.label, false, access).isNotEmpty() && (access.official || it.label != "Governance") }
            TileGrid(shown + Tile("\u2B50", "Our leaders", "leaders"), pick)
        }
    }
}

@Composable
private fun Approvals(extra: JSONObject?, onReview: () -> Unit) {
    val list = extra?.optJSONArray("approvals") ?: return
    if (list.length() == 0) return
    Glass {
        Text("Waiting for your approval: ${list.length()}", style = MaterialTheme.typography.titleMedium)
        for (i in 0 until list.length()) Text(list.getJSONObject(i).optString("title"))
        Button(onClick = onReview) { Text("Review") }
    }
}

@Composable
private fun WorkPeriod(extra: JSONObject?) {
    val p = extra?.optJSONObject("period") ?: return
    Glass {
        if (!p.has("id")) Text("No work period is open.")
        else {
            Text("Work period: open", style = MaterialTheme.typography.titleMedium)
            Line("Ends", p.optString("ends_on"), "The last day of this saving period.")
            Line("Next saving day", p.optString("next", "None left"), "The next day your group expects a saving from you.")
            Line("Missed savings", p.optInt("missed").toString(), "Saving days that passed without full payment.")
        }
    }
}

@Composable
private fun Recent(extra: JSONObject?) {
    val list = extra?.optJSONArray("recent") ?: return
    if (list.length() == 0) return
    Text("Recent payments")
    Glass {
        for (i in 0 until list.length()) {
            val e = list.getJSONObject(i)
            val kind = e.optString("entry_type").replace('_', ' ').replaceFirstChar(Char::uppercase)
            Row(Modifier.padding(vertical = 4.dp)) {
                Text("$kind, receipt ${e.optLong("receipt_no")}", Modifier.weight(1f))
                Text((if (e.optString("direction") == "out") "- " else "") + money(e.optLong("amount")))
            }
        }
    }
}

@Composable
private fun HelpPage(session: Session, onBack: () -> Unit) {
    var step by remember { mutableStateOf("question") }
    var owner by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(Unit) { owner = withContext(Dispatchers.IO) { runCatching { contacts(session) }.getOrNull() } }
    BackHandler { onBack() }
    Page {
        Text("Help", style = MaterialTheme.typography.headlineMedium)
        Glass {
            if (step == "question") Item("How do I record a payment?") { step = "answer" }
            else {
                Text("Officials who are allowed: open Money, tap Record payment, choose the member and what it is for, enter the amount, then Save.")
                Spacer(Modifier.height(12.dp))
                when (step) {
                    "answer" -> {
                        Text("Was this helpful?")
                        Row {
                            TextButton(onClick = { step = "yes" }) { Text("Yes") }
                            TextButton(onClick = { step = "no" }) { Text("No") }
                        }
                    }
                    "yes" -> Text("Thank you.")
                    else -> {
                        Text("Contact the platform owner")
                        val c = owner
                        if (c == null) Text("Contact details have not been added yet.")
                        else listOf("email" to "Email", "phone" to "Phone", "whatsapp" to "WhatsApp").forEach { (k, name) ->
                            if (!c.isNull(k)) androidx.compose.foundation.text.selection.SelectionContainer { Text("$name: ${c.optString(k)}") }
                        }
                    }
                }
            }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

fun money(v: Long): String = "UGX " + (if (v < 0) "-" else "") + v.toString().removePrefix("-").reversed().chunked(3).joinToString(",").reversed()
