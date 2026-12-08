package com.roc.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.roc.data.LocationDb
import com.roc.data.NavBus
import com.roc.data.Note
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.format.DateTimeFormatter

/** Tüm notlar, aranabilir. Dokununca o güne gider. */
@Composable
fun NotesScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    var q by rememberSaveable { mutableStateOf("") }
    var notes by remember { mutableStateOf<List<Note>?>(null) }
    LaunchedEffect(q) {
        delay(200)
        notes = withContext(Dispatchers.IO) { db.searchNotes(q.trim()) }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            q, { q = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            placeholder = { Text(L("Notlarda ara")) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
        val list = notes
        if (list != null && list.isEmpty()) {
            Text(
                if (q.isBlank()) L("Henüz not yok. Günlük ekranında bir durağın ⋮ menüsünden not ekleyebilirsin.")
                else L("\"%1\$s\" için not bulunamadı.", q),
                Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(list.orEmpty(), key = { it.id }) { n ->
                val day = Instant.ofEpochMilli(n.start).atZone(zone).toLocalDate()
                ListItem(
                    overlineContent = {
                        Text(DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", TR).format(day) + " · " + fmtTime(n.start))
                    },
                    headlineContent = { Text(n.text, maxLines = 3, overflow = TextOverflow.Ellipsis) },
                    supportingContent = n.label?.let { { Text(it) } },
                    modifier = Modifier.clickable { NavBus.openDay.value = day }
                )
            }
        }
    }
}
