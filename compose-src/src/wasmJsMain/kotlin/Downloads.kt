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


private val kampala: TimeZone = TimeZone.getTimeZone("Africa/Kampala")
private fun fmt(p: String) = SimpleDateFormat(p, Locale.US).apply { timeZone = kampala }
private fun time(s: String): Long = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s.take(19))!!.time
private fun day(s: String) = if (s.isEmpty() || s == "null") "" else fmt("d MMM yyyy, HH:mm").format(time(s))
private fun words(s: String) = s.replace('_', ' ').replaceFirstChar(Char::uppercase)
private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun JSONObject.text(k: String) = if (isNull(k)) "" else optString(k)

/** Reads every row: the server returns at most 1000 at a time. */
private suspend fun all(s: Session, path: String): List<JSONObject> {
    val out = mutableListOf<JSONObject>()
    while (true) {
        val page = rows(s, "$path&limit=500&offset=${out.size}").objects()
        out += page
        if (page.size < 500) return out
    }
}

private class Period(val label: String, val from: Long, val to: Long) {
    fun has(e: JSONObject) = time(e.getString("occurred_at")).let { it >= from && it < to }
}

private fun periods(): List<Period> {
    val now = (nowMs().toLong() + 3 * 3600000L).toDouble()
    val y = part(now, 0)
    val m = part(now, 1)
    fun start(year: Int, month: Int) = makeMs(year, month, 1, 0, 0, 0).toLong() - 3 * 3600000L
    val end = Long.MAX_VALUE
    return listOf(
        Period("This month", start(y, m), end),
        Period("Last month", start(y, m - 1), start(y, m)),
        Period("This year", start(y, 0), end),
        Period("Last year", start(y - 1, 0), start(y, 0)),
        Period("All time", 0, end),
    )
}

private class Money(val entries: List<JSONObject>, val approved: Set<String>, val names: Map<String, String>) {
    /** Money out and corrections count only once a second official has approved them. */
    fun counted(e: JSONObject) = e.getString("id") in approved || !e.optBoolean("needs_approval") ||
        !(e.text("direction") == "out" || e.text("entry_type") in setOf("reversal", "adjustment"))

    fun who(id: String) = names[id] ?: ""

    fun line(e: JSONObject, withName: Boolean): String = buildString {
        append(day(e.getString("occurred_at"))).append(" | Receipt ").append(e.optInt("receipt_no"))
        if (withName) append(" | ").append(who(e.text("membership_id")))
        append(" | ").append(words(e.text("entry_type"))).append(' ').append(e.text("direction"))
        append(" | ").append(money(e.optLong("amount"))).append(" | ").append(words(e.text("method")))
        if (e.text("network_txn_id").isNotEmpty()) append(" | Transaction ID ").append(e.text("network_txn_id"))
        if (e.text("reason").isNotEmpty()) append(" | ").append(e.text("reason"))
        if (!counted(e)) append(" | WAITING FOR APPROVAL")
    }

    fun totals(list: List<JSONObject>): List<String> = list.filter { counted(it) }
        .groupBy { words(it.text("entry_type")) + " " + it.text("direction") }
        .map { (k, v) -> "$k: ${money(v.sumOf { it.optLong("amount") })}" }
}

private suspend fun loadMoney(s: Session, filter: String, names: Map<String, String>) = Money(
    all(s, "ledger_entries?select=*&tenant_id=eq.${s.tenantId}$filter&order=occurred_at,id"),
    all(s, "ledger_approvals?select=entry_id&order=entry_id").map { it.getString("entry_id") }.toSet(),
    names,
)

private fun details(value: Any?, label: String, out: MutableList<Pair<String, Boolean>>) {
    when (value) {
        is JSONObject -> value.keys().forEach { k -> details(value.get(k), if (label.isEmpty()) words(k) else "$label, $k", out) }
        is JSONArray -> (0 until value.length()).forEach { details(value.get(it), "$label ${it + 1}", out) }
        null, JSONObject.NULL, "" -> Unit
        else -> out += "$label: $value" to false
    }
}

private class Doc {
    val lines = mutableListOf<Pair<String, Boolean>>()
    fun title(t: String) { lines += "" to false; lines += t to true }
    fun add(t: String) { lines += t to false }

