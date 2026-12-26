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

/** [go] is empty until the screen is built. */
class Tile(val icon: String, val label: String, val go: String = "")

val categories = listOf(
    Tile("\uD83D\uDCB0", "Money", "c:Money"),
    Tile("\uD83D\uDC65", "Members", "c:Members"),
    Tile("\uD83C\uDFDB\uFE0F", "Governance", "c:Governance"),
    Tile("\uD83D\uDCAC", "Messages", "c:Messages"),
    Tile("\u2699\uFE0F", "Settings", "c:Settings"),
)

/**
 * What this person's office has been given. The server enforces the same rights;
 * this only keeps tools that are not theirs out of sight.
 */
class Access(private val role: String, private val permissions: Set<String>, private val law: JSONObject) {
    fun has(permission: String) = permission in permissions

    val official get() = role != "member"

    private fun listed(section: String, key: String, vararg default: String): Boolean {
        val a = law.optJSONObject(section)?.optJSONArray(key) ?: return role in default
        return (0 until a.length()).any { a.getString(it) == role }
    }

    /** Settings managers, and offices the group allows to propose this rule. */
    private fun rule(key: String) = has("settings.manage") ||
        law.optJSONObject("controls")?.optJSONObject(key)?.optJSONArray("proposers")?.let { a ->
            (0 until a.length()).any { a.getString(it) == role }
        } == true

    fun allows(go: String, label: String): Boolean = when {
        go == "members" -> has("members.read_all") || has("members.register")
        go == "archive" -> has("members.manage") || has("audit.read")
        go == "s:period" -> rule("savings") || listed("savings", "closer_roles")
        go == "a:schedule_meeting" || label == "Attendance" -> listed("meetings", "recorder_roles", "chief_admin", "secretary")
        go == "s:picture" -> listed("image", "uploader_roles", "chief_admin")
        go == "s:waiting" -> role != "member"
        go == "s:offices" || go == "s:ready" || go == "s:controls" || go == "s:amendment" -> has("settings.manage")
        go == "s:seats" || go == "s:roleaccept" -> rule("checks")
        go == "s:officemethod" -> rule("leadership")
        go in setOf("s:details", "s:pin", "s:notify") -> true
        go.startsWith("s:") -> rule(go.drop(2))
        label == "Phone codes" || label == "Leaving members" -> has("members.manage")
        label in setOf("Projects", "Shares", "Outside borrowing", "Subscriptions", "Close group") -> has("settings.manage")
        else -> true
    }
}

/** Until the role is known, only what every member has is shown. */
val noAccess = Access("member", emptySet(), JSONObject())

fun tiles(category: String, canRecord: Boolean, access: Access): List<Tile> =
    (allTiles(category, canRecord) +
        if (category == "Messages" && !access.official) listOf(Tile("\uD83D\uDCA1", "Suggest", "a:submit_suggestion")) else emptyList())
        .filter { access.allows(it.go, it.label) }

