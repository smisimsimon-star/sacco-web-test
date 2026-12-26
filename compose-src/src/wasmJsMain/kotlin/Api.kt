package app

import kotlinx.serialization.json.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

const val BASE_URL = "https://nthrcxbuqrylvyeuawrq.supabase.co"
private const val API_KEY = "sb_publishable_oB7qWwjeE6Nwab4064tTqA_jm750cZ7"

private fun wrap(e: JsonElement?): Any? = when (e) { is JsonObject -> JSONObject(e); is JsonArray -> JSONArray(e); else -> e }
private fun text(e: JsonElement?): String = when (e) { null, JsonNull -> ""; is JsonPrimitive -> e.content; else -> e.toString() }

/** The parts of Android's org.json that the app's screens use. */
class JSONObject(private val o: JsonObject = JsonObject(emptyMap())) {
    fun optString(k: String, d: String = "") = if (k in o) text(o[k]) else d
    fun getString(k: String) = text(o.getValue(k))
    fun optLong(k: String) = (o[k] as? JsonPrimitive)?.doubleOrNull?.toLong() ?: 0L
    fun optBoolean(k: String) = (o[k] as? JsonPrimitive)?.booleanOrNull == true
    fun optJSONObject(k: String) = wrap(o[k]) as? JSONObject
    fun optJSONArray(k: String) = wrap(o[k]) as? JSONArray
    fun getJSONObject(k: String) = optJSONObject(k) ?: error(k)
    fun getJSONArray(k: String) = optJSONArray(k) ?: error(k)
}
class JSONArray(private val a: JsonArray = JsonArray(emptyList())) {
    fun length() = a.size
    fun getString(i: Int) = text(a[i])
    fun getJSONObject(i: Int) = JSONObject(a[i] as JsonObject)
}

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
