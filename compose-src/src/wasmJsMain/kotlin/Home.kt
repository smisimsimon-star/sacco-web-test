package app
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import kotlinx.serialization.json.*

@Composable
fun Glass(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
    ) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
fun Page(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).drawBehind {
        drawCircle(Color(0x591D9E75), size.width * 0.45f, Offset(size.width, size.height * 0.05f))
        drawCircle(Color(0x597F77DD), size.width * 0.5f, Offset(0f, size.height * 0.5f))
        drawCircle(Color(0x59EF9F27), size.width * 0.4f, Offset(size.width, size.height * 0.95f))
    }) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

private class HomeData(val access: Access, val canRecord: Boolean, val home: JSONObject, val payments: JSONArray)

private suspend fun load(s: Session): HomeData {
    val people = rows(s, "memberships?select=id,role_id&user_id=eq.${userId(s)}&tenant_id=eq.${s.tenantId}").getJSONObject(0)
    val role = rows(s, "roles?select=key,permissions&id=eq.${people.getString("role_id")}").getJSONObject(0)
    val p = role.getJSONArray("permissions")
    val law = runCatching { rows(s, "group_settings?select=bylaws&tenant_id=eq.${s.tenantId}").getJSONObject(0).getJSONObject("bylaws") }.getOrDefault(JSONObject())
    val access = Access(role.getString("key"), (0 until p.length()).map { p.getString(it) }.toSet(), law)
    val options = runCatching { call(s, "record_options") }.getOrNull()
    val payments = rows(s, "ledger_entries?select=receipt_no,entry_type,amount,direction&membership_id=eq.${people.getString("id")}&order=created_at.desc&limit=50")
    return HomeData(access, options?.optBoolean("allowed") == true, call(s, "member_home"), payments)
}

@Composable
fun Home(session: Session, onSignOut: () -> Unit) {
    var data by remember { mutableStateOf<HomeData?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var category by remember { mutableStateOf("") }
    var mine by remember { mutableStateOf(false) }
    var hide by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var members by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        data = runCatching { load(session) }.getOrNull()
        failed = data == null
    }
    fun figure(v: Long) = if (hide) "••••" else money(v)
    val pick: (String) -> Unit = { go ->
        note = ""
        when {
            go.startsWith("c:") -> category = go.drop(2)
            go == "refresh" -> { category = ""; data = null; attempt++ }
            go == "signout" -> onSignOut()
            go == "members" -> members = true
            else -> note = "This screen is not on the web yet."
        }
    }
    if (members) {
        MembersPage(session) { members = false; attempt++ }
        return
    }
    key(category, mine) {
        Page {
            val d = data
            if (d == null) {
                if (failed) {
                    Text("Could not load your records. Check your internet.")
                    Button(onClick = { attempt++ }) { Text("Try again") }
                    TextButton(onClick = onSignOut) { Text("Sign out") }
                } else CircularProgressIndicator()
            } else if (mine) {
                Text("My profile", style = MaterialTheme.typography.headlineMedium)
                Text("Account ID: ${session.accountId}")
                Glass {
                    TextButton(onClick = { hide = !hide }) { Text(if (hide) "Show figures" else "Hide figures") }
                    Text("Savings: ${figure(d.home.optLong("savings"))}")
                    Text("Loan I owe: ${figure(d.home.optLong("loan"))}")
                    Text("Social fund: ${figure(d.home.optLong("social"))}")
                    val s = d.home.optJSONObject("shareout")
                    Text("Share-out: " + if (s == null) "None yet" else figure(s.optLong("amount")))
                }
                for (i in 0 until d.payments.length()) {
                    val e = d.payments.getJSONObject(i)
                    Glass {
                        Text(e.optString("entry_type").replace('_', ' ').replaceFirstChar { it.uppercase() } + ", receipt ${e.optLong("receipt_no")}")
                        Text((if (e.optString("direction") == "out") "- " else "") + figure(e.optLong("amount")), style = MaterialTheme.typography.titleMedium)
                    }
                }
                TextButton(onClick = { mine = false }) { Text("Back") }
            } else if (category.isNotEmpty()) {
                Text(category, style = MaterialTheme.typography.headlineMedium)
                TileGrid(tiles(category, d.canRecord, d.access), pick)
                if (note.isNotEmpty()) Text(note)
                TextButton(onClick = { category = ""; note = "" }) { Text("Back") }
            } else {
                Glass {
                    Text(d.home.optString("group"), style = MaterialTheme.typography.titleLarge)
                    Text(d.home.optString("name"))
                }
                if (!d.access.official) Glass {
                    Text("My savings")
                    Text(figure(d.home.optLong("savings")), style = MaterialTheme.typography.headlineLarge)
                    TextButton(onClick = { hide = !hide }) { Text(if (hide) "Show" else "Hide") }
                }
                Button(onClick = { mine = true }, modifier = Modifier.fillMaxWidth()) { Text("My profile") }
                val shown = categories.filter { tiles(it.label, false, d.access).isNotEmpty() && (d.access.official || it.label != "Governance") }
                TileGrid(shown + Tile("\u2B50", "Our leaders", "leaders"), pick)
                if (note.isNotEmpty()) Text(note)
            }
        }
    }
}