    /** A plain A4 PDF in Helvetica. Letters outside Western European print as "?". */
    fun pdf(): ByteArray {
        val pages = mutableListOf<StringBuilder>()
        var y = 0
        fun next() { pages += StringBuilder("BT /F1 10 Tf 500 22 Td (Page ${pages.size + 1}) Tj ET\n"); y = 792 }
        next()
        for ((text, bold) in lines) {
            var rest = text.replace('\n', ' ').map { if (it.code in 32..126 || it.code in 160..255) it else '?' }.joinToString("")
            val width = if (bold) 85 else 95
            do {
                if (y < 47) next()
                var n = minOf(width, rest.length)
                if (n < rest.length) rest.lastIndexOf(' ', n).let { if (it > 0) n = it }
                val safe = rest.take(n).replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
                pages.last().append("BT /F${if (bold) 2 else 1} 10 Tf 40 $y Td ($safe) Tj ET\n")
                rest = rest.drop(n).trimStart()
                y -= 14
            } while (rest.isNotEmpty())
        }
        val objects = mutableListOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Count ${pages.size} /Kids [${pages.indices.joinToString(" ") { "${5 + it * 2} 0 R" }}] >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>",
        )
        pages.forEachIndexed { i, p ->
            objects += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${6 + i * 2} 0 R >>"
            objects += "<< /Length ${p.length} >>\nstream\n${p}endstream"
        }
        val out = StringBuilder("%PDF-1.4\n")
        val offsets = objects.mapIndexed { i, o -> val at = out.length; out.append("${i + 1} 0 obj\n$o\nendobj\n"); at }
        val table = out.length
        out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { out.append(it.toString().padStart(10, '0')).append(" 00000 n \n") }
        out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$table\n%%EOF")
        return ByteArray(out.length) { out[it].code.toByte() }
    }
}

private fun loanLine(l: JSONObject, m: Money): String {
    val repaid = m.entries.filter { it.text("loan_id") == l.getString("id") && it.text("entry_type") == "loan_repayment" && m.counted(it) }
        .sumOf { it.optLong("amount") }
    return "Amount ${money(l.optLong("principal"))} | Interest ${money(l.optLong("interest"))} | Repaid ${money(repaid)} | ${words(l.text("status"))} | Asked ${day(l.text("requested_at"))}"
}

private suspend fun header(s: Session, d: Doc, heading: String, period: Period): String {
    val group = rows(s, "tenants?select=name,group_code&id=eq.${s.tenantId}").getJSONObject(0)
    val name = group.text("name")
    d.lines += "$name (${group.text("group_code")})" to true
    d.add("$heading: ${period.label}")
    d.add("Made on ${fmt("d MMM yyyy, HH:mm").format(nowMs().toLong())} (Kampala time)")
    return name
}

private suspend fun statement(s: Session, period: Period): ByteArray {
    val body = JSONObject().put("p_tenant", s.tenantId)
    val mine = JSONObject(call(s, "my_data", body))
    val home = JSONObject(call(s, "member_home", body))
    val me = mine.getJSONObject("membership")
    val id = me.getString("id")
    val names = all(s, "memberships?select=id,full_name&tenant_id=eq.${s.tenantId}&order=id")
        .associate { it.getString("id") to it.text("full_name") }
    val m = loadMoney(s, "&membership_id=eq.$id", names)
    val d = Doc()
    header(s, d, "Member statement", period)
    d.title("Member")
    d.add("Name: ${me.text("full_name")}")
    d.add("Member number: ${me.text("member_no")}")
    d.add("Account ID: ${me.text("account_id")}")
    d.add("Phone: ${me.text("phone")}")
    d.add("Status: ${words(me.text("status"))}")
    details(mine.opt("details"), "", d.lines)
    d.title("Balances today")
    d.add("Savings: ${money(home.optLong("savings"))}")
    d.add("Loan I owe: ${money(home.optLong("loan"))}")
    d.add("Social fund paid: ${money(home.optLong("social"))}")
    d.title("Loans (all)")
    val loans = all(s, "loans?select=*&membership_id=eq.$id&order=requested_at,id")
    if (loans.isEmpty()) d.add("None") else loans.forEach { d.add(loanLine(it, m)) }
    d.title("Fines (all)")
    val fines = all(s, "fines?select=amount,status,created_at&membership_id=eq.$id&order=created_at,id")
    if (fines.isEmpty()) d.add("None") else fines.forEach { d.add("${day(it.text("created_at"))} | ${money(it.optLong("amount"))} | ${words(it.text("status"))}") }
    val list = m.entries.filter { period.has(it) }
    d.title("Transactions: ${period.label}")
    if (list.isEmpty()) d.add("None") else list.forEach { d.add(m.line(it, false)) }
    d.title("Totals: ${period.label}")
    m.totals(list).forEach { d.add(it) }
    return d.pdf()
}

