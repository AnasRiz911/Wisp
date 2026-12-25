@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package me.anasrizz.wisp

import android.text.format.Formatter
import androidx.compose.animation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** What the gallery shows. */
class GalleryState {
    var open by mutableStateOf(false)
    var items by mutableStateOf<List<Vault.Entry>>(emptyList())
}

private val gate = Mutex()

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = s % 3600 / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Picture, length and size of a saved file, drawn from the encrypted file in memory only. */
@Composable
private fun rememberInfo(e: Vault.Entry): Vault.Info? {
    var info by remember(e.id) { mutableStateOf(Vault.info(e.id)) }
    LaunchedEffect(e.id) {
        if (info == null) gate.withLock { info = withContext(Dispatchers.IO) { runCatching { Vault.loadInfo(e) }.getOrNull() } }
    }
    return info
}

@Composable
private fun Cover(e: Vault.Entry, info: Vault.Info?, modifier: Modifier) {
    val audio = e.mime.startsWith("audio")
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
        val bmp = info?.thumb
        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(if (audio) Icons.Default.MusicNote else Icons.Default.Movie, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
        val d = info?.durationMs ?: 0L
        if (d > 0) Text(clock(d), Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xB3000000), RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall, color = Color.White)
        if (!audio && bmp != null) Icon(Icons.Default.PlayCircle, null, Modifier.size(34.dp), tint = Color(0xAAFFFFFF))
    }
}

private enum class Sort(val label: String) { NEW("Newest"), OLD("Oldest"), NAME("Name"), BIG("Largest") }

