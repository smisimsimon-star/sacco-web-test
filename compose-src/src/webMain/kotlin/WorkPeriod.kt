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
private fun Title(text: String, note: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Help(text, note)
    }
}

@Composable
private fun Pick(label: String, on: Boolean, onClick: () -> Unit) {
    FilterChip(selected = on, onClick = onClick, label = { Text(label) })
}

/** True when the saved rules match what was asked for. */
private fun applied(rules: JSONObject?, asked: JSONObject): Boolean {
    if (rules == null) return false
    return asked.keys().asSequence().all { key ->
        rules.opt(key).toString().replace(" ", "") == asked.opt(key).toString().replace(" ", "")
    }
}

@Composable
fun WorkPeriodSettings(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var setup by remember { mutableStateOf<JSONObject?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var monthly by remember { mutableStateOf(false) }
    var days by remember { mutableStateOf(setOf<Int>()) }
    var monthDay by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var catchUp by remember { mutableStateOf(true) }
    var catchDays by remember { mutableStateOf("") }
    var advance by remember { mutableStateOf(true) }
    var unpaid by remember { mutableStateOf("carry") }
    var closers by remember { mutableStateOf(setOf("chief_admin")) }
    val format = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    var starts by remember { mutableStateOf(format.format(Calendar.getInstance().time)) }
    var ends by remember {
        mutableStateOf(format.format(Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH)) }.time))
    }
    var ask by remember { mutableStateOf("") }

    suspend fun reload() {
        val s = withContext(Dispatchers.IO) { runCatching { periodSetup(session) }.getOrNull() }
        if (s == null) {
            message = "Could not load. Check your internet and go back."
            return
        }
        setup = s
        loaded = true
    }

    LaunchedEffect(Unit) {
        reload()
        val r = setup?.optJSONObject("rules") ?: return@LaunchedEffect
        monthly = !r.isNull("month_day")
        if (monthly) monthDay = r.optInt("month_day").toString()
        r.optJSONArray("save_weekdays")?.let { a -> days = (0 until a.length()).map { a.getInt(it) }.toSet() }
        if (!r.isNull("amount")) amount = r.optLong("amount").toString()
        catchUp = r.optBoolean("allow_catch_up")
        if (!r.isNull("catch_up_days")) catchDays = r.optInt("catch_up_days").toString()
        advance = r.optBoolean("allow_advance")
        unpaid = r.optString("unpaid_at_close")
        r.optJSONArray("closer_roles")?.let { a -> closers = (0 until a.length()).map { a.getString(it) }.toSet() }
    }

    fun run(done: () -> String, work: suspend () -> Unit) {
        ask = ""
        busy = true
        message = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { work() } }
            reload()
            busy = false
            message = result.fold({ done() }, { if (it is Refused) it.message ?: "Not accepted." else "Could not connect. Try again." })
        }
    }

    val asked = JSONObject()
        .put("month_day", if (monthly) monthDay.toIntOrNull() ?: 0 else JSONObject.NULL)
        .put("save_weekdays", if (monthly) JSONObject.NULL else JSONArray(days.sorted()))
        .put("amount", amount.toLongOrNull() ?: JSONObject.NULL)
        .put("allow_catch_up", catchUp)
        .put("catch_up_days", catchDays.toIntOrNull() ?: JSONObject.NULL)
        .put("allow_advance", advance)
        .put("unpaid_at_close", unpaid)
        .put("closer_roles", JSONArray(closers.sorted()))
    val rulesReady = closers.isNotEmpty() && (if (monthly) (monthDay.toIntOrNull() ?: 0) in 1..28 else days.isNotEmpty())
    val date = Regex("\\d{4}-\\d{2}-\\d{2}")

    BackHandler(enabled = !busy) { onBack() }
    Page {
        Text("Work period", style = MaterialTheme.typography.headlineMedium)
        if (!loaded) {
            if (message.isEmpty()) CircularProgressIndicator() else Text(message)
            TextButton(onClick = onBack) { Text("Back") }
            return@Page
        }
        Glass {
            Title("Saving days", "When your group expects each member to save.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pick("Weekly", !monthly) { monthly = false }
                Pick("Monthly", monthly) { monthly = true }
            }
            if (monthly) OutlinedTextField(
                value = monthDay, onValueChange = { monthDay = it.filter(Char::isDigit).take(2) },
                label = { Text("Day of the month, 1 to 28") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            else listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").withIndex().chunked(4).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (i, name) -> Pick(name, i + 1 in days) { days = if (i + 1 in days) days - (i + 1) else days + (i + 1) } }
                }
            }
            OutlinedTextField(
                value = amount, onValueChange = { amount = it.filter(Char::isDigit).take(12) },
                label = { Text("Amount each saving day (UGX)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Text("Leave the amount empty if it is not fixed. Missed days are then not tracked.", style = MaterialTheme.typography.bodySmall)
            Title("Catch up missed days", "Whether a member can pay later for a day they missed.")
            Switch(checked = catchUp, onCheckedChange = { catchUp = it })
            if (catchUp) OutlinedTextField(
                value = catchDays, onValueChange = { catchDays = it.filter(Char::isDigit).take(3) },
                label = { Text("Days allowed to catch up (empty: no limit)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Title("Pay in advance", "Whether a member can pay for coming days early.")
            Switch(checked = advance, onCheckedChange = { advance = it })
            Title("Unpaid when the period closes", "Carry: still owed next period. Write off: no longer owed. Deduct: marked to come out of savings; the taking out is not built yet.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pick("Carry", unpaid == "carry") { unpaid = "carry" }
                Pick("Write off", unpaid == "write_off") { unpaid = "write_off" }
                Pick("Deduct", unpaid == "deduct") { unpaid = "deduct" }
            }
            Title("Who can close a period", "The officials your bylaws allow to close it.")
            listOf("chief_admin" to "Chairperson", "treasurer" to "Treasurer", "secretary" to "Secretary", "monitor" to "Monitor")
                .chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (key, name) -> Pick(name, key in closers) { closers = if (key in closers) closers - key else closers + key } }
                    }
                }
            Button(onClick = { ask = "rules" }, enabled = rulesReady && !busy, modifier = Modifier.fillMaxWidth()) { Text("Save rules") }
        }
        val open = setup?.optJSONObject("open")
        Glass {
            if (open != null) {
                Text("Open: ${open.optString("starts_on")} to ${open.optString("ends_on")}")
                Text("It can be closed on or after the end date.", style = MaterialTheme.typography.bodySmall)
                Button(onClick = { ask = "close" }, enabled = !busy) { Text("Close period") }
            } else if (setup?.has("rules") != true) Text("Save the rules first, then you can start a period.")
            else {
                Title("Start a period", "The dates of the next saving period, written as year-month-day.")
                OutlinedTextField(value = starts, onValueChange = { starts = it.take(10) }, label = { Text("Starts") }, singleLine = true)
                OutlinedTextField(value = ends, onValueChange = { ends = it.take(10) }, label = { Text("Ends") }, singleLine = true)
                Button(
                    onClick = { ask = "open" },
                    enabled = !busy && date.matches(starts) && date.matches(ends) && ends >= starts,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Start period") }
            }
        }
        if (busy) CircularProgressIndicator()
        if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onBack, enabled = !busy) { Text("Back") }
    }

    if (ask.isNotEmpty()) AlertDialog(
        onDismissRequest = { ask = "" },
        title = { Text(if (ask == "rules") "Save these rules?" else if (ask == "open") "Start this period?" else "Close this period?") },
        text = {
            Text(
                when (ask) {
                    "rules" -> "If your group already has rules, the change may wait for approval."
                    "open" -> "$starts to $ends. It cannot be closed before the end date."
                    else -> "A closed period cannot be changed."
                },
            )
        },
        confirmButton = {
            TextButton(onClick = {
                when (ask) {
                    "rules" -> run({ if (applied(setup?.optJSONObject("rules"), asked)) "Rules saved." else "Sent. Waiting for approval under your group's rules." }) { saveSavingRules(session, asked) }
                    "open" -> run({ "Period started." }) { openPeriod(session, starts, ends) }
                    else -> run({ "Period closed." }) { closePeriod(session, setup!!.getJSONObject("open").getString("id")) }
                }
            }) { Text("Yes") }
        },
        dismissButton = { TextButton(onClick = { ask = "" }) { Text("Cancel") } },
    )
}