private fun cell(v: Any): String {
    var t = v.toString()
    if (t.isNotEmpty() && t[0] in "=+-@") t = "'$t"
    return "\"" + t.replace("\"", "\"\"") + "\""
}

private suspend fun groupReport(s: Session, period: Period, csv: Boolean): ByteArray {
    val t = s.tenantId
    val members = all(s, "memberships?select=id,member_no,full_name,phone,account_id,status&tenant_id=eq.$t&order=member_no,id")
    val m = loadMoney(s, "", members.associate { it.getString("id") to it.text("full_name") })
    val countedIds = m.entries.filter { m.counted(it) }.map { it.getString("id") }.toSet()
    val journal = all(s, "journal_lines?select=id,entry_id,membership_id,debit,credit&tenant_id=eq.$t&account=eq.member_savings&order=id")
        .filter { it.getString("entry_id") in countedIds }
    val batches = all(s, "opening_batches?select=id&tenant_id=eq.$t&status=eq.approved&order=id").map { it.getString("id") }.toSet()
    val opening = all(s, "opening_lines?select=id,batch_id,membership_id,account,amount&tenant_id=eq.$t&order=id")
        .filter { it.getString("batch_id") in batches }
    val savings = members.associate { p ->
        val id = p.getString("id")
        id to journal.filter { it.text("membership_id") == id }.sumOf { it.optLong("credit") - it.optLong("debit") } +
            opening.filter { it.text("membership_id") == id && it.text("account") == "savings" }.sumOf { it.optLong("amount") }
    }
    val social = members.associate { p ->
        val id = p.getString("id")
        id to m.entries.filter { it.text("membership_id") == id && it.text("entry_type") == "social_fund" && it.text("direction") == "in" && m.counted(it) }
            .sumOf { it.optLong("amount") }
    }
    val loans = all(s, "loans?select=*&tenant_id=eq.$t&order=requested_at,id")
    val fines = all(s, "fines?select=membership_id,amount,status,created_at&tenant_id=eq.$t&order=created_at,id")
    val list = m.entries.filter { period.has(it) }
    val d = Doc()
    header(s, d, "Group report", period)

    if (csv) {
        val out = StringBuilder("\uFEFF")
        fun row(vararg v: Any) { out.append(v.joinToString(",") { cell(it) }).append("\r\n") }
        d.lines.filter { it.first.isNotEmpty() }.forEach { row(it.first) }
        row("")
        row("MEMBERS (balances today)")
        row("Number", "Name", "Phone", "Account ID", "Status", "Savings", "Social fund paid")
        members.forEach { p ->
            val id = p.getString("id")
            row(p.text("member_no"), p.text("full_name"), p.text("phone"), p.text("account_id"), p.text("status"), savings[id] ?: 0L, social[id] ?: 0L)
        }
        row("")
        row("TRANSACTIONS")
        row("Date", "Receipt", "Member", "Type", "In or out", "Amount", "Method", "Transaction ID", "Reason", "Counted")
        list.forEach {
            row(day(it.getString("occurred_at")), it.optInt("receipt_no"), m.who(it.text("membership_id")), words(it.text("entry_type")),
                it.text("direction"), it.optLong("amount"), words(it.text("method")), it.text("network_txn_id"), it.text("reason"),
                if (m.counted(it)) "Yes" else "Waiting for approval")
        }
        row("")
        row("LOANS (all)")
        row("Member", "Amount", "Interest", "Status", "Asked")
        loans.forEach { row(m.who(it.text("membership_id")), it.optLong("principal"), it.optLong("interest"), it.text("status"), day(it.text("requested_at"))) }
        row("")
        row("FINES (all)")
        row("Date", "Member", "Amount", "Status")
        fines.forEach { row(day(it.text("created_at")), m.who(it.text("membership_id")), it.optLong("amount"), it.text("status")) }
        row("")
        row("OPENING BALANCES")
        row("Member", "Account", "Amount")
        opening.forEach { row(m.who(it.text("membership_id")), words(it.text("account")), it.optLong("amount")) }
        return out.toString().encodeToByteArray()
    }

    d.title("Totals: ${period.label}")
    m.totals(list).forEach { d.add(it) }
    d.title("All money recorded to date, by method")
    m.entries.filter { m.counted(it) }.groupBy { words(it.text("method")) }.forEach { (k, v) ->
        d.add("$k: in ${money(v.filter { it.text("direction") == "in" }.sumOf { it.optLong("amount") })}, out ${money(v.filter { it.text("direction") == "out" }.sumOf { it.optLong("amount") })}")
    }
    d.title("Members (balances today)")
    members.forEach { p ->
        val id = p.getString("id")
        d.add("${p.text("member_no")}. ${p.text("full_name")} | ${p.text("phone")} | ${words(p.text("status"))} | Savings ${money(savings[id] ?: 0L)} | Social fund ${money(social[id] ?: 0L)}")
    }
    d.add("Total savings: ${money(savings.values.sum())}")
    d.title("Loans (all)")
    if (loans.isEmpty()) d.add("None") else loans.forEach { d.add(m.who(it.text("membership_id")) + " | " + loanLine(it, m)) }
    d.title("Fines (all)")
    if (fines.isEmpty()) d.add("None") else fines.forEach { d.add("${day(it.text("created_at"))} | ${m.who(it.text("membership_id"))} | ${money(it.optLong("amount"))} | ${words(it.text("status"))}") }
    d.title("Opening balances")
    if (opening.isEmpty()) d.add("None") else opening.forEach { d.add("${m.who(it.text("membership_id"))} | ${words(it.text("account"))} | ${money(it.optLong("amount"))}") }
    d.title("Transactions: ${period.label}")
    if (list.isEmpty()) d.add("None") else list.forEach { d.add(m.line(it, true)) }
    return d.pdf()
}

