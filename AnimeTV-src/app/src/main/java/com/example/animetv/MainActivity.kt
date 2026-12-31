package com.example.animetv

import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem as PlayerMediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.TrackSelectionDialogBuilder
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

private val Bg = Color(0xFF080A10)
private val Panel = Color(0xFF171B27)
private val Purple = Color(0xFF9585FF)
private val Glass = Color(0xA61C2230)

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
    var showSettings by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var navExpanded by remember { mutableStateOf(false) }
    var atRightEdge by remember { mutableStateOf(false) }
    val navFocusRequester = remember { FocusRequester() }
    val emptyAddFocusRequester = remember { FocusRequester() }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(navExpanded) { if (navExpanded) runCatching { navFocusRequester.requestFocus() } }
    LaunchedEffect(addons.isEmpty(), busy, selected) {
        if (addons.isEmpty() && !busy && selected == null) {
            kotlinx.coroutines.delay(180)
            runCatching { emptyAddFocusRequester.requestFocus() }
        }
    }
    var showSources by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("أضف رابط إضافة Stremio لعرض الأفلام والمسلسلات") }
    var search by remember { mutableStateOf("") }
    var activeEpisode by remember { mutableStateOf<Episode?>(null) }
    var episodeCardBounds by remember { mutableStateOf(Rect.Zero) }
    val episodeReveal = remember { Animatable(1f) }
    var previewItem by remember { mutableStateOf<MediaItem?>(null) }
    var previewDetails by remember { mutableStateOf<MetaDetails?>(null) }
    var previewLoadJob by remember { mutableStateOf<Job?>(null) }
    val catalogListState = rememberLazyListState()
    val catalogItemsCache = remember { mutableStateMapOf<String, List<MediaItem>>() }
    val catalogErrors = remember { mutableStateMapOf<String, String>() }
    val catalogLoadStarted = remember { mutableStateMapOf<String, Boolean>() }
    val prefs = remember { activity.getSharedPreferences("anime_tv_ui", android.content.Context.MODE_PRIVATE) }
    var posterWidth by remember { mutableFloatStateOf(prefs.getFloat("poster_width", 145f)) }
    var posterGap by remember { mutableFloatStateOf(prefs.getFloat("poster_gap", 14f)) }

    val detailEntrance = remember { Animatable(1f) }
    LaunchedEffect(selected?.id) {
        if (selected != null) {
            detailEntrance.snapTo(0f)
            detailEntrance.animateTo(1f, animationSpec = tween(390, easing = FastOutSlowInEasing))
        } else {
            detailEntrance.snapTo(1f)
        }
    }

    fun refreshAddons() {
        scope.launch {
            busy = true
            val loaded = mutableListOf<Addon>()
            val failed = mutableListOf<String>()
            for (link in AddonStore.urls()) {
                runCatching { AddonRepository.install(link) }
                    .onSuccess { addon -> AddonStore.remember(addon); loaded += addon }
                    .onFailure { failed += (it.message ?: "خطأ غير معروف") }
            }
            addons = loaded
            catalogs = loaded.flatMap { it.catalogs }
                .distinctBy { "${it.addonId}|${it.type}|${it.id}" }
            message = when {
                loaded.isEmpty() -> "تعذر تحميل الإضافات؛ تحقق من اتصال الإنترنت وروابطها."
                failed.isNotEmpty() -> "تم تحميل ${loaded.size} إضافة، وتعذر تحميل ${failed.size}: ${failed.first()}"
                else -> "تم تحميل ${loaded.size} إضافة و${catalogs.size} كتالوج"
            }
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
                runCatching { AddonRepository.loadStreams(item) }.onSuccess { streams = it }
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
            episodeReveal.snapTo(0f)
            episodeReveal.animateTo(1f, animationSpec = tween(430, easing = FastOutSlowInEasing))
        }
        showSources = false
        scope.launch {
            kotlinx.coroutines.delay(520)
            busy = true
            runCatching { AddonRepository.loadStreams(item, episode.id) }
                .onSuccess { streams = it; showSources = true }
                .onFailure { message = it.message ?: "تعذر جلب مصادر الحلقة" }
            busy = false
        }
    }

    LaunchedEffect(Unit) { refreshAddons() }

    BackHandler(enabled = playingUrl == null) {
        when {
            playingUrl != null -> playingUrl = null
            showSources -> showSources = false
            activeEpisode != null -> { activeEpisode = null; streams = emptyList() }
            showAdd -> showAdd = false
            showSearch -> showSearch = false
            showSettings -> showSettings = false
            navExpanded -> navExpanded = false
            selected != null -> { selected = null; details = null; streams = emptyList(); activeEpisode = null }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Panel, primary = Purple)) {
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(Modifier.fillMaxSize().background(Bg).onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight && selected == null && atRightEdge && !navExpanded && !showAdd) {
                navExpanded = true
                true
            } else if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft && navExpanded) {
                navExpanded = false
                true
            } else false
        }) {
            if (playingUrl != null) {
                VideoScreen(activity, playingUrl!!) { playingUrl = null }
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (selected == null) {
                        
                    }
                    when {
                        showSearch -> {
                            Text("البحث", color = Color.White, fontSize = 30.sp)
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(value = search, onValueChange = { search = it }, singleLine = true,
                                label = { Text("ابحث عن فيلم أو مسلسل") }, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(12.dp))
                            Text("اكتب الاسم، ثم ارجع للكتالوجات لاختيار النتيجة.", color = Color.LightGray, fontSize = 13.sp)
                        }
                        showSettings -> {
                            Text("الإعدادات", color = Color.White, fontSize = 30.sp)
                            Spacer(Modifier.height(18.dp))
                            GlassCard(Modifier.fillMaxWidth().padding(18.dp)) {
                                Text("الإضافات", color = Color.White, fontSize = 21.sp)
                                Text("إدارة إضافات Stremio المثبتة وإضافة مصادر جديدة.", color = Color.LightGray, fontSize = 13.sp)
                                Spacer(Modifier.height(10.dp))
                                addons.forEach { addon ->
                                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(addon.name, color = Color.White, fontSize = 14.sp)
                                            Text(addon.manifestUrl, color = Color.Gray, fontSize = 10.sp, maxLines = 1)
                                        }
                                        TextButton(onClick = {
                                            AddonStore.remove(addon.manifestUrl)
                                            addons = AddonStore.all()
                                            catalogs = addons.flatMap { it.catalogs }
                                        }) { Text("حذف") }
                                    }
                                }
                                if (addons.isEmpty()) Text("ما فيه إضافات مثبتة", color = Color.Gray)
                                Spacer(Modifier.height(8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                                    Button(onClick = { showAdd = true }) { Text("إضافة مصدر") }
                                    OutlinedButton(onClick = { refreshAddons() }, enabled = !busy) { Text("تحديث الإضافات") }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            GlassCard(Modifier.fillMaxWidth().padding(18.dp)) {
                                Text("حجم البوسترات", color = Color.White, fontSize = 20.sp)
                                Text("تحكم بعرض البوستر والمسافة بين البوسترات.", color = Color.LightGray, fontSize = 13.sp)
                                Spacer(Modifier.height(12.dp))
                                Text("عرض البوستر: \${posterWidth.toInt()}", color = Color.White, fontSize = 13.sp)
                                Slider(value = posterWidth, onValueChange = { posterWidth = it; prefs.edit().putFloat("poster_width", it).apply() }, valueRange = 110f..210f)
                                Text("المسافة بين البوسترات: \${posterGap.toInt()}", color = Color.White, fontSize = 13.sp)
                                Slider(value = posterGap, onValueChange = { posterGap = it; prefs.edit().putFloat("poster_gap", it).apply() }, valueRange = 6f..30f)
                            }
                            Spacer(Modifier.height(14.dp))
                            GlassCard(Modifier.fillMaxWidth().padding(18.dp)) {
                                Text("تحديث التطبيق", color = Color.White, fontSize = 21.sp)
                                Text("الإصدار الحالي 0.8.0. افتح صفحة الإصدارات لتحميل أحدث APK عند توفره.", color = Color.LightGray, fontSize = 13.sp)
                                Spacer(Modifier.height(10.dp))
                                Button(onClick = {
                                    runCatching {
                                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/iftq11/AnimeTV/releases")))
                                    }.onFailure { message = "تعذر فتح صفحة التحديثات" }
                                }) { Text("التحقق من تحديث التطبيق") }
                            }
                        }
                        selected != null -> {
                            val item = selected!!
                            val meta = details?.item ?: item
                            Box(Modifier.fillMaxSize()) {
                                Box(Modifier.fillMaxSize().graphicsLayer {
                                    translationY = -size.height * (1f - detailEntrance.value)
                                }) {
                                    AnimatedContent(
                                        targetState = activeEpisode?.thumbnail ?: meta.background ?: meta.poster ?: item.poster,
                                        transitionSpec = {
                                            (fadeIn(animationSpec = tween(220)) + scaleIn(initialScale = 1.025f, animationSpec = tween(360, easing = FastOutSlowInEasing))) togetherWith
                                                (fadeOut(animationSpec = tween(180)))
                                        },
                                        label = "appleTvBackdrop"
                                    ) { backdrop ->
                                        AsyncImage(model = backdrop, contentDescription = null,
                                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    }
                                    if (activeEpisode != null && episodeReveal.value < .999f && episodeCardBounds.width > 0f) {
                                        AsyncImage(model = activeEpisode?.thumbnail, contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                                val p = episodeReveal.value
                                                val startW = (episodeCardBounds.width / size.width).coerceIn(.01f, 1f)
                                                val startH = (episodeCardBounds.height / size.height).coerceIn(.01f, 1f)
                                                scaleX = startW + (1f - startW) * p
                                                scaleY = startH + (1f - startH) * p
                                                translationX = episodeCardBounds.left * (1f - p)
                                                translationY = episodeCardBounds.top * (1f - p)
                                                transformOrigin = TransformOrigin(0f, 0f)
                                            })
                                    }
                                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                        listOf(Color.Black.copy(alpha = .12f), Color.Black.copy(alpha = .42f), Color.Black.copy(alpha = .88f), Bg))))
                                    Box(Modifier.align(androidx.compose.ui.AbsoluteAlignment.CenterRight).fillMaxHeight().width(720.dp)
                                        .background(Brush.horizontalGradient(listOf(
                                            Color.Transparent, Color.Black.copy(alpha = .34f),
                                            Color.Black.copy(alpha = .72f), Color.Black.copy(alpha = .90f)))))
                                }
                                Column(Modifier.align(androidx.compose.ui.AbsoluteAlignment.CenterRight).fillMaxWidth(.90f)
                                    .padding(horizontal = 34.dp, vertical = 28.dp),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.End) {
                                    Text(if (activeEpisode == null) "تفاصيل العمل" else "تفاصيل الحلقة",
                                        color = Color.White.copy(alpha = .72f), fontSize = 13.sp,
                                        textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(22.dp))
                                    Text(activeEpisode?.title ?: meta.name, color = Color.White,
                                        fontSize = 36.sp, lineHeight = 42.sp, maxLines = 2,
                                        textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(10.dp))
                                    Row(modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                                        details?.year?.let { MetaChip(it) }
                                        details?.runtime?.let { MetaChip(it) }
                                        details?.imdbRating?.let { MetaChip("★ IMDb $it") }
                                        activeEpisode?.season?.let { MetaChip("الموسم $it") }
                                    }
                                    Spacer(Modifier.height(14.dp))
                                    Text(activeEpisode?.let { "الحلقة ${it.number ?: ""} • ${it.released ?: ""}" }
                                        ?: (meta.description ?: "لا يوجد ملخص متاح حالياً"),
                                        color = Color(0xFFE7E7EE), fontSize = 15.sp, lineHeight = 23.sp,
                                        maxLines = 4, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                                    Spacer(Modifier.height(18.dp))
                                    if (item.type != "series" || activeEpisode != null) {
                                        Button(onClick = {
                                            if (activeEpisode == null) {
                                                scope.launch {
                                                    busy = true
                                                    runCatching { AddonRepository.loadStreams(item) }.onSuccess { streams = it; showSources = true }
                                                        .onFailure { message = it.message ?: "تعذر جلب المصادر" }
                                                    busy = false
                                                }
                                            } else showSources = true
                                        }, enabled = !busy, modifier = Modifier.width(190.dp).height(50.dp)) {
                                            Text(if (busy) "جارٍ التحميل…" else "▶  تشغيل")
                                        }
                                    } else {
                                        Text("الحلقات", color = Color.White, fontSize = 22.sp,
                                            textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                                    }
                                    if (item.type == "series" && activeEpisode == null) {
                                        Spacer(Modifier.height(16.dp))
                                        val episodes = details?.episodes.orEmpty()
                                        val seasons = episodes.mapNotNull { it.season }.distinct().sorted()
                                        var chosenSeason by remember(item.id) { mutableIntStateOf(seasons.firstOrNull() ?: 1) }
                                        if (seasons.isNotEmpty()) {
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                items(seasons) { season ->
                                                    GlassNavItem("الموسم $season", "▾") { chosenSeason = season }
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        val visibleEpisodes = if (seasons.isEmpty()) episodes else episodes.filter { (it.season ?: chosenSeason) == chosenSeason }
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp)) {
                                            items(visibleEpisodes, key = { it.id }) { ep ->
                                                val numberedEpisode = if (ep.number == null) ep.copy(number = visibleEpisodes.indexOf(ep) + 1) else ep
                                                EpisodeCard(numberedEpisode, false, onBoundsChanged = { episodeCardBounds = it }) { loadEpisode(numberedEpisode) }
                                            }
                                        }
                                    } else if (item.type == "series" && activeEpisode != null) {
                                        TextButton(onClick = { activeEpisode = null; streams = emptyList() }) {
                                            Text("العودة إلى جميع الحلقات", color = Color.White)
                                        }
                                    }
                                }
                                if (busy) Text("جارٍ التحميل…", color = Color.White,
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(18.dp))
                            }
                        }
                        else -> {
                            if (addons.isEmpty()) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    GlassCard(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(24.dp)) {
                                        Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("مرحبًا بك في Anime TV", color = Color.White, fontSize = 25.sp)
                                            Spacer(Modifier.height(12.dp))
                                            Text("ما فيه إضافات مثبتة حاليًا. لازم تضيف إضافة أول عشان تظهر لك الأفلام والمسلسلات والحلقات.", color = Color.LightGray, fontSize = 15.sp, lineHeight = 22.sp)
                                            Spacer(Modifier.height(20.dp))
                                            Button(
                                                onClick = { showAdd = true; navExpanded = false },
                                                modifier = Modifier.focusRequester(emptyAddFocusRequester).width(210.dp).height(52.dp)
                                            ) {
                                                Text("إضافة إضافة")
                                            }
                                        }
                                    }
                                }
                            } else {
                            Spacer(Modifier.height(6.dp))
                            if (previewItem != null) {
                                val preview = previewDetails?.item ?: previewItem!!
                                Box(Modifier.fillMaxWidth().height(252.dp).clip(RoundedCornerShape(26.dp))) {
                                    AsyncImage(model = preview.background ?: preview.poster, contentDescription = null,
                                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                                        listOf(Color.Transparent, Color(0x66080A10), Color(0xCC080A10), Color(0xFF080A10)))))
                                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Transparent, Color(0x99080A10)))))
                                    Row(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 22.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.widthIn(max = 470.dp).fillMaxWidth(.58f),
                                            horizontalAlignment = Alignment.End) {
                                            Text(preview.name, color = Color.White, fontSize = 29.sp,
                                                lineHeight = 34.sp, maxLines = 2, textAlign = TextAlign.End,
                                                modifier = Modifier.fillMaxWidth())
                                            Spacer(Modifier.height(10.dp))
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                                                previewDetails?.year?.let { MetaChip(it) }
                                                previewDetails?.runtime?.let { MetaChip(it) }
                                                previewDetails?.imdbRating?.let { MetaChip("★ $it") }
                                            }
                                            Spacer(Modifier.height(10.dp))
                                            Text(preview.description ?: "لا يوجد ملخص متاح حالياً", color = Color(0xFFE7E7EE),
                                                fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3,
                                                textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                                        }
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                            if (catalogs.isEmpty()) {
                                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                    Text("الإضافات المثبتة ما توفر كتالوجات للعرض.", color = Color.Gray, fontSize = 15.sp)
                                }
                            } else {
                                val rowFocusRequesters = remember(catalogs) { List(catalogs.size) { FocusRequester() } }
                                LazyColumn(state = catalogListState, modifier = Modifier.weight(1f).fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(22.dp)) {
                                    itemsIndexed(catalogs, key = { _, c -> "${c.addonId}:${c.type}:${c.id}" }) { rowIndex, catalog ->
                                        val catalogKey = "${catalog.addonId}:${catalog.type}:${catalog.id}"
                                        val rowItems = catalogItemsCache[catalogKey].orEmpty()
                                        val rowError = catalogErrors[catalogKey]
                                        LaunchedEffect(catalogKey) {
                                            if (!catalogItemsCache.containsKey(catalogKey) && catalogLoadStarted[catalogKey] != true) {
                                                catalogLoadStarted[catalogKey] = true
                                                scope.launch {
                                                    runCatching { AddonRepository.loadCatalog(catalog, 0) }
                                                        .onSuccess { catalogItemsCache[catalogKey] = it }
                                                        .onFailure {
                                                            catalogErrors[catalogKey] = it.message ?: "تعذر تحميل الكتالوج"
                                                            catalogLoadStarted.remove(catalogKey)
                                                        }
                                                }
                                            }
                                        }
                                        val filtered = rowItems.filter { search.isBlank() || it.name.contains(search, ignoreCase = true) }
                                        Column {
                                            Text(catalog.name, color = Color.White, fontSize = 19.sp, lineHeight = 24.sp,
                                                softWrap = true, overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
                                                modifier = Modifier.fillMaxWidth())
                                            Text(catalog.addonName, color = Color.Gray, fontSize = 11.sp, maxLines = 2,
                                                softWrap = true, overflow = androidx.compose.ui.text.style.TextOverflow.Visible)
                                            Spacer(Modifier.height(9.dp))
                                            if (filtered.isEmpty()) Text(rowError ?: "جارٍ تحميل هذا الكتالوج أو لا توجد عناصر فيه", color = Color.Gray)
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(posterGap.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                                                itemsIndexed(filtered, key = { _, item -> "${catalog.addonId}:${catalog.type}:${catalog.id}:${item.id}" }) { itemIndex, item ->
                                                    PosterCard(item, onFocusChange = { focused ->
                                                        if (focused) atRightEdge = itemIndex == 0
                                                        if (focused && previewItem?.id != item.id) {
                                                            previewItem = item
                                                            previewDetails = null
                                                            previewLoadJob?.cancel()
                                                            previewLoadJob = scope.launch {
                                                                delay(300)
                                                                val loaded = runCatching { AddonRepository.loadMeta(item) }.getOrNull()
                                                                if (previewItem?.id == item.id) previewDetails = loaded
                                                            }
                                                        }
                                                    }, posterWidth = posterWidth,
                                                        focusRequester = if (itemIndex == 0) rowFocusRequesters[rowIndex] else null,
                                                        onMoveVertical = { down ->
                                                            val target = rowIndex + if (down) 1 else -1
                                                            if (target in catalogs.indices) {
                                                                scope.launch {
                                                                    catalogListState.animateScrollToItem(target)
                                                                    delay(110)
                                                                    runCatching { rowFocusRequesters[target].requestFocus() }
                                                                }
                                                                true
                                                            } else false
                                                        }) { openItem(item) }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                    if (selected == null) {
                        Spacer(Modifier.height(4.dp))
                        Text(if (busy) "جارٍ الاتصال…" else "Stremio compatible", color = Color(0xFF777B8C), fontSize = 10.sp)
                    }
                }
            }
            if (selected == null && playingUrl == null) {
                AnimatedVisibility(visible = navExpanded, enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(), exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(), modifier = Modifier.align(Alignment.CenterEnd)) {
                    Column(Modifier.padding(end = 3.dp).clip(RoundedCornerShape(24.dp))
                        .background(Color(0xB31C2230)).border(1.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(24.dp))
                        .padding(5.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RailNavItem("الإعدادات", "⚙", Modifier.focusRequester(navFocusRequester)) { showSettings = true; showSearch = false; showAdd = false }
                        RailNavItem("البحث", "⌕") { showSearch = true; showSettings = false; showAdd = false }
                        RailNavItem("الإضافات", "◇") { showAdd = true; showSettings = false; showSearch = false }
                    }
                }
            }
            if (showSources) {
                androidx.compose.ui.window.Dialog(onDismissRequest = { showSources = false },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                    Column(Modifier.fillMaxWidth(.82f).heightIn(max = 560.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xAA34394B), Color(0x9940475B), Color(0xAA111722))))
                        .border(1.dp, Color.White.copy(alpha = .30f), RoundedCornerShape(28.dp))
                        .padding(22.dp)) {
                        Text("اختر مصدر التشغيل", color = Color.White, fontSize = 25.sp)
                        Text("${streams.size} مصدر متاح", color = Color.White.copy(alpha = .65f), fontSize = 13.sp)
                        Spacer(Modifier.height(16.dp))
                        if (streams.isEmpty()) {
                            Text("ما فيه مصادر متاحة حالياً", color = Color.LightGray)
                        } else {
                            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                itemsIndexed(streams) { index, stream ->
                                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                                        .background(Color.White.copy(alpha = .075f))
                                        .border(1.dp, Color.White.copy(alpha = .17f), RoundedCornerShape(18.dp))
                                        .clickable {
                                            when {
                                                stream.url != null -> { playingUrl = stream.url; showSources = false }
                                                stream.externalUrl != null -> {
                                                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(stream.externalUrl)))
                                                    showSources = false
                                                }
                                                else -> message = "هذا المصدر يعرض معلومات فقط ولا يحتوي رابط تشغيل مباشر يدعمه التطبيق."
                                            }
                                        }.padding(15.dp)) {
                                        Text(stream.name.ifBlank { "مصدر ${index + 1}" }, color = Color.White, fontSize = 16.sp)
                                        if (stream.title.isNotBlank()) Text(stream.title, color = Color.White.copy(alpha = .88f), fontSize = 13.sp)
                                        if (!stream.description.isNullOrBlank()) Text(stream.description, color = Color.White.copy(alpha = .68f),
                                            fontSize = 12.sp, lineHeight = 17.sp)
                                        if (stream.url == null && stream.externalUrl == null)
                                            Text("غير قابل للتشغيل مباشرة داخل التطبيق", color = Color(0xFFFFD28A), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        TextButton(onClick = { showSources = false }, modifier = Modifier.align(Alignment.End)) {
                            Text("إغلاق", color = Color.White)
                        }
                    }
                }
            }
            if (showAdd) {
                AlertDialog(onDismissRequest = { showAdd = false }, title = { Text("إضافة مصدر") },
                    text = {
                        Column {
                            Text("أدخل رابط Manifest للإضافة المتوافقة مع Stremio.")
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("https://…/manifest.json") }, singleLine = true)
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
                                runCatching { AddonRepository.install(url) }.onSuccess { addon ->
                                    AddonStore.save(addon); AddonStore.remember(addon)
                                    addons = AddonStore.all(); catalogs = addons.flatMap { it.catalogs }
                                    message = "تم تثبيت ${addon.name}"; url = ""; showAdd = false
                                }.onFailure { message = it.message ?: "تعذر تثبيت الإضافة" }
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
}

@Composable
private fun GlassNavItem(label: String, icon: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.shadow(if (focused) 18.dp else 8.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
             .background(if (focused) Brush.verticalGradient(listOf(Color(0xDDEAF0FF), Color(0xAA7C8BAF), Color(0x88343E58))) else Brush.verticalGradient(listOf(Color(0x994B5870), Color(0x77313B51), Color(0x66202736))))
            .border(if (focused) 2.dp else 1.dp, if (focused) Color.White.copy(alpha = .92f) else Color.White.copy(alpha = .24f), RoundedCornerShape(50))
            .clickable(onClick = onClick).focusable().onFocusChanged { focused = it.isFocused }
            .padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, color = Color.White, fontSize = 18.sp)
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, fontSize = 12.sp)
    }
}

@Composable
private fun RailNavItem(label: String, icon: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (focused) 150.dp else 48.dp, animationSpec = tween(260, easing = FastOutSlowInEasing), label = "railWidth")
    Row(modifier.width(width).height(50.dp)
        .clip(RoundedCornerShape(17.dp))
        .background(if (focused) Brush.horizontalGradient(listOf(Color(0x775F6A91), Color(0x553B4260))) else Brush.horizontalGradient(listOf(Color(0xCC30384B), Color(0xAA171D2A))))
        .border(if (focused) 2.dp else 1.dp, if (focused) Color(0xFFB9AEFF) else Color.White.copy(alpha = .22f), RoundedCornerShape(17.dp))
        .clickable(onClick = onClick).focusable().onFocusChanged { focused = it.isFocused }
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, color = Color.White, fontSize = 21.sp)
        if (focused) {
            Spacer(Modifier.width(10.dp))
            Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
private fun MetaChip(value: String) {
    Text(value, color = Color.White, fontSize = 12.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = .16f))
            .border(1.dp, Color.White.copy(alpha = .22f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp))
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.shadow(22.dp, RoundedCornerShape(22.dp))
        .clip(RoundedCornerShape(22.dp))
         .background(Brush.linearGradient(listOf(Color(0xCC69758F), Color(0xAA39465F), Color(0xBB1B2435), Color(0xCC101722))))
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = .72f), Color.White.copy(alpha = .18f), Color(0x779585FF), Color.White.copy(alpha = .34f))), RoundedCornerShape(22.dp))
        .padding(1.dp), content = content)
}

