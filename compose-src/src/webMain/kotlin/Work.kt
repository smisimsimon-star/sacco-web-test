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

/** What the group holds. Only shown to offices that may read the whole ledger; the server checks too. */
@Composable
fun GroupMoney(session: Session, attempt: Int) {
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        data = withContext(Dispatchers.IO) { runCatching { groupMoney(session) }.getOrNull() }
        failed = data == null
    }
    Glass {
        Text("Group money", style = MaterialTheme.typography.titleMedium)
        val d = data
        if (d != null) {
            Text("Total money held")
            Text(privateMoney(d.optLong("total")), style = MaterialTheme.typography.headlineLarge)
            Eye(!Privacy.hideMoney) { Privacy.hideMoney = !Privacy.hideMoney }
            Amount("Cash", d.optLong("cash"))
            Amount("Bank", d.optLong("bank"))
            Amount("Mobile money", d.optLong("mobile"))
            if (d.optLong("other") != 0L) Amount("Other", d.optLong("other"))
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Amount("Total savings", d.optLong("savings"))
            Amount("Loans given out", d.optLong("loans"))
            Amount("Fines", d.optLong("fines"))
            Amount("Social fund", d.optLong("social"))
            Amount("Shares", d.optLong("shares"))
        } else if (failed) Text("Could not load group money. Check your internet, then tap Refresh in Settings.")
        else CircularProgressIndicator()
    }
}

@Composable
private fun Amount(label: String, value: Long) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, Modifier.weight(1f))
        Text(privateMoney(value))
    }
}

/** Shortcuts to the daily tasks of an office. Members and other offices get none. */
@Composable
fun MyWork(access: Access, canRecord: Boolean, onPick: (String) -> Unit) {
    val items = when (access.role) {
        "chief_admin" -> listOf(
            Tile("\u2714\uFE0F", "Approvals", "approvals"),
            Tile("\uD83D\uDC65", "Members", "members"),
            Tile("\u2699\uFE0F", "Group settings", "c:Governance"),
        )
        "treasurer" -> listOfNotNull(
            if (canRecord) Tile("\u2795", "Record payment", "record") else null,
            if (canRecord) Tile("\uD83D\uDCB8", "Pay out", "payouts") else null,
            Tile("\u26A0\uFE0F", "Fines", "checks"),
            Tile("\uD83E\uDDEE", "Cash count", "checks"),
        )
        "secretary" -> listOf(
            Tile("\uD83D\uDC65", "Register members", "members"),
            Tile("\uD83D\uDCC6", "Call meeting", "a:schedule_meeting"),
            Tile("\uD83D\uDE4B", "Attendance", "attendance"),
        )
        else -> emptyList()
    }.filter { access.allows(it.go, it.label) }
    if (items.isEmpty()) return
    Text("My work", style = MaterialTheme.typography.titleMedium)
    TileGrid(items, onPick)
}
