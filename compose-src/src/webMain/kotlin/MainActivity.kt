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
fun App() {
    var welcomed by remember { mutableStateOf(false) }
    var signedInAs by remember { mutableStateOf<Session?>(null) }
    val session = signedInAs
    var owner by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    val signedOwner = owner
    when {
        session != null -> Home(session) { signedInAs = null }
        signedOwner != null -> OwnerScreen(signedOwner.first, signedOwner.second) { owner = null }
        !welcomed -> WelcomeScreens { welcomed = true }
        else -> SignIn(onOwner = { token, codes -> owner = token to codes }) { signedInAs = it }
    }
}

@Composable
fun Help(title: String, note: String) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(32.dp)) { Text("?") }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
        title = { Text(title) },
        text = { Text(note) },
    )
}

@Composable
fun Field(label: String, value: String, note: String, secret: Boolean = false, icon: ImageVector? = null, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
            trailingIcon = if (secret) ({ Eye(visible) { visible = !visible } }) else null,
            visualTransformation = if (secret && !visible) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.NumberPassword else KeyboardType.Ascii),
            modifier = Modifier.weight(1f).shadow(6.dp, RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp),
            leadingIcon = icon?.let { { Icon(it, null, tint = Color(0xFF0A5A60)) } },
            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White, unfocusedContainerColor = Color.White),
        )
        Spacer(Modifier.width(8.dp))
        Help(label, note)
    }
}

@Composable
fun SignIn(onOwner: (String, List<String>) -> Unit, onDone: (Session) -> Unit) {
    val scope = rememberCoroutineScope()
    var firstTime by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun submit() {
        busy = true
        message = ""
        val id = account.trim().uppercase()
        val isOwner = id.startsWith("OWNER-")
        val body = JSONObject().put("action", if (firstTime) "activate" else if (isOwner) "signin" else "login")
            .put("account_id", id).put("pin", pin).put("device_hash", deviceHash())
        if (firstTime) body.put("code", code.trim())
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { if (isOwner) ownerCall(body) else authCall(body) }.getOrNull() }
            busy = false
            when {
                r == null -> message = "Could not connect. Check your internet."
                r.optBoolean("pending") -> message = "Saved. Wait for your group to approve you, then sign in."
                r.optBoolean("ok") && isOwner -> {
                    val list = r.optJSONArray("codes")
                    onOwner(r.getJSONObject("session").getString("access_token"),
                        if (list == null) emptyList() else (0 until list.length()).map { list.getString(it) })
                }
                r.optBoolean("ok") -> onDone(Session(id, r.getJSONObject("session").getString("access_token"),
                    r.optString("tenant_id").ifEmpty { r.getJSONObject("profile").getString("tenant_id") }))
                else -> message = when (r.optString("reason").ifEmpty { r.optString("error") }) {
                    "pending_approval" -> "Your PIN is correct, but your group has not approved you yet."
                    "group_inactive" -> "Your group is suspended or deactivated. Contact the platform owner."
                    "locked" -> "Too many wrong tries. Your account is locked."
                    "invalid_code" -> "That code is wrong, expired or already used. If you have set up before, tap I already have a PIN."
                    "setup_needed" -> "Tap 'First time or new phone' and set your PIN."
                    "new_phone" -> "This phone is not approved. Tap 'First time or new phone' and use a recovery code."
                    "pin_not_acceptable" -> "Choose a PIN that is harder to guess."
                    else -> "Sign-in failed. Check your details, or use 'First time or new phone'."
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().drawBehind { scene() }) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val round = RoundedCornerShape(24.dp)
            Box(Modifier.size(112.dp)) {
                Logo(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().clip(round).background(Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.28f), 0.45f to Color.Transparent, 1f to Color.White.copy(alpha = 0.10f))))
            }
            if (firstTime) Text("Set up this phone", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Field("Account ID", account, "The ID your group gave you: group code, member number and a check letter.", icon = Icons.Outlined.Person) { account = it }
            if (firstTime) Field("Code", code, "The one-time code from your group, used to activate your account or a new phone.") { code = it }
            Field(if (firstTime) "Choose a PIN" else "PIN", pin, "Your secret number. Never share it, not even with officials.", secret = true, icon = Icons.Outlined.Lock) { pin = it }
            val ready = !busy && account.isNotBlank() && pin.isNotBlank() && (!firstTime || code.isNotBlank())
            val pill = RoundedCornerShape(28.dp)
            Box(
                Modifier.fillMaxWidth().height(56.dp).shadow(8.dp, pill).clip(pill)
                    .background(Brush.verticalGradient(0f to Color(0xFF4FB3AE), 0.5f to Color(0xFF11757B), 1f to Color(0xFF06454D)))
                    .border(1.5.dp, Color(0xFFE8C266), pill).alpha(if (ready) 1f else 0.6f)
                    .clickable(enabled = ready) { submit() },
                contentAlignment = Alignment.Center,
            ) { Text(if (busy) "Please wait" else "Continue  \u2192", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
            TextButton(onClick = { firstTime = !firstTime; message = "" }) { Text(if (firstTime) "I already have a PIN" else "First time or new phone", fontWeight = FontWeight.Bold) }
            if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(20.dp))
            val ink = Color(0xFF0B3F48)
            Text("Grow with your group", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = ink)
            Text("Save  \u2022  Grow  \u2022  Prosper", color = Color(0xFF2F7378))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Icons.Outlined.CheckCircle to "Every payment gets a receipt", Icons.Outlined.Person to "Run by your group's own rules",
                    Icons.Outlined.Lock to "Your PIN, your approved phone").forEach { (icon, words) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, null, Modifier.size(20.dp), tint = Color(0xFF8F6216))
                        Spacer(Modifier.width(10.dp))
                        Text(words, color = ink)
                    }
                }
            }
            Spacer(Modifier.height(48.dp))
        }
    }
}

/** The sign-in background: soft sunrise, hills and a gold line. */
private fun DrawScope.scene() {
    val w = size.width
    val h = size.height
    drawRect(Brush.verticalGradient(listOf(Color(0xFFBFE3E5), Color(0xFFF4FBFA), Color(0xFFFDF6E4), Color(0xFFCFE8E4))))
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF3CC), Color.Transparent), Offset(w / 2, h * 0.12f), w * 0.6f), w * 0.6f, Offset(w / 2, h * 0.12f))
    listOf(Triple(0.12f, 0.24f, 14f), Triple(0.86f, 0.31f, 18f), Triple(0.78f, 0.05f, 9f), Triple(0.94f, 0.47f, 11f), Triple(0.09f, 0.79f, 10f))
        .forEach { (x, y, r) -> drawCircle(Color.White.copy(alpha = 0.55f), r.dp.toPx(), Offset(w * x, h * y)) }
    fun hill(start: Float, a: Float, b: Float, end: Float) = Path().apply {
        moveTo(0f, h * start)
        cubicTo(w * 0.3f, h * a, w * 0.65f, h * b, w, h * end)
    }
    fun fill(p: Path, colour: Color) = drawPath(p.apply { lineTo(w, h); lineTo(0f, h); close() }, colour)
    fill(hill(0.84f, 0.77f, 0.89f, 0.81f), Color(0x8C8CC7BF))
    fill(hill(0.89f, 0.83f, 0.93f, 0.87f), Color(0x993F9A93))
    fill(hill(0.93f, 0.89f, 1.0f, 0.93f), Color(0xFF0A5A60))
    drawPath(hill(0.928f, 0.888f, 0.998f, 0.928f), Color(0xFFD9AE4E), style = Stroke(4.dp.toPx()))
}