@Composable
private fun EpisodeCard(episode: Episode, selected: Boolean, onBoundsChanged: (Rect) -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val highlighted = focused || selected
    Column(Modifier.width(230.dp).onGloballyPositioned { coordinates ->
        val p = coordinates.positionInRoot()
        onBoundsChanged(Rect(p.x, p.y, p.x + coordinates.size.width, p.y + coordinates.size.height))
    }.onFocusChanged { focused = it.isFocused }
        .shadow(if (highlighted) 20.dp else 8.dp, RoundedCornerShape(18.dp))
        .clip(RoundedCornerShape(18.dp))
        .background(if (highlighted) Brush.verticalGradient(listOf(Color(0xAA777FA0), Color(0xAA343B59), Color(0xDD171D2B))) else Brush.verticalGradient(listOf(Color(0x883B455A), Color(0xAA171D2A))))
        .border(if (highlighted) 2.dp else 1.dp, if (highlighted) Color.White.copy(alpha = .82f) else Color.White.copy(alpha = .22f), RoundedCornerShape(18.dp))
        .clickable(onClick = onClick).focusable().padding(9.dp)) {
        Box(Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(11.dp)).background(Panel)) {
            AsyncImage(model = episode.thumbnail, contentDescription = episode.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .72f)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(episode.number?.let { "الحلقة $it" } ?: "حلقة", color = Color.White, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(episode.title, color = Color.White, fontSize = 14.sp, maxLines = 1)
        Text(listOfNotNull(episode.season?.let { "الموسم $it" }, episode.released).joinToString(" • "), color = Color.LightGray, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun PosterCard(item: MediaItem, onFocusChange: (Boolean) -> Unit, posterWidth: Float,
    focusRequester: FocusRequester? = null, onMoveVertical: (Boolean) -> Boolean = { false }, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.075f else 1f,
        animationSpec = tween(210, easing = FastOutSlowInEasing), label = "posterFocusScale")
    val focusModifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
    Column(Modifier.width(posterWidth.dp).then(focusModifier)
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .shadow(if (focused) 30.dp else 4.dp, RoundedCornerShape(18.dp))
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) onMoveVertical(true)
            else if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) onMoveVertical(false)
            else false
        }.onFocusChanged { focused = it.isFocused; onFocusChange(it.isFocused) }
        .clickable(onClick = onClick).focusable()) {
        Box(Modifier.fillMaxWidth().height((posterWidth * 1.41f).dp)
            .clip(RoundedCornerShape(17.dp)).background(Panel)
            .border(if (focused) 2.dp else 1.dp,
                if (focused) Color.White.copy(alpha = .96f) else Color.White.copy(alpha = .12f),
                RoundedCornerShape(17.dp))) {
            AsyncImage(model = item.poster, contentDescription = item.name,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (item.poster.isNullOrBlank()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(item.name, color = Color.White, maxLines = 3)
            }
            Box(Modifier.fillMaxWidth().height(74.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .32f)))))
            if (focused) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = .16f), Color.Transparent, Color.Black.copy(alpha = .12f)))))
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(item.name, color = if (focused) Color.White else Color(0xFFE2E5EE),
            maxLines = 2, fontSize = 14.sp, lineHeight = 18.sp,
            fontWeight = if (focused) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
            textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp))
    }
}
@Composable
private fun VideoScreen(activity: ComponentActivity, url: String, onExit: () -> Unit) {
    val decor = activity.window.decorView
    DisposableEffect(url) {
        val previous = decor.systemUiVisibility
        decor.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        onDispose { decor.systemUiVisibility = previous }
    }
    val trackSelector = remember(url) { DefaultTrackSelector(activity) }
    val player = remember(url) {
        ExoPlayer.Builder(activity).setTrackSelector(trackSelector).build().apply {
            setMediaItem(PlayerMediaItem.fromUri(Uri.parse(url)))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    var controlsVisible by remember { mutableStateOf(true) }
    BackHandler(enabled = true) {
        if (controlsVisible) controlsVisible = false else onExit()
    }
    val seekRequester = remember { FocusRequester() }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0L)
            duration = player.duration.takeIf { it > 0L } ?: 0L
            kotlinx.coroutines.delay(500)
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.DirectionRight -> { controlsVisible = true; false }
                    Key.Enter, Key.DirectionCenter, Key.Spacebar -> { player.playWhenReady = !player.isPlaying; controlsVisible = true; true }
                    Key.DirectionUp, Key.DirectionDown -> { controlsVisible = true; false }
                    else -> false
                }
            }
    ) {
        AndroidView(modifier = Modifier.fillMaxSize(),
            factory = { context -> PlayerView(context).also { view ->
                view.player = player
                view.useController = false
                view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                view.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                view.isFocusable = false
                view.isFocusableInTouchMode = false
            } },
            update = { it.player = player })
        if (controlsVisible) {
            LaunchedEffect(controlsVisible) { if (controlsVisible) runCatching { seekRequester.requestFocus() } }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp)
                    .clip(RoundedCornerShape(24.dp)).background(Brush.verticalGradient(listOf(Color(0xDD343B50), Color(0xCC1D2434), Color(0xBB111722))))
                    .border(1.dp, Color.White.copy(alpha = .30f), RoundedCornerShape(24.dp))
                    .shadow(24.dp, RoundedCornerShape(24.dp))
                    .padding(horizontal = 24.dp, vertical = 18.dp)
            ) {
                Slider(
                    value = if (duration > 0) position.toFloat().coerceIn(0f, duration.toFloat()) else 0f,
                    onValueChange = { position = it.toLong(); player.seekTo(position) },
                    valueRange = 0f..(duration.coerceAtLeast(1L).toFloat()),
                    modifier = Modifier.fillMaxWidth().focusRequester(seekRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionLeft -> { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)); true }
                                Key.DirectionRight -> { player.seekTo((player.currentPosition + 10_000L).coerceAtMost(duration.coerceAtLeast(1L))); true }
                                Key.Enter, Key.DirectionCenter -> { controlsVisible = true; true }
                                else -> false
                            }
                        }
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Button(onClick = { player.playWhenReady = !player.isPlaying; controlsVisible = true }) {
                        Text(if (player.isPlaying) "إيقاف مؤقت" else "تشغيل")
                    }
                    TextButton(onClick = {
                        TrackSelectionDialogBuilder(activity, "مسار الصوت", player, C.TRACK_TYPE_AUDIO).build().show()
                    }) { Text("الصوت", color = Color.White) }
                    TextButton(onClick = {
                        TrackSelectionDialogBuilder(activity, "الترجمة", player, C.TRACK_TYPE_TEXT).build().show()
                    }) { Text("الترجمة", color = Color.White) }
                    Spacer(Modifier.weight(1f))
                    Text("${formatTime(position)} / ${formatTime(duration)}", color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val total = ms / 1000L
    return "%02d:%02d".format(total / 60L, total % 60L)
}
