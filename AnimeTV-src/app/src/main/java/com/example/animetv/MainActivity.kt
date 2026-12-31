package com.example.animetv

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private val Bg = Color(0xFF080A10)
private val Panel = Color(0xFF171B27)
private val Purple = Color(0xFF9585FF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AddonStore.init(applicationContext)
        setContent { AnimeTvApp(this) }
    }
}

@Composable
private fun AnimeTvApp(activity: ComponentActivity) {
    val scope = rememberCoroutineScope()
    var addons by remember { mutableStateOf(emptyList<Addon>()) }
    var catalogs by remember { mutableStateOf(emptyList<Catalog>()) }
    var selected by remember { mutableStateOf<MediaItem?>(null) }
    var details by remember { mutableStateOf<MetaDetails?>(null) }
    var streams by remember { mutableStateOf(emptyList<StreamItem>()) }
    var playingUrl by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("أضف رابط إضافة Stremio لعرض الأفلام والمسلسلات") }
    var search by remember { mutableStateOf("") }
    var activeEpisode by remember { mutableStateOf<Episode?>(null) }

    fun refreshAddons() {
        scope.launch {
            busy = true
            val loaded = AddonStore.urls().mapNotNull { link ->
                runCatching { AddonRepository.install(link) }.getOrNull()
            }
            loaded.forEach(AddonStore::remember)
            addons = loaded
            catalogs = loaded.flatMap { it.catalogs }
            message = if (loaded.isEmpty()) "لا توجد إضافات مثبتة — أضف Manifest URL من إدارة الإضافات" else "تم تحميل ${loaded.size} إضافة"
            busy = false
        }
    }

    fun openItem(item: MediaItem) {
        selected = item
        details = null
        streams = emptyList()
        activeEpisode = null
        scope.launch {
            busy = true
            runCatching { AddonRepository.loadMeta(item) }
                .onSuccess { details = it; selected = it.item }
                .onFailure { message = it.message ?: "تعذر تحميل تفاصيل العمل" }
            if (item.type != "series") {
                runCatching { AddonRepository.loadStreams(item) }
                    .onSuccess { streams = it }
                    .onFailure { message = it.message ?: "تعذر جلب المصادر" }
            }
            busy = false
        }
    }

    fun loadEpisode(episode: Episode) {
        val item = selected ?: return
        activeEpisode = episode
        streams = emptyList()
        scope.launch {
            busy = true
            runCatching { AddonRepository.loadStreams(item, episode.id) }
                .onSuccess { streams = it }
                .onFailure { message = it.message ?: "تعذر جلب مصادر الحلقة" }
            busy = false
        }
    }

    LaunchedEffect(Unit) { refreshAddons() }

    MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Panel, primary = Purple)) {
        Box(Modifier.fillMaxSize().background(Bg)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 42.dp, vertical = 22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ANIME", color = Color.White, fontSize = 28.sp)
                    Text(" TV", color = Purple, fontSize = 28.sp)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { showAdd = true }) { Text("إدارة الإضافات") }
                    TextButton(onClick = { refreshAddons() }) { Text("تحديث") }
                }
                Spacer(Modifier.height(20.dp))
                when {
                    playingUrl != null -> VideoScreen(activity, playingUrl!!) { playingUrl = null }
                    selected != null -> {
                        TextButton(onClick = { selected = null; details = null; streams = emptyList(); activeEpisode = null }) { Text("← رجوع") }
                        val item = selected!!
                        Row(Modifier.fillMaxWidth().height(220.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            AsyncImage(model = details?.item?.poster ?: item.poster, contentDescription = item.name,
                                modifier = Modifier.width(145.dp).fillMaxHeight().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                                Text(details?.item?.name ?: item.name, color = Color.White, fontSize = 28.sp)
                                Spacer(Modifier.height(8.dp))
                                Text(details?.item?.description ?: item.description ?: "لا يوجد وصف متاح",
                                    color = Color.LightGray, maxLines = 5)
                                if (busy) Text("جارٍ تحميل التفاصيل…", color = Purple)
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        if (item.type == "series") {
                            Text("الحلقات", color = Color.White, fontSize = 21.sp)
                            val episodes = details?.episodes.orEmpty()
                            if (episodes.isEmpty()) Text("لم ترجع الإضافة قائمة الحلقات لهذا المسلسل", color = Color.Gray)
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(episodes) { ep ->
                                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .background(if (activeEpisode?.id == ep.id) Color(0xFF29243F) else Panel)
                                        .clickable { loadEpisode(ep) }.focusable().padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        AsyncImage(model = ep.thumbnail, contentDescription = null,
                                            modifier = Modifier.size(76.dp, 48.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                                        Spacer(Modifier.width(14.dp))
                                        Column {
                                            Text(ep.title, color = Color.White)
                                            Text(listOfNotNull(ep.season?.let { "الموسم $it" }, ep.number?.let { "الحلقة $it" }, ep.released).joinToString(" • "),
                                                color = Color.Gray, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        } else {
                            Text("مصادر المشاهدة", color = Color.White, fontSize = 21.sp)
                        }
                        if (streams.isNotEmpty()) {
                            Text(if (activeEpisode != null) "مصادر الحلقة: ${activeEpisode!!.title}" else "المصادر المتاحة",
                                color = Purple, fontSize = 15.sp)
                            LazyColumn(Modifier.weight(if (item.type == "series") 0.7f else 1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                items(streams) { stream ->
                                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(Panel)
                                        .clickable {
                                            if (stream.url != null) playingUrl = stream.url
                                            else message = "هذا المصدر يحتاج فتحاً خارجياً: ${stream.externalUrl ?: "لا يوجد رابط"}"
                                        }.focusable().padding(13.dp)) {
                                        Column {
                                            Text(stream.name, color = Color.White)
                                            Text(stream.title, color = Color.LightGray, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        } else if (!busy && item.type != "series") {
                            Text("ما فيه مصادر متاحة حالياً من الإضافات المثبتة", color = Color.Gray)
                        }
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("اكتشف المحتوى", color = Color.White, fontSize = 30.sp)
                                Text(message, color = Color.LightGray, fontSize = 13.sp)
                            }
                            OutlinedTextField(value = search, onValueChange = { search = it }, singleLine = true,
                                label = { Text("بحث في الكتالوجات") }, modifier = Modifier.width(260.dp))
                        }
                        Spacer(Modifier.height(20.dp))
                        if (catalogs.isEmpty()) {
                            Text("لا توجد كتالوجات بعد. أضف إضافة متوافقة مع Stremio.", color = Color.Gray)
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(22.dp)) {
                                items(catalogs) { catalog ->
                                    var rowItems by remember(catalog) { mutableStateOf<List<MediaItem>>(emptyList()) }
                                    var rowError by remember(catalog) { mutableStateOf<String?>(null) }
                                    LaunchedEffect(catalog) {
                                        runCatching { AddonRepository.loadCatalog(catalog) }
                                            .onSuccess { rowItems = it }
                                            .onFailure { rowError = it.message }
                                    }
                                    val filtered = rowItems.filter { search.isBlank() || it.name.contains(search, ignoreCase = true) }
                                    Column {
                                        Text(catalog.name, color = Color.White, fontSize = 20.sp)
                                        Text(catalog.addonName, color = Color.Gray, fontSize = 11.sp)
                                        Spacer(Modifier.height(10.dp))
                                        if (filtered.isEmpty()) Text(rowError ?: if (busy) "جارٍ التحميل…" else "لا توجد عناصر في هذا الكتالوج", color = Color.Gray)
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                                            items(filtered) { item ->
                                                Column(Modifier.width(142.dp).clickable { openItem(item) }.focusable()) {
                                                    Box(Modifier.size(142.dp, 205.dp).clip(RoundedCornerShape(10.dp)).background(Panel)) {
                                                        AsyncImage(model = item.poster, contentDescription = item.name,
                                                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                                        if (item.poster.isNullOrBlank()) {
                                                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                                Text(item.name, color = Color.White, maxLines = 3)
                                                            }
                                                        }
                                                    }
                                                    Spacer(Modifier.height(6.dp))
                                                    Text(item.name, color = Color.White, maxLines = 2, fontSize = 13.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(if (busy) "جارٍ الاتصال…" else "ANIME TV  •  Stremio compatible",
                    color = Color(0xFF777B8C), fontSize = 10.sp)
            }
            if (showAdd) {
                AlertDialog(onDismissRequest = { showAdd = false },
                    title = { Text("إضافة مصدر") },
                    text = {
                        Column {
                            Text("أدخل رابط Manifest للإضافة المتوافقة مع Stremio.")
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(value = url, onValueChange = { url = it },
                                label = { Text("https://…/manifest.json") }, singleLine = true)
                            Spacer(Modifier.height(8.dp))
                            addons.forEach { addon ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(addon.name, modifier = Modifier.weight(1f), fontSize = 12.sp)
                                    TextButton(onClick = {
                                        AddonStore.remove(addon.manifestUrl)
                                        addons = AddonStore.all()
                                        catalogs = addons.flatMap { it.catalogs }
                                    }) { Text("حذف") }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = !busy && url.isNotBlank(), onClick = {
                            scope.launch {
                                busy = true
                                runCatching { AddonRepository.install(url) }
                                    .onSuccess { addon ->
                                        AddonStore.save(addon); AddonStore.remember(addon)
                                        addons = AddonStore.all(); catalogs = addons.flatMap { it.catalogs }
                                        message = "تم تثبيت ${addon.name}"; url = ""; showAdd = false
                                    }
                                    .onFailure { message = it.message ?: "تعذر تثبيت الإضافة" }
                                busy = false
                            }
                        }) { Text("تحقق وثبّت") }
                    },
                    dismissButton = { TextButton(onClick = { showAdd = false }) { Text("إلغاء") } }
                )
            }
        }
    }
}

@Composable
private fun VideoScreen(activity: ComponentActivity, url: String, onBack: () -> Unit) {
    val player = remember(url) {
        ExoPlayer.Builder(activity).build().apply {
            setMediaItem(PlayerMediaItem.fromUri(Uri.parse(url)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        TextButton(onClick = onBack) { Text("← رجوع") }
        AndroidView(modifier = Modifier.fillMaxSize(),
            factory = { context -> PlayerView(context).also { view -> view.player = player; view.useController = true } },
            update = { it.player = player })
    }
}
