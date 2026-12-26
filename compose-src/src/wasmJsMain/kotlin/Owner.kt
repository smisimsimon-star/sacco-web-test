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


private val groupSections = listOf(
    "Group" to listOf("name" to "Group name", "group_code" to "Group code (3 to 8 letters or numbers)", "type" to "Group type", "date_formed" to "Date formed"),
    "Legal" to listOf("reg_number" to "Registration number", "reg_authority" to "Registration authority"),
    "Location" to listOf("district" to "District", "sub_county" to "Sub-county", "parish" to "Parish", "village" to "Village", "meeting_point" to "Meeting point"),
    "Meetings" to listOf("meeting_day" to "Day", "meeting_time" to "Time", "meeting_frequency" to "How often"),
    "Members" to listOf("members_total" to "Total", "members_women" to "Women", "members_men" to "Men"),
    "Contact person" to listOf("chair_name" to "Full name", "chair_phone" to "Phone"),
    "Consent" to listOf("consent_by" to "Who agreed to give these details"),
)
private val groupFields = groupSections.flatMap { it.second }
private val optional = groupFields.map { it.first }.toSet() - setOf("name", "group_code", "chair_name", "chair_phone")

/** The platform owner creates groups. They see group names and member counts, never money. */
@Composable
fun OwnerScreen(token: String, codes: List<String>, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var showCodes by remember { mutableStateOf(codes.isNotEmpty()) }
    var groups by remember { mutableStateOf<JSONArray?>(null) }
    val typed = remember { mutableStateMapOf<String, String>() }
    var message by remember { mutableStateOf("") }
    var created by remember { mutableStateOf<String?>(null) }
    var registration by remember { mutableStateOf<JSONObject?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var replacement by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmCode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var screen by remember { mutableStateOf("home") }
    var picked by remember { mutableStateOf<JSONObject?>(null) }
    BackHandler(enabled = !busy) { if (screen == "home") onBack() else screen = if (screen == "detail") "groups" else "home" }

    fun run(work: suspend () -> Unit) {
        busy = true
        message = ""
        scope.launch {
            try { work() } catch (e: Exception) { message = "No answer. Check your internet, and the group list, before trying again." }
            busy = false
        }
    }
    suspend fun send(body: JSONObject) = withContext(Dispatchers.IO) { ownerCall(body, token) }
    suspend fun refresh() {
        groups = send(JSONObject().put("action", "overview")).optJSONArray("groups")
    }

    LaunchedEffect(token) { run { refresh() } }
    var backgroundVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(token, backgroundVersion) {
        val me = Session("", token, "")
        GroupImage.bitmap = withContext(Dispatchers.IO) { fetchPicture(me, "avatars/${userId(me)}/background") }?.asImageBitmap()
    }
    DisposableEffect(Unit) { onDispose { GroupImage.bitmap = null } }

    val tiles = listOf(
        Triple("new", "\u2795", "New group"), Triple("groups", "\uD83D\uDC65", "Groups"),
        Triple("form", "\uD83D\uDCDD", "Registration form"), Triple("status", "\uD83D\uDEA6", "Group status"),
        Triple("location", "\uD83D\uDCCD", "Locations"), Triple("account", "\uD83D\uDD11", "My account"),
        Triple("complaints", "\uD83D\uDCE3", "Complaints"),
    )

    val uri = androidx.compose.ui.platform.LocalUriHandler.current

    Page {
        Text(if (screen == "detail") "Group details" else tiles.firstOrNull { it.first == screen }?.third ?: "Platform owner",
            style = MaterialTheme.typography.headlineMedium)
        if (message.isNotEmpty()) Glass(solid = true) { Text(message) }
        if (showCodes) Glass(solid = true) {
            Text("Recovery codes. Write them on paper and keep it away from this phone. Each works once. They are not shown again.")
            SelectionContainer { Text(codes.joinToString("\n")) }
            TextButton(onClick = { showCodes = false }) { Text("I have written them down") }
        }
        val list = groups
        when (screen) {
            "home" -> tiles.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (key, icon, label) ->
                        ElevatedCard(onClick = { screen = key }, modifier = Modifier.weight(1f).height(120.dp)) {
                            Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                                Text(icon, fontSize = 36.sp)
                                Text(label)
                            }
                        }
                    }
                }
            }
            "new" -> {
                created?.let { text ->
                    Glass(solid = true) {
                        SelectionContainer { Text(text) }
                        Copy("Copy all", text)
                    }
                }
                Glass {
                    Text("Needed: group name, group code, contact name and phone. The rest is optional.")
                    groupSections.forEach { (title, fields) ->
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        fields.forEach { (key, label) ->
                            OutlinedTextField(typed[key] ?: "", { typed[key] = it }, label = { Text(if (key in optional) "$label (optional)" else label) }, singleLine = true)
                        }
                    }
                    Button(enabled = !busy && groupFields.all { it.first in optional || !typed[it.first].isNullOrBlank() }, onClick = {
                        run {
                            val body = JSONObject().put("action", "register_group")
                            groupFields.forEach { body.put(it.first, typed[it.first].orEmpty().trim()) }
                            val r = send(body)
                            if (r.optBoolean("ok")) {
                                created = "Contact person\nAccount ID: ${r.getString("chair_account_id")}\nCode: ${r.getString("activation_code")}"
                                typed.clear()
                                refresh()
                            } else message = "Not created: " + r.optString("detail").ifEmpty { r.optString("error") }
                        }
                    }) { Text("Create group") }
                }
            }
            "groups", "form" -> if (list != null) {
                if (screen == "form") Text("Tap a group to see its registration form.")
                if (list.length() == 0) Text("No groups yet.")
                for (i in 0 until list.length()) {
                    val g = list.getJSONObject(i)
                    ElevatedCard(onClick = { picked = g; registration = null; loaded = false; typed.clear(); screen = "detail" }, modifier = Modifier.fillMaxWidth()) {
                        Text("\uD83D\uDC65  " + g.optString("name"), Modifier.padding(16.dp))
                    }
                }
            }
            "detail" -> picked?.let { g ->
                Glass {
                    Text(g.optString("name"), style = MaterialTheme.typography.titleMedium)
                    Text("Code: ${g.optString("group_code")}")
                    Text("District: ${g.optString("district")}")
                    Text("Status: ${g.optString("status")}")
                    Text("Active members: ${g.optInt("active_members")}")
                }
                val id = g.optString("tenant_id")
                Glass {
                    Text("Contact person lost the first code?", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(enabled = !busy, onClick = { confirmCode = true }) { Text("Give a new code") }
                    replacement?.takeIf { it.first == id }?.let { (_, text) ->
                        SelectionContainer { Text(text) }
                        Copy("Copy both", text)
                    }
                }
                if (confirmCode) AlertDialog(
                    onDismissRequest = { confirmCode = false },
                    title = { Text("Give a new code?") },
                    text = { Text("The old code stops working. Give the new one only to the contact person.") },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmCode = false
                            replacement = null
                            run {
                                try {
                                    val r = withContext(Dispatchers.IO) {
                                        JSONArray(call(Session("", token, ""), "owner_reissue_chair_code", JSONObject().put("p_tenant", id))).getJSONObject(0)
                                    }
                                    replacement = id to "Account ID: ${r.getString("account_id")}\nCode: ${r.getString("code")}"
                                } catch (e: Refused) {
                                    message = e.message ?: "Not accepted."
                                }
                            }
                        }) { Text("Yes") }
                    },
                    dismissButton = { TextButton(onClick = { confirmCode = false }) { Text("No") } },
                )
                LaunchedEffect(id) {
                    val r = withContext(Dispatchers.IO) { runCatching { ownerCall(JSONObject().put("action", "group_details").put("tenant_id", id), token) }.getOrNull() }
                    loaded = r?.optBoolean("ok") == true
                    registration = r?.optJSONObject("registration")
                    if (!loaded) message = "Could not load the registration details."
                }
                val reg = registration
                if (reg != null) Glass {
                    groupFields.forEach { (key, label) ->
                        val title = groupSections.first { s -> s.second.any { it.first == key } }.first
                        Text("$title, ${label.lowercase()}: ${reg.optString(key).ifEmpty { "Not filled" }}")
                    }
                    if (reg.has("consent_date")) Text("Consent date: ${reg.optString("consent_date")}")
                } else if (loaded) Text("Registered before this form; no extra details.")
            }
            "location" -> if (list != null) {
                Text("Tap a group to search its meeting place in Google Maps.")
                for (i in 0 until list.length()) {
                    val g = list.getJSONObject(i)
                    ElevatedCard(onClick = {
                        run {
                            val reg = send(JSONObject().put("action", "group_details").put("tenant_id", g.optString("tenant_id"))).optJSONObject("registration")
                            val place = listOf("meeting_point", "village", "parish", "sub_county").map { reg?.optString(it).orEmpty() } + g.optString("district") + "Uganda"
                            val query = place.filter { it.isNotBlank() && it != "null" }.joinToString(", ")
                            uri.openUri("https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(query, "UTF-8"))
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("\uD83D\uDCCD  " + g.optString("name"), Modifier.padding(16.dp)) }
                }
            }
            "account" -> Glass {
                val me = Session("", token, "")
                MyPicture(me)
                PictureButton(me, "avatars/${userId(me)}/background", "Choose my background picture") { backgroundVersion++ }
                Text("Your ID: OWNER-001")
                Text("You sign in with your PIN on this approved phone.")
                Text("New phone: tap 'First time or new phone' and enter your ID, one recovery code and a new PIN.")
            }
            "complaints" -> OwnerComplaints(Session("", token, ""))
            else -> OwnerStatus(Session("", token, ""), list) { run { refresh() } }
        }
        if (busy) CircularProgressIndicator()
        if (screen == "home") TextButton(onClick = onBack, enabled = !busy) { Text("Sign out") }
        else TextButton(onClick = { screen = if (screen == "detail") "groups" else "home" }, enabled = !busy) { Text("Back") }
    }
}
