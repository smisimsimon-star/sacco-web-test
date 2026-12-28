@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package app

import kotlinx.serialization.json.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Dp

const val BASE_URL = "https://nthrcxbuqrylvyeuawrq.supabase.co"
private const val API_KEY = "sb_publishable_oB7qWwjeE6Nwab4064tTqA_jm750cZ7"

object Dispatchers { val IO = kotlin.coroutines.EmptyCoroutineContext }
class Refused(message: String) : Exception(message)

private fun el(v: Any?): JsonElement = when (v) {
    null -> JsonNull; is JsonElement -> v; is JSONObject -> v.json; is JSONArray -> v.json
    JSONObject.NULL -> JsonNull; is Boolean -> JsonPrimitive(v); is Number -> JsonPrimitive(v); else -> JsonPrimitive(v.toString())
}
private fun wrap(e: JsonElement?): Any? = when (e) { null -> null; JsonNull -> JSONObject.NULL; is JsonObject -> JSONObject(e); is JsonArray -> JSONArray(e)
    is JsonPrimitive -> if (e.isString) e.content else e.booleanOrNull ?: e.longOrNull ?: e.doubleOrNull ?: e.content }
private fun text(e: JsonElement?): String = when (e) { null -> ""; JsonNull -> "null"; is JsonPrimitive -> e.content; else -> e.toString() }
private fun num(e: JsonElement?): Double? = (e as? JsonPrimitive)?.content?.toDoubleOrNull()

