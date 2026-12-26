package app

import kotlinx.serialization.json.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

const val BASE_URL = "https://nthrcxbuqrylvyeuawrq.supabase.co"
private const val API_KEY = "sb_publishable_oB7qWwjeE6Nwab4064tTqA_jm750cZ7"

private fun wrap(e: JsonElement?): Any? = when (e) { is JsonObject -> JSONObject(e); is JsonArray -> JSONArray(e); else -> e }
private fun text(e: JsonElement?): String = when (e) { null, JsonNull -> ""; is JsonPrimitive -> e.content; else -> e.toString() }

/** The parts of Android's org.json that the app's screens use. */
class JSONObject(o: JsonObject = JsonObject(emptyMap())) {
    private val m: MutableMap<String, JsonElement> = o.toMutableMap()
    val json get() = JsonObject(m)
    fun put(k: String, v: String) = apply { m[k] = JsonPrimitive(v) }
    fun put(k: String, v: JSONArray) = apply { m[k] = v.json }
    fun put(k: String, v: JSONObject) = apply { m[k] = v.json }
    fun length() = m.size
    fun isNull(k: String) = m[k] == null || m[k] == JsonNull
    fun optString(k: String, d: String = "") = if (k in m) text(m[k]) else d
    fun getString(k: String) = text(m.getValue(k))
    fun optLong(k: String) = (m[k] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 0L
    fun optBoolean(k: String) = (m[k] as? JsonPrimitive)?.booleanOrNull == true
    fun optJSONObject(k: String) = wrap(m[k]) as? JSONObject
    fun optJSONArray(k: String) = wrap(m[k]) as? JSONArray
    fun getJSONObject(k: String) = optJSONObject(k) ?: error(k)
    fun getJSONArray(k: String) = optJSONArray(k) ?: error(k)
}
class JSONArray(val json: JsonArray = JsonArray(emptyList())) {
    constructor(list: List<String>) : this(JsonArray(list.map { JsonPrimitive(it) }))
    fun length() = json.size
    fun getString(i: Int) = text(json[i])
    fun getJSONObject(i: Int) = JSONObject(json[i] as JsonObject)
    override fun toString() = json.toString()
}

class Refused(message: String) : Exception(message)

class Session(val accountId: String, val token: String, val tenantId: String)

private fun jsFetch(url: String, method: String, auth: String, key: String, body: String?, done: (Int, String) -> Unit): Unit =
    js("{ fetch(url, {method: method, headers: {apikey: key, Authorization: 'Bearer ' + auth, 'Content-Type': 'application/json'}, body: body === null ? undefined : body}).then(r => r.text().then(t => done(r.status, t))).catch(() => done(0, '')) }")

private suspend fun http(path: String, token: String?, body: JsonObject?): Pair<Int, String> = suspendCoroutine { c ->
    jsFetch(BASE_URL + path, if (body == null) "GET" else "POST", token ?: API_KEY, API_KEY, body?.toString()) { s, t -> c.resume(s to t) }
}

suspend fun authCall(body: JsonObject): JSONObject? =
    runCatching { JSONObject(Json.parseToJsonElement(http("/functions/v1/auth", null, body).second) as JsonObject) }.getOrNull()

private suspend fun request(s: Session, path: String, body: JsonObject?): JsonElement {
    val (status, t) = http("/rest/v1/$path", s.token, body)
    check(status in 200..299)
    return Json.parseToJsonElement(t)
}
suspend fun rows(s: Session, path: String) = JSONArray(request(s, path, null) as JsonArray)
suspend fun call(s: Session, name: String) = JSONObject(request(s, "rpc/$name", buildJsonObject { put("p_tenant", s.tenantId) }) as JsonObject)

private fun jwtSub(t: String): String = js("JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).sub")
fun userId(s: Session) = jwtSub(s.token)

fun deviceHash(): String = js("(function(){let d = localStorage.getItem('device'); if (!d) { d = crypto.randomUUID() + crypto.randomUUID(); localStorage.setItem('device', d) } return d})()")

fun money(v: Long): String = "UGX " + (if (v < 0) "-" else "") + v.toString().removePrefix("-").reversed().chunked(3).joinToString(",").reversed()

private suspend fun post(s: Session, path: String, body: JSONObject): String {
    val (status, t) = http("/rest/v1/$path", s.token, body.json)
    if (status == 0) error("offline")
    if (status >= 300) throw Refused(runCatching { JSONObject(Json.parseToJsonElement(t) as JsonObject).optString("message") }.getOrNull()?.ifEmpty { null } ?: "Not accepted.")
    return t
}
suspend fun call(s: Session, name: String, body: JSONObject): String = post(s, "rpc/$name", body)
suspend fun bylaws(s: Session): JSONObject {
    val r = rows(s, "group_settings?select=bylaws&tenant_id=eq.${s.tenantId}")
    return (if (r.length() > 0) r.getJSONObject(0).optJSONObject("bylaws") else null) ?: JSONObject()
}
fun newId(): String = js("crypto.randomUUID()")
suspend fun registerMember(s: Session, id: String, me: String, name: String, phone: String, role: String) {
    post(s, "memberships", JSONObject().put("id", id).put("tenant_id", s.tenantId).put("full_name", name).put("phone", phone)
        .put("role_id", role).put("status", "invited").put("created_by", me))
}
fun copyText(t: String): Unit = js("{ navigator.clipboard.writeText(t) }")
