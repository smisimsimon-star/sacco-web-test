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


private val contactParts = listOf("name" to "Name", "relationship" to "Relationship", "phone" to "Phone", "address" to "Address")

fun contactKey(i: Int, part: String) = "c${i}_$part"

/** Five contact persons: the first two are required, the other three are optional. */
@Composable
fun ContactInputs(value: (String) -> String, set: (String, String) -> Unit) {
    for (i in 0 until 5) {
        Text("Contact person ${i + 1}" + if (i < 2) " (required)" else " (optional)", style = MaterialTheme.typography.titleSmall)
        contactParts.forEach { (part, label) ->
            val key = contactKey(i, part)
            OutlinedTextField(value(key), { set(key, it) }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** The filled-in contacts, leaving out empty ones. */
fun contactList(value: (String) -> String): JSONArray {
    val list = JSONArray()
    for (i in 0 until 5) {
        val one = JSONObject()
        contactParts.forEach { (part, _) -> value(contactKey(i, part)).trim().let { if (it.isNotEmpty()) one.put(part, it) } }
        if (one.length() > 0) list.put(one)
    }
    return list
}

fun contactValues(list: JSONArray?): Map<String, String> {
    val values = mutableMapOf<String, String>()
    if (list != null) for (i in 0 until minOf(list.length(), 5)) contactParts.forEach { (part, _) ->
        values[contactKey(i, part)] = list.getJSONObject(i).optString(part)
    }
    return values
}