@Composable
fun VaultGallery(g: GalleryState, onPlay: (Vault.Entry) -> Unit, onDelete: (List<Vault.Entry>) -> Unit, onDeleteAll: () -> Unit) {
    WispTheme {
        AnimatedVisibility(g.open, enter = fadeIn() + slideInVertically { it / 10 }, exit = fadeOut() + slideOutVertically { it / 10 }) {
            val ctx = LocalContext.current
            var grid by remember { mutableStateOf(true) }
            var sort by remember { mutableStateOf(Sort.NEW) }
            var kind by remember { mutableIntStateOf(0) } // 0 all, 1 video, 2 audio
            var menu by remember { mutableStateOf(false) }
            var picked by remember { mutableStateOf(setOf<String>()) }
            var options by remember { mutableStateOf<Vault.Entry?>(null) }
            var confirm by remember { mutableStateOf<List<Vault.Entry>?>(null) }
            var confirmAll by remember { mutableStateOf(false) }
            val selecting = picked.isNotEmpty()
            val date = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
            val shown = remember(g.items, sort, kind) {
                val f = g.items.filter { kind == 0 || (kind == 2) == it.mime.startsWith("audio") }
                when (sort) {
                    Sort.NEW -> f.sortedByDescending { it.file.lastModified() }
                    Sort.OLD -> f.sortedBy { it.file.lastModified() }
                    Sort.NAME -> f.sortedBy { it.title.lowercase() }
                    Sort.BIG -> f.sortedByDescending { it.size }
                }
            }
            val used = g.items.sumOf { it.disk }
            val free = remember(g.items) { runCatching { android.os.StatFs(ctx.filesDir.path).availableBytes }.getOrDefault(0L) }
            fun tap(e: Vault.Entry) { if (selecting) picked = if (e.id in picked) picked - e.id else picked + e.id else onPlay(e) }
            fun hold(e: Vault.Entry) { picked = picked + e.id }

            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 14.dp)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (selecting) {
                            IconButton({ picked = emptySet() }) { Icon(Icons.Default.Close, "Cancel selection") }
                            Text("${picked.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            IconButton({ picked = shown.map { it.id }.toSet() }) { Icon(Icons.Default.SelectAll, "Select all") }
                            IconButton({ confirm = g.items.filter { it.id in picked } }) { Icon(Icons.Default.Delete, "Delete selected") }
                        } else {
                            IconButton({ g.open = false }) { Icon(Icons.Default.Close, "Close") }
                            Column(Modifier.weight(1f)) {
                                Text("Encrypted vault", style = MaterialTheme.typography.titleLarge)
                                Text("${g.items.size} saved · only Wisp can play these", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton({ grid = !grid }) { Icon(if (grid) Icons.Default.ViewList else Icons.Default.GridView, "Switch layout") }
                            Box {
                                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                                DropdownMenu(menu, { menu = false }) {
                                    Sort.values().forEach { s ->
                                        DropdownMenuItem({ Text("Sort: ${s.label}" + if (s == sort) "  ✓" else "") }, { sort = s; menu = false })
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem({ Text("Select all") }, { picked = shown.map { it.id }.toSet(); menu = false })
                                    if (g.items.isNotEmpty()) DropdownMenuItem({ Text("Delete everything") }, { confirmAll = true; menu = false })
                                }
                            }
                        }
                    }
                    Surface(Modifier.fillMaxWidth().padding(bottom = 10.dp), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Storage, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Text("${Formatter.formatShortFileSize(ctx, used)} used by the vault · ${Formatter.formatShortFileSize(ctx, free)} free on this phone",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (used + free > 0) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator({ (used / (used + free).toFloat()).coerceIn(0.02f, 1f) }, Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)))
                            }
                        }
                    }
                    Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("All", "Videos", "Audio").forEachIndexed { i, n -> FilterChip(kind == i, { kind = i }, label = { Text(n) }) }
                        Spacer(Modifier.weight(1f))
                        AssistChip({ sort = Sort.values()[(sort.ordinal + 1) % Sort.values().size] }, label = { Text(sort.label) }, leadingIcon = { Icon(Icons.Default.SwapVert, null, Modifier.size(18.dp)) })
                    }
                    if (shown.isEmpty()) {
                        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
                            Text(if (g.items.isEmpty()) "Nothing saved yet.\nWhile a video plays, open the player's options and choose Save to encrypted vault." else "Nothing in this filter.",
                                Modifier.padding(32.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (grid) {
                        LazyVerticalGrid(GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(shown, key = { it.id }) { e ->
                                val info = rememberInfo(e)
                                Column(Modifier.combinedClickable(onClick = { tap(e) }, onLongClick = { hold(e) })) {
                                    Box {
                                        Cover(e, info, Modifier.fillMaxWidth().aspectRatio(16f / 10f))
                                        if (selecting) Checkbox(e.id in picked, { tap(e) }, Modifier.align(Alignment.TopStart))
                                        else IconButton({ options = e }, Modifier.align(Alignment.TopEnd).size(36.dp)) {
                                            Icon(Icons.Default.MoreVert, "Options", tint = Color.White, modifier = Modifier.background(Color(0x66000000), CircleShape).padding(4.dp))
                                        }
                                    }
                                    Text(e.title, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                                    Text(listOfNotNull(Formatter.formatShortFileSize(ctx, e.size), info?.let { i -> minOf(i.width, i.height).takeIf { it > 0 }?.let { "${it}p" } }).joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(shown, key = { it.id }) { e ->
                                val info = rememberInfo(e)
                                Surface(Modifier.fillMaxWidth().combinedClickable(onClick = { tap(e) }, onLongClick = { hold(e) }), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
                                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (selecting) Checkbox(e.id in picked, { tap(e) })
                                        Cover(e, info, Modifier.width(130.dp).aspectRatio(16f / 10f))
                                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                            Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                            Text(Formatter.formatShortFileSize(ctx, e.size) + " · " + date.format(Date(e.file.lastModified())), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                            if (e.page.isNotEmpty()) Text(e.page, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (!selecting) IconButton({ options = e }) { Icon(Icons.Default.MoreVert, "Options") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            options?.let { e ->
                val info = rememberInfo(e)
                ModalBottomSheet({ options = null }, containerColor = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Cover(e, info, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        Text(e.title, style = MaterialTheme.typography.titleMedium)
                        val rows = listOfNotNull(
                            "Size" to Formatter.formatShortFileSize(ctx, e.size),
                            "Stored on disk" to Formatter.formatShortFileSize(ctx, e.disk) + " (encrypted)",
                            info?.takeIf { it.durationMs > 0 }?.let { "Length" to clock(it.durationMs) },
                            info?.takeIf { it.width > 0 }?.let { "Resolution" to "${it.width}×${it.height}" },
                            e.mime.takeIf { it.isNotBlank() }?.let { "Type" to it },
                            "Saved" to date.format(Date(e.file.lastModified())),
                            e.page.takeIf { it.isNotEmpty() }?.let { "Source" to it })
                        rows.forEach { (k, v) ->
                            Row { Text(k, Modifier.width(110.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(v, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button({ options = null; onPlay(e) }) { Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play") }
                            if (e.page.isNotEmpty()) OutlinedButton({
                                ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Source", e.page))
                                android.widget.Toast.makeText(ctx, "Link copied", android.widget.Toast.LENGTH_SHORT).show()
                            }) { Icon(Icons.Default.Link, null); Spacer(Modifier.width(6.dp)); Text("Copy link") }
                            OutlinedButton({ options = null; confirm = listOf(e) }) { Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp)); Text("Delete") }
                        }
                    }
                }
            }
            confirm?.let { list ->
                AlertDialog({ confirm = null }, title = { Text(if (list.size == 1) "Delete this file?" else "Delete ${list.size} files?") },
                    text = { Text(if (list.size == 1) list[0].title else "They will be permanently erased from the vault.") },
                    confirmButton = { TextButton({ onDelete(list); picked = emptySet(); confirm = null }) { Text("Delete") } },
                    dismissButton = { TextButton({ confirm = null }) { Text("Keep") } })
            }
            if (confirmAll) AlertDialog({ confirmAll = false }, title = { Text("Delete everything?") },
                text = { Text("All ${g.items.size} saved files will be erased. This cannot be undone.") },
                confirmButton = { TextButton({ onDeleteAll(); picked = emptySet(); confirmAll = false }) { Text("Delete all") } },
                dismissButton = { TextButton({ confirmAll = false }) { Text("Keep") } })
        }
    }
}
