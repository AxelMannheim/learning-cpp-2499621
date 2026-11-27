package de.lokalplayer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private enum class MusicSort(val label: String) { TITLE("Titel"), ARTIST("Künstler"), ALBUM("Album"), NEWEST("Neueste") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerApp(conn: PlayerConnection, store: PositionStore) {
    val context = LocalContext.current
    val audioPermission =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    val permissions = buildList {
        add(audioPermission)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result -> granted = result[audioPermission] == true }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(permissions) }

    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(granted, reloadKey) {
        if (granted) tracks = withContext(Dispatchers.IO) { AudioRepository.load(context) }
    }

    // Position laufend aktualisieren; Podcast-Fortschritt alle paar Sekunden neu einlesen.
    var storeVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(conn.controller) {
        var n = 0
        while (true) {
            conn.tick()
            if (++n % 6 == 0) storeVersion++
            delay(500)
        }
    }

    var showFullPlayer by rememberSaveable { mutableStateOf(false) }
    if (showFullPlayer && conn.currentItem != null) {
        BackHandler { showFullPlayer = false }
        FullPlayer(conn, store, onClose = { showFullPlayer = false })
        return
    }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(MusicSort.TITLE) }
    var hideFinished by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Lokal Player") },
                actions = {
                    if (tab == 0) {
                        Box {
                            IconButton(onClick = { sortMenu = true }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, "Sortieren")
                            }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                MusicSort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s.label) },
                                        leadingIcon = { if (s == sort) Icon(Icons.Filled.Check, null) },
                                        onClick = { sort = s; sortMenu = false }
                                    )
                                }
                            }
                        }
                    }
                    IconButton(onClick = { reloadKey++ }) { Icon(Icons.Filled.Refresh, "Neu einlesen") }
                }
            )
        },
        bottomBar = {
            if (conn.currentItem != null) MiniPlayer(conn, onOpen = { showFullPlayer = true })
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (!granted) {
                PermissionHint { launcher.launch(permissions) }
                return@Column
            }
            TabRow(selectedTabIndex = tab) {
                Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Musik") },
                    icon = { Icon(Icons.Filled.MusicNote, null) })
                Tab(tab == 1, onClick = { tab = 1; storeVersion++ }, text = { Text("Podcasts") },
                    icon = { Icon(Icons.Filled.Podcasts, null) })
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                placeholder = { Text("Suchen …") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Leeren") }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
            )

            val all = tracks
            if (all == null) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            val q = query.trim().lowercase()
            fun Track.matches() = q.isEmpty() ||
                q in title.lowercase() || q in artist.lowercase() || q in album.lowercase()

            if (tab == 0) {
                val music = remember(all, q, sort) {
                    val list = all.filter { !it.isPodcast && it.matches() }
                    when (sort) {
                        MusicSort.TITLE -> list.sortedBy { it.title.lowercase() }
                        MusicSort.ARTIST -> list.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.title.lowercase() }))
                        MusicSort.ALBUM -> list.sortedWith(compareBy({ it.album.lowercase() }, { it.title.lowercase() }))
                        MusicSort.NEWEST -> list.sortedByDescending { it.dateAddedSec }
                    }
                }
                MusicList(music, conn.currentItem?.mediaId, conn)
            } else {
                val podcasts = remember(all, q, hideFinished, storeVersion) {
                    all.filter { it.isPodcast && it.matches() && !(hideFinished && store.isFinished(it.mediaId)) }
                        .groupBy { it.album }
                        .toSortedMap(String.CASE_INSENSITIVE_ORDER)
                        .mapValues { (_, eps) -> eps.sortedBy { it.title.lowercase() } }
                }
                Row(Modifier.padding(horizontal = 12.dp)) {
                    FilterChip(
                        selected = hideFinished,
                        onClick = { hideFinished = !hideFinished },
                        label = { Text("Gehörte ausblenden") },
                        leadingIcon = { if (hideFinished) Icon(Icons.Filled.Check, null) }
                    )
                }
                PodcastList(podcasts, conn, store, storeVersion, onChanged = { storeVersion++ })
            }
        }
    }
}