/** Own statement for every member; group reports for offices that can read all the books. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsPage(session: Session, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var officer by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val options = remember { periods() }
    BackHandler { onBack() }
    LaunchedEffect(Unit) {
        officer = withContext(Dispatchers.IO) {
            runCatching { loadAccess(session).let { it.has("ledger.read_all") && it.has("members.read_all") } }.getOrDefault(false)
        }
    }

    fun make(name: String, csv: Boolean, build: suspend (Period) -> ByteArray) {
        val period = options[chosen]
        busy = true
        note = ""
        scope.launch {
            val bytes = runCatching { build(period) }.getOrNull()
            busy = false
            if (bytes == null) note = "Could not make the file. Check the internet and try again."
            else {
                val file = "$name ${period.label} ${fmt("yyyy-MM-dd").format(nowMs().toLong())}".replace(' ', '-')
                note = offerFile(file + if (csv) ".csv" else ".pdf", if (csv) "text/csv" else "application/pdf", bytes)
            }
        }
    }

    Page {
        Text("Downloads", style = MaterialTheme.typography.headlineMedium)
        Text("Save a copy on this phone, then copy it to a computer. Keep it private.")
        options.forEachIndexed { i, p ->
            FilterChip(selected = chosen == i, onClick = { chosen = i }, label = { Text(p.label) })
        }
        Button(onClick = { make("My-statement", false) { statement(session, it) } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("My statement (PDF)") }
        if (officer) {
            Button(onClick = { make("Group-report", false) { groupReport(session, it, false) } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Group report (PDF)") }
            Button(onClick = { make("Group-report", true) { groupReport(session, it, true) } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Group report (Excel)") }
            Text("Download the group report every month and keep it safe.")
        }
        if (busy) CircularProgressIndicator()
        if (note.isNotEmpty()) Text(note)
        TextButton(onClick = onBack) { Text("Back") }
    }
}