private fun allTiles(category: String, canRecord: Boolean): List<Tile> = when (category) {
    "Money" -> listOfNotNull(
        if (canRecord) Tile("\u2795", "Record payment", "record") else null,
        if (canRecord) Tile("\uD83D\uDCB8", "Pay out and fines", "payouts") else null,
        Tile("\uD83C\uDFE6", "Loan rules", "s:loans"),
        Tile("\uD83C\uDD98", "Ask for help", "a:request_social_claim"),
        Tile("\u2764\uFE0F", "Social fund", "s:social_fund"),
        Tile("\uD83D\uDCC5", "Work period", "s:period"),
        Tile("\u26A0\uFE0F", "Fines", "s:fines"),
        Tile("\uD83C\uDF81", "Share-out", "s:shareout"),
        Tile("\uD83E\uDDEE", "Cash counts", "s:cash"),
        Tile("\uD83D\uDCD2", "Opening balances", "s:opening"),
        Tile("\u2705", "Payout approval", "s:payout_approval"),
        Tile("\uD83C\uDFD7\uFE0F", "Projects"),
        Tile("\uD83D\uDCC8", "Shares"),
        Tile("\uD83C\uDFE7", "Outside borrowing"),
        Tile("\uD83D\uDD01", "Subscriptions"),
    )
    "Members" -> listOf(
        Tile("\uD83D\uDC65", "Register and list", "members"),
        Tile("\uD83D\uDCDD", "Registration form", "s:membership"),
        Tile("\uD83D\uDD11", "Office powers", "s:offices"),
        Tile("\uD83E\uDE91", "Number of officials", "s:seats"),
        Tile("\uD83D\uDCF1", "Phone codes"),
        Tile("\uD83D\uDEAA", "Leaving members"),
        Tile("\uD83D\uDDC4\uFE0F", "Suspended and removed", "archive"),
    )
    "Governance" -> listOf(
        Tile("\u2714\uFE0F", "Approvals", "approvals"),
        Tile("\u23F3", "Changes waiting", "s:waiting"),
        Tile("\uD83D\uDCE6", "Ready setups", "s:ready"),
        Tile("\uD83D\uDD18", "Features", "s:features"),
        Tile("\uD83D\uDCC6", "Call meeting", "a:schedule_meeting"),
        Tile("\uD83D\uDCCB", "Meeting rules", "s:meetings"),
        Tile("\uD83D\uDE4B", "Attendance"),
        Tile("\uD83D\uDDF3\uFE0F", "Polls and voting"),
        Tile("\uD83D\uDCA1", "Suggest", "a:submit_suggestion"),
        Tile("\uD83C\uDFC6", "Elections", "s:leadership"),
        Tile("\uD83D\uDC64", "Choosing offices", "s:officemethod"),
        Tile("\uD83D\uDEE1\uFE0F", "Safety checks", "s:checks"),
        Tile("\uD83E\uDD1D", "Accepting a role", "s:roleaccept"),
        Tile("\u270D\uFE0F", "Who decides rules", "s:controls"),
        Tile("\uD83D\uDD04", "Changing rules", "s:amendment"),
        Tile("\uD83E\uDDED", "Mode", "s:modes"),
        Tile("\uD83D\uDCDC", "Written rules", "s:custom"),
        Tile("\uD83D\uDD12", "Close group"),
    )
    "Messages" -> listOf(
        Tile("\uD83D\uDCE4", "Send", "a:send_message"),
        Tile("\uD83D\uDCE5", "Inbox"),
        Tile("\uD83D\uDD14", "Notifications"),
        Tile("\uD83D\uDCD0", "Message rules", "s:messages"),
    )
    else -> listOf(
        Tile("\uD83E\uDEAA", "My details", "s:details"),
        Tile("\uD83D\uDD22", "PIN", "s:pin"),
        Tile("\uD83D\uDD15", "Notifications on/off", "s:notify"),
        Tile("\uD83D\uDDBC\uFE0F", "Group image", "s:picture"),
        Tile("\uD83D\uDCF7", "Who uploads image", "s:image"),
        Tile("\u2753", "Help", "help"),
        Tile("\uD83D\uDCE3", "Complaints", "complaints"),
        Tile("\uD83D\uDCC4", "Downloads", "downloads"),
        Tile("\uD83D\uDD10", "Privacy", "privacy"),
        Tile("\uD83D\uDD03", "Refresh", "refresh"),
        Tile("\uD83D\uDEB6", "Sign out", "signout"),
    )
}

@Composable
fun TileGrid(items: List<Tile>, onPick: (String) -> Unit) {
    var note by remember { mutableStateOf("") }
    Glass {
        items.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { t ->
                    Column(
                        Modifier.weight(1f).clickable { if (t.go.isEmpty()) note = "${t.label} is coming soon." else onPick(t.go) }
                            .alpha(if (t.go.isEmpty()) 0.4f else 1f).padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(58.dp)
                                .background(Brush.verticalGradient(listOf(Color(0xFF11958E), Color(0xFF052E36))), RoundedCornerShape(18.dp))
                                .border(1.5.dp, Color(0xFFE8B844), RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text(t.icon, fontSize = 30.sp) }
                        Text(t.label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (note.isNotEmpty()) Text(note)
    }
}