@Composable
private fun PermissionHint(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Filled.LibraryMusic, null, Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            "Damit die App deine Musik und Podcasts findet, braucht sie Zugriff auf die Audiodateien auf deinem Handy.",
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRequest) { Text("Zugriff erlauben") }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MusicList(music: List<Track>, currentId: String?, conn: PlayerConnection) {
    if (music.isEmpty()) {
        EmptyHint("Keine Musik gefunden.\nKopiere Musikdateien z. B. in den Ordner „Music“ auf deinem Handy.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { conn.playMusic(music, 0) }) {
                    Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Alle abspielen")
                }
                FilledTonalButton(onClick = { conn.playMusic(music, music.indices.random(), shuffled = true) }) {
                    Icon(Icons.Filled.Shuffle, null); Spacer(Modifier.width(4.dp)); Text("Zufällig")
                }
            }
            Text(
                "${music.size} Titel",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        itemsIndexed(music, key = { _, t -> t.id }) { index, t ->
            val active = t.mediaId == currentId
            ListItem(
                modifier = Modifier.clickable { conn.playMusic(music, index) },
                leadingContent = {
                    Icon(
                        if (active) Icons.Filled.GraphicEq else Icons.Filled.MusicNote, null,
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                headlineContent = {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (active) FontWeight.SemiBold else null)
                },
                supportingContent = { Text("${t.artist} · ${t.album}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingContent = { Text(formatTime(t.durationMs), style = MaterialTheme.typography.labelMedium) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PodcastList(
    shows: Map<String, List<Track>>,
    conn: PlayerConnection,
    store: PositionStore,
    storeVersion: Int,
    onChanged: () -> Unit,
) {
    if (shows.isEmpty()) {
        EmptyHint("Keine Podcasts gefunden.\nPodcasts erkennt die App am Ordner „Podcasts“ (oder einem Ordner mit „Podcast“ im Namen) und an Hörbuch-Dateien in „Audiobooks“.")
        return
    }
    val currentId = conn.currentItem?.mediaId
    LazyColumn(Modifier.fillMaxSize()) {
        shows.forEach { (show, episodes) ->
            stickyHeader(key = "h_$show") {
                Text(
                    show,
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(episodes, key = { it.id }) { ep ->
                val active = ep.mediaId == currentId
                val finished = remember(storeVersion, ep.id) { store.isFinished(ep.mediaId) }
                val savedPos = remember(storeVersion, ep.id) { store.position(ep.mediaId) }
                val pos = if (active) conn.positionMs else savedPos
                val status = when {
                    finished -> "Gehört · ${formatTime(ep.durationMs)}"
                    pos > 0 -> "${formatTime(pos)} von ${formatTime(ep.durationMs)} · noch ${formatRemaining(ep.durationMs - pos)}"
                    else -> "Neu · ${formatTime(ep.durationMs)}"
                }
                ListItem(
                    modifier = Modifier.clickable {
                        if (active) conn.togglePlay() else conn.playPodcast(ep, store)
                    },
                    leadingContent = {
                        Icon(
                            when {
                                active && conn.isPlaying -> Icons.Filled.GraphicEq
                                else -> Icons.Filled.PlayCircle
                            }, null,
                            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    headlineContent = {
                        Text(ep.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (finished && !active) MaterialTheme.colorScheme.onSurfaceVariant
                                    else if (active) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface)
                    },
                    supportingContent = {
                        Column {
                            Text(status, style = MaterialTheme.typography.bodySmall)
                            if (!finished && pos > 0 && ep.durationMs > 0) {
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { (pos.toFloat() / ep.durationMs).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp))
                                )
                            }
                        }
                    },
                    trailingContent = {
                        IconButton(onClick = {
                            if (finished) store.markUnplayed(ep.mediaId) else store.markFinished(ep.mediaId)
                            onChanged()
                        }) {
                            Icon(
                                if (finished) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                                if (finished) "Als ungehört markieren" else "Als gehört markieren",
                                tint = if (finished) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun MiniPlayer(conn: PlayerConnection, onOpen: () -> Unit) {
    val item = conn.currentItem ?: return
    val podcast = item.isPodcast
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Column(Modifier.navigationBarsPadding()) {
            val progress = if (conn.durationMs > 0) conn.positionMs.toFloat() / conn.durationMs else 0f
            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(2.dp))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(item.mediaMetadata.title?.toString().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(
                        (if (podcast) item.mediaMetadata.albumTitle else item.mediaMetadata.artist)?.toString().orEmpty(),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (podcast) {
                    IconButton(onClick = conn::seekBack) { Icon(Icons.Filled.Replay10, "10 Sekunden zurück") }
                }
                IconButton(onClick = conn::togglePlay) {
                    Icon(if (conn.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (conn.isPlaying) "Pause" else "Abspielen", Modifier.size(32.dp))
                }
                if (podcast) {
                    IconButton(onClick = conn::seekForward) { Icon(Icons.Filled.Forward30, "30 Sekunden vor") }
                } else {
                    IconButton(onClick = conn::next, enabled = conn.hasNext) { Icon(Icons.Filled.SkipNext, "Nächster Titel") }
                }
            }
        }
    }
}

@Composable
private fun FullPlayer(conn: PlayerConnection, store: PositionStore, onClose: () -> Unit) {
    val item = conn.currentItem ?: return
    val meta = item.mediaMetadata
    val podcast = item.isPodcast
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.fillMaxWidth(0.75f).aspectRatio(1f).clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                Alignment.Center
            ) {
                Icon(
                    if (podcast) Icons.Filled.Podcasts else Icons.Filled.MusicNote, null,
                    Modifier.fillMaxSize(0.45f), tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.height(32.dp))
            Text(meta.title?.toString().orEmpty(), style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(meta.artist, meta.albumTitle).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(24.dp))

            var dragging by remember { mutableStateOf<Float?>(null) }
            val dur = conn.durationMs
            val fraction = dragging ?: if (dur > 0) (conn.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
            Slider(
                value = fraction,
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let { conn.seekTo((it * dur).toLong()) }
                    dragging = null
                },
                enabled = dur > 0
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime((fraction * dur).toLong()), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text(if (podcast) "-" + formatTime(dur - (fraction * dur).toLong()) else formatTime(dur),
                    style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.height(16.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                if (podcast) {
                    BigIcon(Icons.Filled.Replay10, "10 Sekunden zurück", conn::seekBack)
                    PlayButton(conn)
                    BigIcon(Icons.Filled.Forward30, "30 Sekunden vor", conn::seekForward)
                } else {
                    IconButton(onClick = conn::toggleShuffle) {
                        Icon(Icons.Filled.Shuffle, "Zufallswiedergabe",
                            tint = if (conn.shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    BigIcon(Icons.Filled.SkipPrevious, "Vorheriger Titel", conn::previous)
                    PlayButton(conn)
                    BigIcon(Icons.Filled.SkipNext, "Nächster Titel", conn::next, enabled = conn.hasNext)
                    IconButton(onClick = conn::cycleRepeat) {
                        Icon(
                            if (conn.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            "Wiederholen",
                            tint = if (conn.repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary
                                   else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (podcast) {
                Spacer(Modifier.height(24.dp))
                Text("Geschwindigkeit", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.8f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                        FilterChip(
                            selected = kotlin.math.abs(conn.speed - s) < 0.01f,
                            onClick = { conn.changeSpeed(s); store.podcastSpeed = s },
                            label = { Text(formatSpeed(s)) }
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun PlayButton(conn: PlayerConnection) {
    FilledIconButton(onClick = conn::togglePlay, modifier = Modifier.size(72.dp)) {
        Icon(if (conn.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            if (conn.isPlaying) "Pause" else "Abspielen", Modifier.size(40.dp))
    }
}

@Composable
private fun BigIcon(icon: ImageVector, desc: String, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp)) {
        Icon(icon, desc, Modifier.size(36.dp))
    }
}

fun formatTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun formatRemaining(ms: Long): String {
    val min = (ms.coerceAtLeast(0) / 60_000).coerceAtLeast(1)
    return if (min >= 60) "${min / 60} Std. ${min % 60} Min." else "$min Min."
}

private fun formatSpeed(s: Float): String =
    (if (s % 1f == 0f) "%.0f".format(s) else "%.2f".format(s).trimEnd('0').replace('.', ',')) + "×"
