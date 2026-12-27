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

class Session(val accountId: String, val token: String, val tenantId: String)





/** The server said no, and why. */

/** What this person may record, and for whom. Blocking call. */
suspend fun recordOptions(s: Session): JSONObject = JSONObject(rpc(s, "record_options", JSONObject().put("p_tenant", s.tenantId)))

/** Saves one payment and returns the receipt number. The same request ID is never saved twice. Blocking call. */
suspend fun recordPayment(s: Session, member: String, type: String, amount: Long, method: String, txn: String, request: String): String =
    rpc(
        s, "record_payment",
        JSONObject().put("p_tenant", s.tenantId).put("p_member", member).put("p_type", type).put("p_amount", amount)
            .put("p_method", method).put("p_txn", txn).put("p_request", request),
    ).trim()



/** Approvals, recent payments and the open work period. A part that fails to load is left out. Blocking call. */
suspend fun homeExtras(s: Session): JSONObject {
    val out = JSONObject()
    val tenant = JSONObject().put("p_tenant", s.tenantId)
    runCatching { out.put("approvals", JSONArray(rpc(s, "my_approvals", tenant))) }
    val me = runCatching {
        val user = userId(s)
        read(s, "memberships?select=id&user_id=eq.$user&tenant_id=eq.${s.tenantId}").getJSONObject(0).getString("id")
    }.getOrNull() ?: return out
    runCatching {
        out.put("recent", read(s, "ledger_entries?select=receipt_no,entry_type,amount,direction&membership_id=eq.$me&order=created_at.desc&limit=5"))
    }
    runCatching {
        val open = read(s, "work_periods?select=id,ends_on&tenant_id=eq.${s.tenantId}&status=eq.open&limit=1")
        if (open.length() == 0) out.put("period", JSONObject())
        else {
            val p = open.getJSONObject(0)
            val rows = JSONArray(rpc(s, "work_period_status", JSONObject().put("p_period", p.getString("id"))))
            val mine = (0 until rows.length()).map { rows.getJSONObject(it) }.filter { it.getString("membership_id") == me }
            p.put("missed", mine.count { it.getString("status") == "missed" })
            mine.filter { it.getString("status") == "due" || it.getString("status") == "part_paid" }
                .minByOrNull { it.getString("due_on") }?.let { p.put("next", it.getString("due_on")) }
            out.put("period", p)
        }
    }
    return out
}

/** The group's saving rules and its open work period, if any. Blocking call. */
suspend fun periodSetup(s: Session): JSONObject {
    val out = JSONObject()
    val rules = read(s, "savings_rules?select=*&tenant_id=eq.${s.tenantId}")
    if (rules.length() > 0) out.put("rules", rules.getJSONObject(0))
    val open = read(s, "work_periods?select=id,starts_on,ends_on&tenant_id=eq.${s.tenantId}&status=eq.open&limit=1")
    if (open.length() > 0) out.put("open", open.getJSONObject(0))
    return out
}

suspend fun saveSavingRules(s: Session, options: JSONObject) {
    rpc(s, "propose_options", JSONObject().put("p_tenant", s.tenantId).put("p_section", "savings").put("p_options", options))
}

suspend fun openPeriod(s: Session, starts: String, ends: String) {
    rpc(s, "open_work_period", JSONObject().put("p_tenant", s.tenantId).put("p_starts", starts).put("p_ends", ends))
}

suspend fun closePeriod(s: Session, id: String) {
    rpc(s, "close_work_period", JSONObject().put("p_period", id))
}

suspend fun bylaws(s: Session): JSONObject {
    val rows = read(s, "group_settings?select=bylaws&tenant_id=eq.${s.tenantId}")
    return (if (rows.length() > 0) rows.getJSONObject(0).optJSONObject("bylaws") else null) ?: JSONObject()
}

suspend fun call(s: Session, name: String, body: JSONObject): String = rpc(s, name, body)

suspend fun approvalsList(s: Session): JSONArray = JSONArray(rpc(s, "my_approvals", JSONObject().put("p_tenant", s.tenantId)))

suspend fun waitingChanges(s: Session): JSONArray = read(s, "bylaw_versions?select=id,proposed_at&tenant_id=eq.${s.tenantId}&status=eq.proposed")

suspend fun contacts(s: Session): JSONObject? {
    val rows = read(s, "platform_contacts?select=email,phone,whatsapp")
    return if (rows.length() > 0) rows.getJSONObject(0) else null
}





/** Reads rows the signed-in person is allowed to see. Blocking call. */
suspend fun rows(s: Session, path: String): JSONArray = read(s, path)






