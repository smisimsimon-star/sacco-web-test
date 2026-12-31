package app.sacco.platform

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

/** Finds a tool by name. Only tools this person is already allowed to open are listed. */
@Composable
fun ToolSearch(access: Access, canRecord: Boolean, onPick: (String) -> Unit) {
    var words by remember { mutableStateOf("") }
    OutlinedTextField(words, { words = it }, label = { Text("Search your group") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    val typed = words.trim()
    if (typed.isEmpty()) return
    val found = categories.map { it.label }
        .filter { access.official || it != "Governance" }
        .flatMap { c -> tiles(c, canRecord, access).filter { it.go.isNotEmpty() &&
            (it.label.contains(typed, true) || c.contains(typed, true)) } }
        .distinctBy { it.go }
    if (found.isEmpty()) Text("Nothing found.") else TileGrid(found, onPick)
}
