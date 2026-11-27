package de.lokalplayer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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

    val settings = remember { ViewSettings(context) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val podcastTab = tab == 1
    var musicGrouping by remember { mutableStateOf(settings.grouping(false)) }
    var musicOrder by remember { mutableStateOf(settings.order(false)) }
    var podGrouping by remember { mutableStateOf(settings.grouping(true)) }
    var podOrder by remember { mutableStateOf(settings.order(true)) }
    val grouping = if (podcastTab) podGrouping else musicGrouping
    val order = if (podcastTab) podOrder else musicOrder
    fun setView(g: Grouping, o: SortOrder) {
        if (podcastTab) { podGrouping = g; podOrder = o } else { musicGrouping = g; musicOrder = o }
        settings.save(podcastTab, g, o)
    }

    var query by rememberSaveable { mutableStateOf("") }
    var hideFinished by rememberSaveable { mutableStateOf(false) }
    var viewMenu by remember { mutableStateOf(false) }

    // Auf- und zugeklappte Gruppen sowie Suchtexte innerhalb der Gruppen (je Tab und Gruppierung)
    val expanded = remember(tab, grouping) { mutableStateMapOf<String, Boolean>() }
    val groupQueries = remember(tab, grouping) { mutableStateMapOf<String, String>() }
    val listState = remember(tab, grouping) { LazyListState() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Lokal Player") },
                actions = {
                    Box {
                        IconButton(onClick = { viewMenu = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, "Ansicht und Sortierung")
                        }
                        DropdownMenu(expanded = viewMenu, onDismissRequest = { viewMenu = false }) {
                            MenuSection("Zusammenfassen nach")
                            (if (podcastTab) podcastGroupings else musicGroupings).forEach { g ->
                                DropdownMenuItem(
                                    text = { Text(g.label) },
                                    leadingIcon = { RadioMark(g == grouping) },
                                    onClick = { setView(g, order); viewMenu = false }
                                )
                            }
                            HorizontalDivider()
                            MenuSection("Sortieren nach")
                            SortOrder.entries.forEach { o ->
                                DropdownMenuItem(
                                    text = { Text(o.label) },
                                    leadingIcon = { RadioMark(o == order) },
                                    onClick = { setView(grouping, o); viewMenu = false }
                                )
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
                placeholder = { Text("Überall suchen …") },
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
            val q = query.trim()
            val groups = remember(all, q, podcastTab, grouping, order, hideFinished, storeVersion) {
                val visible = all.filter {
                    it.isPodcast == podcastTab && it.matches(q) &&
                        !(podcastTab && hideFinished && store.isFinished(it.mediaId))
                }
                groupTracks(visible, grouping, order)
            }
            val searching = q.isNotEmpty()
            fun isOpen(key: String) = expanded[key] ?: searching

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (podcastTab) {
                    FilterChip(
                        selected = hideFinished,
                        onClick = { hideFinished = !hideFinished },
                        label = { Text("Gehörte ausblenden") },
                        leadingIcon = { if (hideFinished) Icon(Icons.Filled.Check, null) }
                    )
                } else {
                    val flat = groups.flatMap { it.tracks }
                    FilledTonalIconButton(onClick = { if (flat.isNotEmpty()) conn.playMusic(flat, 0) }) {
                        Icon(Icons.Filled.PlayArrow, "Alle abspielen")
                    }
                    FilledTonalIconButton(onClick = {
                        if (flat.isNotEmpty()) conn.playMusic(flat, flat.indices.random(), shuffled = true)
                    }) { Icon(Icons.Filled.Shuffle, "Alle zufällig abspielen") }
                }
                Spacer(Modifier.weight(1f))
                if (groups.any { isOpen(it.key) }) {
                    TextButton(onClick = { groups.forEach { expanded[it.key] = false } }) { Text("Alle einklappen") }
                } else {
                    Text(
                        "${groups.size} Gruppen",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (groups.isEmpty()) {
                EmptyHint(
                    when {
                        searching -> "Nichts gefunden für „$q“."
                        podcastTab -> "Keine Podcasts gefunden.\nPodcasts erkennt die App am Ordner „Podcasts“ (oder einem Ordner mit „Podcast“ im Namen) und an Hörbüchern in „Audiobooks“."
                        else -> "Keine Musik gefunden.\nKopiere Musikdateien z. B. in den Ordner „Music“ auf deinem Handy."
                    }
                )
                return@Column
            }

            GroupedTrackList(
                groups = groups,
                grouping = grouping,
                podcast = podcastTab,
                listState = listState,
                isOpen = ::isOpen,
                onToggle = { key -> expanded[key] = !isOpen(key) },
                groupQuery = { groupQueries[it].orEmpty() },
                onGroupQuery = { key, text -> groupQueries[key] = text },
                conn = conn,
                store = store,
                storeVersion = storeVersion,
                onStoreChanged = { storeVersion++ },
            )
        }
    }
}

private fun Track.matches(q: String): Boolean {
    if (q.isEmpty()) return true
    return title.contains(q, true) || artist.contains(q, true) || album.contains(q, true) ||
        fileName.contains(q, true) || folder.contains(q, true)
}

@Composable
private fun MenuSection(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun RadioMark(selected: Boolean) {
    Icon(
        if (selected) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked, null,
        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    )
}

@Composable
private fun PermissionHint(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painterResource(R.drawable.logo), null,
            Modifier.size(120.dp).clip(RoundedCornerShape(28.dp))
        )
        Spacer(Modifier.height(24.dp))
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupedTrackList(
    groups: List<TrackGroup>,
    grouping: Grouping,
    podcast: Boolean,
    listState: LazyListState,
    isOpen: (String) -> Boolean,
    onToggle: (String) -> Unit,
    groupQuery: (String) -> String,
    onGroupQuery: (String, String) -> Unit,
    conn: PlayerConnection,
    store: PositionStore,
    storeVersion: Int,
    onStoreChanged: () -> Unit,
) {
    val currentId = conn.currentItem?.mediaId
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        groups.forEach { group ->
            val open = isOpen(group.key)
            val gq = groupQuery(group.key).trim()
            val shown = if (gq.isEmpty()) group.tracks else group.tracks.filter { it.matches(gq) }

            stickyHeader(key = "h_${group.key}") {
                GroupHeader(
                    group = group,
                    grouping = grouping,
                    podcast = podcast,
                    open = open,
                    containsCurrent = group.tracks.any { it.mediaId == currentId },
                    newCount = if (podcast) remember(storeVersion, group) {
                        group.tracks.count { !store.isFinished(it.mediaId) && store.position(it.mediaId) == 0L }
                    } else 0,
                    onToggle = { onToggle(group.key) },
                    onPlay = { if (shown.isNotEmpty()) conn.playMusic(shown, 0) },
                )
            }
            if (!open) return@forEach

            if (group.tracks.size >= 6) {
                item(key = "s_${group.key}") {
                    OutlinedTextField(
                        value = groupQuery(group.key),
                        onValueChange = { onGroupQuery(group.key, it) },
                        modifier = Modifier.fillMaxWidth().padding(start = 48.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                        placeholder = { Text("In „${group.key}“ suchen …", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.size(20.dp)) },
                        trailingIcon = {
                            if (gq.isNotEmpty()) IconButton(onClick = { onGroupQuery(group.key, "") }) {
                                Icon(Icons.Filled.Close, "Leeren", Modifier.size(20.dp))
                            }
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        shape = RoundedCornerShape(20.dp),
                    )
                }
            }
            if (shown.isEmpty()) {
                item(key = "e_${group.key}") {
                    Text(
                        "Kein Treffer in dieser Gruppe.",
                        Modifier.padding(start = 56.dp, top = 8.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            itemsIndexed(shown, key = { _, t -> t.id }) { index, t ->
                if (podcast) {
                    EpisodeRow(t, t.mediaId == currentId, conn, store, storeVersion, onStoreChanged)
                } else {
                    SongRow(t, t.mediaId == currentId, grouping, onClick = { conn.playMusic(shown, index) })
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(
    group: TrackGroup,
    grouping: Grouping,
    podcast: Boolean,
    open: Boolean,
    containsCurrent: Boolean,
    newCount: Int,
    onToggle: () -> Unit,
    onPlay: () -> Unit,
) {
    val count = group.tracks.size
    val unit = if (podcast) (if (count == 1) "Folge" else "Folgen") else (if (count == 1) "Titel" else "Titel")
    val subtitle = buildString {
        append("$count $unit")
        if (grouping == Grouping.ALBUM || grouping == Grouping.SHOW) {
            val artists = group.tracks.map { it.artist }.distinct()
            if (!podcast) append(" · ").append(if (artists.size == 1) artists[0] else "Verschiedene Künstler")
        }
        if (podcast && newCount > 0) append(" · $newCount neu")
    }
    Surface(
        color = if (open) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle)
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (open) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                if (open) "Zuklappen" else "Aufklappen"
            )
            Spacer(Modifier.width(8.dp))
            val icon = when (grouping) {
                Grouping.FOLDER -> Icons.Filled.Folder
                Grouping.ARTIST -> Icons.Filled.Person
                Grouping.ALBUM -> Icons.Filled.Album
                Grouping.SHOW -> Icons.Filled.Podcasts
                Grouping.TITLE, Grouping.FILE -> null
            }
            if (icon != null) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    group.key, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = if (icon == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                    color = if (containsCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!podcast) {
                IconButton(onClick = onPlay) { Icon(Icons.Filled.PlayCircle, "Gruppe abspielen") }
            }
        }
    }
}

@Composable
private fun FileNameLine(t: Track) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.InsertDriveFile, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.width(4.dp))
        Text(
            t.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun SongRow(t: Track, active: Boolean, grouping: Grouping, onClick: () -> Unit) {
    // Was die Gruppe schon aussagt, muss nicht in jeder Zeile stehen.
    val info = when (grouping) {
        Grouping.ALBUM -> t.artist
        Grouping.ARTIST -> t.album
        else -> "${t.artist} · ${t.album}"
    }
    ListItem(
        modifier = Modifier.clickable(onClick = onClick).padding(start = 24.dp),
        leadingContent = {
            if (active) Icon(Icons.Filled.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
            else if (grouping == Grouping.ALBUM && t.trackNo > 0)
                Text("%2d".format(t.trackNo), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp),
                    textAlign = TextAlign.End)
            else Icon(Icons.Filled.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        headlineContent = {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (active) FontWeight.SemiBold else null)
        },
        supportingContent = {
            Column {
                Text(info, maxLines = 1, overflow = TextOverflow.Ellipsis)
                FileNameLine(t)
            }
        },
        trailingContent = { Text(formatTime(t.durationMs), style = MaterialTheme.typography.labelMedium) }
    )
}

@Composable
private fun EpisodeRow(
    ep: Track,
    active: Boolean,
    conn: PlayerConnection,
    store: PositionStore,
    storeVersion: Int,
    onStoreChanged: () -> Unit,
) {
    val finished = remember(storeVersion, ep.id) { store.isFinished(ep.mediaId) }
    val savedPos = remember(storeVersion, ep.id) { store.position(ep.mediaId) }
    val pos = if (active) conn.positionMs else savedPos
    val status = when {
        finished -> "Gehört · ${formatTime(ep.durationMs)}"
        pos > 0 -> "${formatTime(pos)} von ${formatTime(ep.durationMs)} · noch ${formatRemaining(ep.durationMs - pos)}"
        else -> "Neu · ${formatTime(ep.durationMs)}"
    }
    ListItem(
        modifier = Modifier
            .clickable { if (active) conn.togglePlay() else conn.playPodcast(ep, store) }
            .padding(start = 24.dp),
        leadingContent = {
            Icon(
                if (active && conn.isPlaying) Icons.Filled.GraphicEq else Icons.Filled.PlayCircle, null,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        headlineContent = {
            Text(ep.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = when {
                    active -> MaterialTheme.colorScheme.primary
                    finished -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurface
                })
        },
        supportingContent = {
            Column {
                Text(status, style = MaterialTheme.typography.bodySmall)
                FileNameLine(ep)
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
                onStoreChanged()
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
            Image(
                painterResource(R.drawable.logo), null,
                Modifier.fillMaxWidth(0.75f).aspectRatio(1f).clip(RoundedCornerShape(28.dp)),
                contentScale = ContentScale.Crop
            )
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