/** The parts of Android's org.json that the app's screens use. */
class JSONObject(o: JsonObject) {
    constructor() : this(JsonObject(emptyMap()))
    constructor(source: String) : this(Json.parseToJsonElement(source) as JsonObject)
    private val m: MutableMap<String, JsonElement> = o.toMutableMap()
    val json get() = JsonObject(m)
    fun put(k: String, v: Any?): JSONObject { if (v == null) m.remove(k) else m[k] = el(v); return this }
    fun remove(k: String) { m.remove(k) }
    fun length() = m.size
    fun has(k: String) = k in m
    fun keys(): Iterator<String> = m.keys.toList().iterator()
    fun isNull(k: String) = m[k] == null || m[k] == JsonNull
    fun opt(k: String) = wrap(m[k])
    fun get(k: String): Any = wrap(m.getValue(k))!!
    fun optString(k: String, d: String = "") = if (k in m) text(m[k]) else d
    fun getString(k: String) = text(m.getValue(k))
    fun optLong(k: String, d: Long = 0L) = num(m[k])?.toLong() ?: d
    fun getLong(k: String) = num(m.getValue(k))!!.toLong()
    fun optInt(k: String, d: Int = 0) = num(m[k])?.toInt() ?: d
    fun getInt(k: String) = num(m.getValue(k))!!.toInt()
    fun optDouble(k: String, d: Double = Double.NaN) = num(m[k]) ?: d
    fun getDouble(k: String) = num(m.getValue(k))!!
    fun optBoolean(k: String, d: Boolean = false) = (m[k] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: d
    fun getBoolean(k: String) = getString(k).toBooleanStrict()
    fun optJSONObject(k: String) = wrap(m[k]) as? JSONObject
    fun optJSONArray(k: String) = wrap(m[k]) as? JSONArray
    fun getJSONObject(k: String) = optJSONObject(k) ?: error(k)
    fun getJSONArray(k: String) = optJSONArray(k) ?: error(k)
    override fun toString() = json.toString()
    object NULL { override fun toString() = "null" }
}
class JSONArray(a: JsonArray) {
    constructor() : this(JsonArray(emptyList()))
    constructor(source: String) : this(Json.parseToJsonElement(source) as JsonArray)
    constructor(list: Collection<Any?>) : this(JsonArray(list.map { el(it) }))
    private val a: MutableList<JsonElement> = a.toMutableList()
    val json get() = JsonArray(a)
    fun put(v: Any?): JSONArray { a.add(el(v)); return this }
    fun length() = a.size
    fun get(i: Int): Any = wrap(a[i])!!
    fun getString(i: Int) = text(a[i])
    fun optString(i: Int, d: String = "") = if (i in a.indices) text(a[i]) else d
    fun getInt(i: Int) = num(a[i])!!.toInt()
    fun optInt(i: Int, d: Int = 0) = a.getOrNull(i)?.let { num(it)?.toInt() } ?: d
    fun getLong(i: Int) = num(a[i])!!.toLong()
    fun getJSONObject(i: Int) = JSONObject(a[i] as JsonObject)
    fun optJSONObject(i: Int) = a.getOrNull(i)?.let { wrap(it) as? JSONObject }
    fun getJSONArray(i: Int) = JSONArray(a[i] as JsonArray)
    override fun toString() = json.toString()
}

private fun jsFetch(url: String, method: String, auth: String, key: String, body: String?, done: (Int, String) -> Unit): Unit {
    js("{ fetch(url, {method: method, headers: {apikey: key, Authorization: 'Bearer ' + auth, 'Content-Type': 'application/json'}, body: body === null ? undefined : body}).then(r => r.text().then(t => done(r.status, t))).catch(() => done(0, '')) }")
}

private suspend fun http(path: String, token: String?, body: String?): Pair<Int, String> = suspendCoroutine { c ->
    jsFetch(BASE_URL + path, if (body == null) "GET" else "POST", token ?: API_KEY, API_KEY, body) { s, t -> c.resume(s to t) }
}
private suspend fun answer(path: String, token: String?, body: JSONObject): JSONObject {
    val (status, t) = http(path, token, body.toString()); check(status != 0); return JSONObject(t)
}
suspend fun authCall(body: JSONObject) = answer("/functions/v1/auth", null, body)
suspend fun ownerCall(body: JSONObject, token: String? = null) = answer("/functions/v1/owner", token, body)

private suspend fun post(s: Session, path: String, body: JSONObject): String {
    val (status, t) = http("/rest/v1/$path", s.token, body.toString())
    check(status != 0)
    if (status >= 300) throw Refused(runCatching { JSONObject(t).optString("message") }.getOrNull()?.ifEmpty { null } ?: "Not accepted.")
    return t
}
suspend fun rpc(s: Session, name: String, body: JSONObject): String = post(s, "rpc/$name", body)
suspend fun read(s: Session, path: String): JSONArray {
    val (status, t) = http("/rest/v1/$path", s.token, null); check(status == 200); return JSONArray(t)
}
suspend fun memberHome(s: Session): JSONObject = JSONObject(rpc(s, "member_home", JSONObject().put("p_tenant", s.tenantId)))
suspend fun groupMoney(s: Session): JSONObject = JSONObject(rpc(s, "group_money", JSONObject().put("p_tenant", s.tenantId)))
suspend fun registerMember(s: Session, id: String, me: String, name: String, phone: String, role: String) {
    post(s, "memberships", JSONObject().put("id", id).put("tenant_id", s.tenantId).put("full_name", name).put("phone", phone)
        .put("role_id", role).put("status", "invited").put("created_by", me))
}

private fun jwtSub(t: String): String = js("JSON.parse(atob(t.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).sub")
fun userId(s: Session) = jwtSub(s.token)
fun deviceHash(): String = js("(function(){let d = localStorage.getItem('device'); if (!d) { d = crypto.randomUUID() + crypto.randomUUID(); localStorage.setItem('device', d) } return d})()")

// ---- stand-ins for Android and Java things ----
@Composable fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {}
private fun uuid(): String = js("crypto.randomUUID()")
object UUID { fun randomUUID(): String = uuid() }
private fun encodeJs(t: String): String = js("encodeURIComponent(t)")
object URLEncoder { fun encode(t: String, charset: String) = encodeJs(t) }
object Locale { val US = "en-US" }
class TimeZone(val offset: Long) { companion object { fun getTimeZone(id: String) = TimeZone(if (id == "UTC") 0L else 3 * 3600000L) } }
fun nowMs(): Double = js("Date.now()")
fun makeMs(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int): Double = js("Date.UTC(y, mo, d, h, mi, s)")
fun part(ms: Double, i: Int): Int = js("(function(){const x = new Date(ms); return [x.getUTCFullYear(), x.getUTCMonth(), x.getUTCDate(), x.getUTCHours(), x.getUTCMinutes()][i]})()")
private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
class Date(val time: Long)
class SimpleDateFormat(private val pattern: String, locale: String) {
    var timeZone = TimeZone.getTimeZone("Africa/Kampala")
    fun parse(v: String): Date {
        val n = Regex("\\d+").findAll(v).map { it.value.toInt() }.toList()
        return Date(makeMs(n[0], n[1] - 1, n[2], n.getOrElse(3) { 0 }, n.getOrElse(4) { 0 }, n.getOrElse(5) { 0 }).toLong() - timeZone.offset)
    }
    fun format(d: Date) = format(d.time)
    fun format(t: Long): String {
        val ms = (t + timeZone.offset).toDouble()
        fun two(x: Int) = x.toString().padStart(2, '0')
        return if (pattern == "yyyy-MM-dd") "${part(ms, 0)}-${two(part(ms, 1) + 1)}-${two(part(ms, 2))}"
        else "${part(ms, 2)} ${months[part(ms, 1)]} ${part(ms, 0)}, ${two(part(ms, 3))}:${two(part(ms, 4))}"
    }
}
class Calendar private constructor(private var ms: Long) {
    val time get() = Date(ms)
    private fun y() = part((ms + 3 * 3600000L).toDouble(), 0)
    private fun m() = part((ms + 3 * 3600000L).toDouble(), 1)
    fun getActualMaximum(field: Int) = part(makeMs(y(), m() + 1, 0, 12, 0, 0), 2)
    fun set(field: Int, value: Int) { ms = makeMs(y(), m(), value, 9, 0, 0).toLong() }
    companion object { const val DAY_OF_MONTH = 5; fun getInstance() = Calendar(nowMs().toLong()) }
}

// ---- pictures and files, through the browser ----
private fun jsImageGet(url: String, token: String, key: String, done: (String) -> Unit): Unit { js("""{
  fetch(url, {cache: 'no-store', headers: {apikey: key, Authorization: 'Bearer ' + token}})
    .then(r => r.ok ? r.blob() : null)
    .then(b => { if (!b) return done(''); const f = new FileReader(); f.onload = () => done(String(f.result).split(',')[1] || ''); f.readAsDataURL(b) })
    .catch(() => done(''))
}""")
}

/** A real page button is used, because iPhone only opens the photo picker from a direct tap. */
private fun jsImagePick(url: String, token: String, key: String, done: (Int, String) -> Unit): Unit { js("""{
  const box = document.createElement('div'); box.style.cssText = 'position:fixed;inset:0;z-index:99;background:#000a;display:flex;align-items:center;justify-content:center';
  const card = document.createElement('div'); card.style.cssText = 'background:#fff;border-radius:16px;padding:20px;width:80%;max-width:340px;font:17px system-ui;text-align:center';
  const input = document.createElement('input'); input.type = 'file'; input.accept = 'image/*'; input.style.cssText = 'width:100%;margin:12px 0;font-size:16px';
  const cancel = document.createElement('button'); cancel.textContent = 'Cancel'; cancel.style.cssText = 'padding:10px 24px;font-size:17px';
  card.append('Choose a picture', input, cancel); box.append(card); document.body.append(box);
  const end = (s, d) => { box.remove(); done(s, d) };
  cancel.onclick = () => end(-1, '');
  input.onchange = () => {
    const file = input.files[0]; if (!file) return; card.textContent = 'Saving…';
    const img = new Image(); const src = URL.createObjectURL(file);
    img.onerror = () => end(-2, '');
    img.onload = () => {
      const k = Math.min(1, 1024 / Math.max(img.width, img.height)); const c = document.createElement('canvas');
      c.width = Math.round(img.width * k); c.height = Math.round(img.height * k); c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
      URL.revokeObjectURL(src);
      const data = c.toDataURL('image/jpeg', 0.82).split(',')[1];
      c.toBlob(blob => fetch(url, {method: 'POST', headers: {apikey: key, Authorization: 'Bearer ' + token, 'Content-Type': 'image/jpeg', 'x-upsert': 'true'}, body: blob})
        .then(r => end(r.status, data)).catch(() => end(0, '')), 'image/jpeg', 0.82);
    };
    img.src = src;
  };
}""")
}

private fun jsOfferFile(name: String, mime: String, data: String, done: (String) -> Unit): Unit { js("""{
  const bytes = Uint8Array.from(atob(data), c => c.charCodeAt(0)); const file = new File([bytes], name, {type: mime});
  const box = document.createElement('div'); box.style.cssText = 'position:fixed;inset:0;z-index:99;background:#000a;display:flex;align-items:center;justify-content:center';
  const card = document.createElement('div'); card.style.cssText = 'background:#fff;border-radius:16px;padding:20px;width:80%;max-width:340px;font:17px system-ui;text-align:center;word-break:break-word';
  const save = document.createElement('button'); save.textContent = 'Save file'; const cancel = document.createElement('button'); cancel.textContent = 'Close';
  for (const b of [save, cancel]) b.style.cssText = 'padding:12px 24px;margin:8px;font-size:17px';
  card.append(name, document.createElement('br'), save, cancel); box.append(card); document.body.append(box);
  let result = ''; cancel.onclick = () => { box.remove(); done(result) };
  save.onclick = () => {
    if (navigator.canShare && navigator.canShare({files: [file]})) navigator.share({files: [file]}).then(() => { result = 'Saved.'; cancel.onclick() }).catch(() => {});
    else { const a = document.createElement('a'); a.href = URL.createObjectURL(file); a.download = name; document.body.append(a); a.click(); a.remove(); result = 'Saved. Look in your downloads.'; cancel.onclick() }
  };
}""")
}

@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
private fun picture(data: String): ImageBitmap? = runCatching {
    org.jetbrains.skia.Image.makeFromEncoded(kotlin.io.encoding.Base64.decode(data)).toComposeImageBitmap()
}.getOrNull()

/** A private picture, or null when there is none or it is not yours to see. */
suspend fun fetchPicture(s: Session, path: String): ImageBitmap? = suspendCoroutine { c ->
    jsImageGet("$BASE_URL/storage/v1/object/authenticated/$path", s.token, API_KEY) { c.resume(if (it.isEmpty()) null else picture(it)) }
}
/** Lets the person choose a picture and saves it. Null when they cancel. */
suspend fun choosePicture(s: Session, path: String): ImageBitmap? {
    val (status, data) = suspendCoroutine<Pair<Int, String>> { c ->
        jsImagePick("$BASE_URL/storage/v1/object/$path", s.token, API_KEY) { st, d -> c.resume(st to d) }
    }
    if (status == -1) return null
    if (status == -2) throw Refused("That picture could not be read.")
    check(status != 0)
    if (status >= 300) throw Refused("The picture was not accepted.")
    return picture(data)
}
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
suspend fun offerFile(name: String, mime: String, bytes: ByteArray): String = suspendCoroutine { c ->
    jsOfferFile(name, mime, kotlin.io.encoding.Base64.encode(bytes)) { c.resume(it) }
}

object GroupImage {
    var bitmap by mutableStateOf<ImageBitmap?>(null)
    suspend fun load(s: Session): ImageBitmap? = fetchPicture(s, "group-images/${s.tenantId}/image")
}
fun ImageBitmap.asImageBitmap() = this
