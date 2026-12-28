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
private fun Heading(title: String, note: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Help(title, note)
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
}

@Composable
fun RecordPayment(session: Session, options: JSONObject, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var member by remember { mutableStateOf<JSONObject?>(null) }
    var type by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("cash") }
    var txn by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val (easy, setEasy) = rememberEasy()
    // Kept until the details change, so retrying after a lost connection cannot save twice.
    var request by remember { mutableStateOf(UUID.randomUUID().toString()) }
    fun changed() {
        request = UUID.randomUUID().toString()
        message = ""
    }

    val list = options.optJSONArray("members")
    val members = (0 until (list?.length() ?: 0)).map { list!!.getJSONObject(it) }
    var picking by remember { mutableStateOf(false) }
    // Names only. People who share a name are numbered so they can be told apart.
    val labels = members.sortedBy { it.optString("account") }.groupBy { it.optString("name").trim().lowercase() }.values
        .flatMap { same -> same.mapIndexed { i, m -> m.optString("id") to m.optString("name") + if (same.size > 1) " (${i + 1})" else "" } }
        .toMap()
    val types = buildList {
        if (options.optBoolean("savings")) add("contribution" to "Savings")
        if (options.optBoolean("social")) add("social_fund" to "Social fund")
        if (member?.isNull("loan") == false) add("loan_repayment" to "Loan repayment (owes ${money(member!!.optLong("owes"))})")
    }
    val methods = listOf("cash" to "Cash", "mtn_momo" to "MTN mobile money", "airtel_money" to "Airtel money", "bank" to "Bank", "other" to "Other")
    val mobile = method == "mtn_momo" || method == "airtel_money"
    val value = amount.toLongOrNull() ?: 0L
    val ready = member != null && types.any { it.first == type } && value > 0 && (!mobile || txn.trim().length >= 4)

    fun save() {
        val who = member?.getString("id") ?: return
        asking = false
        busy = true
        message = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { recordPayment(session, who, type, value, method, if (mobile) txn.trim() else "", request) }
            }
            busy = false
            result.onSuccess {
                amount = ""
                txn = ""
                request = UUID.randomUUID().toString()
                message = if (it == "0") "Sent to the chairperson to confirm. It does not count yet." else "Saved. Receipt number $it."
            }.onFailure {
                message = if (it is Refused) it.message ?: "Not accepted." else "Could not connect. Press Save again; it will not be saved twice."
            }
        }
    }

    BackHandler(enabled = !busy) { onBack() }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Record a payment", style = MaterialTheme.typography.headlineMedium)

        EasySwitch(easy, setEasy)

        Heading("Member", "The person who paid.")
        OutlinedButton(onClick = { picking = !picking }, modifier = Modifier.fillMaxWidth()) {
            Text(labels[member?.optString("id")] ?: "Choose member", Modifier.weight(1f))
            Text(if (picking) "\u25B2" else "\u25BC")
        }
        if (picking) members.sortedBy { labels[it.optString("id")]?.lowercase() }.forEach { m ->
            Choice(labels[m.optString("id")].orEmpty(), member?.optString("id") == m.optString("id")) {
                member = m
                picking = false
                type = ""
                changed()
            }
        }

        Heading("Payment for", "Savings, social fund or a loan repayment. Only what your group has switched on is shown.")
        if (member == null) Text("Choose the member first.")
        else types.forEach { (key, label) -> Choice(label, type == key) { type = key; changed() } }

        OutlinedTextField(
            value = amount, onValueChange = { amount = it.filter(Char::isDigit).take(12); changed() },
            label = { Text("Amount (UGX)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )

        Heading("Paid by", "How the money arrived. Mobile money also needs the transaction ID from the message.")
        methods.forEach { (key, label) -> Choice(label, method == key) { method = key; changed() } }
        if (mobile) OutlinedTextField(
            value = txn, onValueChange = { txn = it.take(40); changed() },
            label = { Text("Transaction ID") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )

        Button(onClick = { asking = true }, enabled = ready && !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Please wait" else "Save")
        }
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onBack, enabled = !busy) { Text("Back") }
    }

    if (asking && easy) EasyConfirm(type, method, labels[member?.optString("id")].orEmpty(), value, { save() }) { asking = false }
    if (asking && !easy) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Save this payment?") },
        text = { Text("${money(value)} from ${labels[member?.optString("id")]} for ${types.firstOrNull { it.first == type }?.second}. A saved record cannot be edited.") },
        confirmButton = { TextButton(onClick = { save() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text("Cancel") } },
    )
}
