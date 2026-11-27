// SPDX-License-Identifier: GPL-3.0-or-later
// Android port of Catgirl Downloader (Qt) by Nyarch Linux.
package xyz.chararom.catgirldownloadergo

import android.graphics.drawable.Animatable
import android.widget.ImageView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val SOURCES = listOf("catgirl" to "Catgirl", "waifu" to "Waifu", "danbooru" to "Danbooru", "kitsune" to "Kitsune", "yandere" to "Yande.re")
private val NSFW_MODES = listOf("Show everything", "Only NSFW", "Block NSFW")

private val SaveIcon: ImageVector = ImageVector.Builder("Save", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = androidx.compose.ui.graphics.SolidColor(Color.Black)) {
        moveTo(17f, 3f); horizontalLineTo(5f); curveTo(3.89f, 3f, 3f, 3.9f, 3f, 5f); verticalLineTo(19f)
        curveTo(3f, 20.1f, 3.89f, 21f, 5f, 21f); horizontalLineTo(19f); curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f)
        verticalLineTo(7f); close()
        moveTo(12f, 19f); curveTo(10.34f, 19f, 9f, 17.66f, 9f, 16f); reflectiveCurveTo(10.34f, 13f, 12f, 13f)
        reflectiveCurveTo(15f, 14.34f, 15f, 16f); reflectiveCurveTo(13.66f, 19f, 12f, 19f); close()
        moveTo(15f, 9f); horizontalLineTo(5f); verticalLineTo(5f); horizontalLineTo(15f); close()
    }
}.build()

class MainActivity : LockingActivity() {
    private var realAppVisible by mutableStateOf(false)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        realAppVisible = false
    }
    override fun onStop() {
        if (!isChangingConfigurations && (!lockEnabled || unlocked)) realAppVisible = false
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        updateDisguiseTask()
        val fixture = BuildConfig.DEBUG && intent.getBooleanExtra("fixture", false)
        val screen = if (BuildConfig.DEBUG) intent.getStringExtra("screen") else null
        setContent { AppTheme {
            val disguise = DisguiseStore(this).kind()
            androidx.activity.compose.BackHandler(realAppVisible && disguise != Disguise.NONE) { realAppVisible = false }
            if (disguise != Disguise.NONE && !realAppVisible) {
                DecoyScreen(disguise, DisguiseStore(this).secret()) { realAppVisible = true }
            } else if (lockEnabled && !unlocked) {
                LaunchedEffect(Unit) { authenticate() }
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Lock, contentDescription = null)
                        Text("Catgirl Downloader is locked", style = MaterialTheme.typography.titleLarge)
                        if (lockMessage.isNotEmpty()) Text(lockMessage)
                        Button(onClick = { authenticate() }, enabled = lockAvailable) { Text("Unlock") }
                        if (!lockAvailable) Text("Set a device PIN, pattern or password in Android Settings first.")
                    }
                }
            } else CatgirlApp(fixture, screen, this, onQuit = { finish() })
        } }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = Color(0xFFFFB2BC), onPrimary = Color(0xFF561D28), primaryContainer = Color(0xFF72333E),
            secondary = Color(0xFFE5BDC2), tertiary = Color(0xFFEBBF90), background = Color(0xFF1A1112), surface = Color(0xFF1A1112))
        else -> lightColorScheme(primary = Color(0xFF8E4955), onPrimary = Color.White, primaryContainer = Color(0xFFFFD9DD),
            secondary = Color(0xFF76565A), tertiary = Color(0xFF7A5832), background = Color(0xFFFFF8F7), surface = Color(0xFFFFF8F7))
    }
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), content = content)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CatgirlApp(fixture: Boolean, screen: String?, appLock: LockingActivity, onQuit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { SettingsStore(ctx) }
    val repo = remember { ImageRepository() }
    var prefs by remember { mutableStateOf(store.read()) }
    var picture by remember { mutableStateOf<Picture?>(null) }

    var fillImage by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }

    var menuOpen by remember { mutableStateOf(screen == "menu") }
    var categoryOpen by remember { mutableStateOf(screen == "category") }
    var settingsOpen by remember { mutableStateOf(screen == "settings") }
    var sourceDialogOpen by remember { mutableStateOf(false) }
    var conflictOpen by remember { mutableStateOf(false) }
    var wallpaperFallback by remember { mutableStateOf<Picture?>(null) }
    var wallpaperBusy by remember { mutableStateOf(false) }
    var artOpen by remember { mutableStateOf(false) }
    var aboutOpen by remember { mutableStateOf(false) }

    val hasImage = picture != null

    fun reload() {
        if (fixture) {
            picture = runCatching {
                val bytes = ctx.assets.open("fixture.png").use { it.readBytes() }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Fixture missing")
                Picture(bytes, bitmap, "fixture.png", "image/png", "Original safe test fixture", "", prefs.source)
            }.getOrNull()
            return
        }
        loadJob?.cancel()
        val currentGeneration = ++generation
        val requestPrefs = prefs
        loadJob = scope.launch {
            loading = true
            try {
                val loaded = repo.load(requestPrefs)
                if (currentGeneration == generation) picture = loaded
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                picture = null
                snackbar.showSnackbar(friendly(e))
            } finally {
                if (currentGeneration == generation) loading = false
            }
        }
    }

    fun update(p: Preferences, clear: Boolean) {
        if (runCatching { Policy.conflicts(p) }.getOrDefault(false)) {
            prefs = store.write(prefs.copy(auto = false)); conflictOpen = true; return
        }
        try { prefs = store.write(p) }
        catch (e: Exception) { scope.launch { snackbar.showSnackbar(friendly(e)) }; return }
        if (clear && !fixture) {
            loadJob?.cancel(); loading = false; picture = null
            reload()
        }
    }

    LaunchedEffect(Unit) { reload() }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(prefs.auto, prefs.interval, fixture) {
        if (!prefs.auto || fixture) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(prefs.interval.coerceIn(1, 3600) * 1000L)
                if (!loading) reload()
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
              Column(Modifier.statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(onClick = { reload() }, enabled = !loading, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                    if (loading && hasImage) LoadingIndicator(Modifier.size(32.dp))
                    IconButton(onClick = { fillImage = !fillImage }) {
                        Icon(if (fillImage) Icons.Filled.FitScreen else Icons.Filled.Crop, contentDescription = if (fillImage) "Fit image" else "Fill image")
                    }
                    Spacer(Modifier.weight(1f))
                    Text("Auto", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                    Spacer(Modifier.width(6.dp))
                    Switch(checked = prefs.auto, onCheckedChange = { update(prefs.copy(auto = it), false) })
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                    Spacer(Modifier.weight(1f))
                    ExposedDropdownMenuBox(expanded = categoryOpen, onExpandedChange = { categoryOpen = it },
                        modifier = Modifier.width(160.dp)) {
                        OutlinedTextField(
                            value = SOURCES.firstOrNull { it.first == prefs.source }?.second ?: "Catgirl",
                            onValueChange = {}, readOnly = true, singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryOpen) },
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = categoryOpen, onDismissRequest = { categoryOpen = false }) {
                            SOURCES.forEach { (key, label) ->
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    categoryOpen = false
                                    if (key != prefs.source) update(prefs.copy(source = key), true)
                                }, contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding)
                            }
                        }
                    }
                    if (prefs.source == "danbooru") {
                        IconButton(onClick = { sourceDialogOpen = true }, shapes = IconButtonDefaults.shapes()) {
                            Icon(Icons.Filled.Settings, contentDescription = "Source settings")
                        }
                    }
                    IconButton(enabled = picture != null && !loading, shapes = IconButtonDefaults.shapes(), onClick = {
                        val p = picture ?: return@IconButton
                        scope.launch {
                            try { withContext(Dispatchers.IO) { savePicture(ctx, p) }; snackbar.showSnackbar("Saved " + p.filename) }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { snackbar.showSnackbar("Couldn't save the image") }
                        }
                    }) { Icon(SaveIcon, contentDescription = "Save image") }
                    Box {
                        IconButton(onClick = { menuOpen = true }, shapes = IconButtonDefaults.shapes()) {
                            Icon(Icons.Filled.Menu, contentDescription = "Menu")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text("Set as wallpaper") },
                                enabled = picture?.let { wallpaperEligible(it.mime) } == true && !wallpaperBusy && !loading,
                                leadingIcon = { Icon(Icons.Filled.Wallpaper, null) },
                                onClick = {
                                    menuOpen = false
                                    val selected = picture ?: return@DropdownMenuItem
                                    scope.launch {
                                        wallpaperBusy = true
                                        try {
                                            val intent = nativeWallpaperIntent(ctx, selected)
                                            try { ctx.startActivity(intent) }
                                            catch (_: android.content.ActivityNotFoundException) { wallpaperFallback = selected }
                                            catch (_: IllegalArgumentException) { wallpaperFallback = selected }
                                            catch (_: SecurityException) { wallpaperFallback = selected }
                                        } catch (e: CancellationException) { throw e }
                                        catch (_: IllegalArgumentException) { wallpaperFallback = selected }
                                        catch (e: Exception) { snackbar.showSnackbar("Couldn't prepare wallpaper. " + friendly(e)) }
                                        finally { wallpaperBusy = false }
                                    }
                                })
                            DropdownMenuItem(text = { Text("About Art") }, enabled = hasImage,
                                leadingIcon = { Icon(Icons.Filled.Face, null) },
                                onClick = { menuOpen = false; artOpen = true })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Settings") }, leadingIcon = { Icon(Icons.Filled.Settings, null) },
                                onClick = { menuOpen = false; settingsOpen = true })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("About Catgirl Downloader") }, leadingIcon = { Icon(Icons.Outlined.Info, null) },
                                onClick = { menuOpen = false; aboutOpen = true })
                            DropdownMenuItem(text = { Text("Quit") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.ExitToApp, null) },
                                onClick = { menuOpen = false; onQuit() })
                        }
                    }
                }
              }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).padding(16.dp), contentAlignment = Alignment.Center) {
            val bmp = picture?.bitmap?.asImageBitmap()
            when {
                picture?.mime?.startsWith("video/") == true -> VideoContent(picture!!, fillImage) { message -> scope.launch { snackbar.showSnackbar(message) } }
                bmp != null -> ZoomableImage(picture!!, fillImage)
                loading -> LoadingIndicator(Modifier.size(64.dp))
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No image loaded", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Text("Tap the refresh button to load an image", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    wallpaperFallback?.let { selected ->
        AlertDialog(onDismissRequest = { if (!wallpaperBusy) wallpaperFallback = null },
            title = { Text("Set wallpaper") },
            text = {
                Column {
                    Text("The system wallpaper preview is unavailable. Choose where to apply this image.")
                    listOf("Home", "Lock screen", "Both").forEach { target ->
                        TextButton(enabled = !wallpaperBusy, onClick = {
                            scope.launch {
                                wallpaperBusy = true
                                try { applyWallpaper(ctx, selected, target); wallpaperFallback = null; snackbar.showSnackbar("Wallpaper set") }
                                catch (e: CancellationException) { throw e }
                                catch (e: Exception) { snackbar.showSnackbar("Couldn't set wallpaper. " + friendly(e)) }
                                finally { wallpaperBusy = false }
                            }
                        }) { Text(target) }
                    }
                }
            }, confirmButton = { TextButton(enabled = !wallpaperBusy, onClick = { wallpaperFallback = null }) { Text("Cancel") } })
    }
    if (conflictOpen) AlertDialog(onDismissRequest = { conflictOpen = false }, title = { Text("Tag conflict") }, text = { Text("A search tag is also blacklisted. Change one before saving. Auto reload has been disabled.") }, confirmButton = { TextButton(onClick = { conflictOpen = false }) { Text("OK") } })
    if (settingsOpen) SettingsDialog(prefs, appLock, onDismiss = { settingsOpen = false }) { p, clear -> update(p, clear) }
    if (sourceDialogOpen) DanbooruDialog(prefs.tags, prefs.mode, repo, onError = { message -> scope.launch { snackbar.showSnackbar(message) } }, onDismiss = { sourceDialogOpen = false }) { update(prefs.copy(tags = it), true) }
    if (artOpen) ArtDialog(picture?.artist, picture?.link, onDismiss = { artOpen = false })
    if (aboutOpen) AboutDialog(onDismiss = { aboutOpen = false })
}

private fun friendly(e: Exception): String = when (e) {
    is java.net.UnknownHostException, is java.net.ConnectException -> "No connection. Check your network and try again."
    is java.net.SocketTimeoutException -> "The image source took too long to respond."
    else -> e.message?.takeIf { it.length <= 300 } ?: "Couldn't load an image. Try again."
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsDialog(prefs: Preferences, appLock: LockingActivity, onDismiss: () -> Unit, onChange: (Preferences, Boolean) -> Unit) {
    var modeOpen by remember { mutableStateOf(false) }
    var blacklist by remember { mutableStateOf(prefs.blacklist) }
    var intervalText by remember { mutableStateOf(prefs.interval.toString()) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Settings") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Privacy", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                DisguiseSettings(appLock as MainActivity)
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("App lock", modifier = Modifier.weight(1f))
                    Switch(checked = appLock.lockEnabled, enabled = appLock.lockAvailable,
                        onCheckedChange = { appLock.changeLockEnabled(it) })
                }
                if (!appLock.lockAvailable) Text("Set a device PIN, pattern or password in Android Settings to use app lock.")
                if (appLock.lockMessage.isNotEmpty()) Text(appLock.lockMessage)
                if (appLock.lockEnabled) {
                    Text("Lock after returning from background")
                    Row {
                        listOf(0L to "Immediately", 30_000L to "30s", 300_000L to "5min").forEach { (timeout, label) ->
                            FilterChip(selected = appLock.lockTimeout == timeout, onClick = { appLock.changeLockTimeout(timeout) }, label = { Text(label) })
                        }
                    }
                }
                Text("Images", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                HorizontalDivider()
                ExposedDropdownMenuBox(expanded = modeOpen, onExpandedChange = { modeOpen = it }) {
                    OutlinedTextField(value = prefs.mode, onValueChange = {}, readOnly = true, singleLine = true,
                        label = { Text("NSFW Mode") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = modeOpen) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth())
                    ExposedDropdownMenu(expanded = modeOpen, onDismissRequest = { modeOpen = false }) {
                        NSFW_MODES.forEach { m ->
                            DropdownMenuItem(text = { Text(m) }, onClick = {
                                modeOpen = false
                                if (m != prefs.mode) onChange(prefs.copy(mode = m), true)
                            })
                        }
                    }
                }
                OutlinedTextField(value = intervalText, singleLine = true,
                    label = { Text("Auto reload interval (seconds)") },
                    supportingText = { Text("1 to 3600") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = intervalText.toIntOrNull()?.let { it !in 1..3600 } ?: true,
                    onValueChange = { t ->
                        intervalText = t.filter { it.isDigit() }.take(4)
                        intervalText.toIntOrNull()?.takeIf { it in 1..3600 }?.let { onChange(prefs.copy(interval = it), false) }
                    }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = blacklist, onValueChange = { blacklist = it },
                    label = { Text("Blacklisted tags") }, supportingText = { Text("Space-separated tags. Tagless sources cannot enforce a blacklist.") },
                    isError = runCatching { Policy.blacklistTags(blacklist) }.isFailure, modifier = Modifier.fillMaxWidth())
                TextButton(enabled = runCatching { Policy.blacklistTags(blacklist) }.isSuccess,
                    onClick = { onChange(prefs.copy(blacklist = blacklist), true) }) { Text("Apply blacklist") }
                if (prefs.source == "danbooru") Text(
                    "Source-specific settings are available via the gear icon next to the source selector in the toolbar.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        })
}

@Composable
private fun DanbooruDialog(tags: String, mode: String, repo: ImageRepository, onError: (String) -> Unit, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(tags) }
    val validation = runCatching { Policy.parseTags(text) }
    val warning = validation.getOrNull()?.let { Policy.danbooruTagLimitWarning(it, mode) }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    val word = text.substringAfterLast(' ').removePrefix("-").lowercase()
    LaunchedEffect(text) {
        suggestions = emptyList()
        if (!word.matches(Regex("[a-z0-9_]{1,80}")) || Policy.forbidden(word)) return@LaunchedEffect
        delay(300)
        try { suggestions = repo.suggestions(word) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { onError(friendly(e)) }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Danbooru Settings") },
        confirmButton = { TextButton(enabled = validation.isSuccess, onClick = { if (text.trim() != tags) onSave(text.trim()); onDismiss() }) { Text("Close") } },
        text = {
            Column {
            OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Tags") },
                placeholder = { Text("chara_(undertale)") },
                isError = validation.isFailure,
                supportingText = { Text(
                    validation.exceptionOrNull()?.message ?: warning
                        ?: "Space-separated tags; order:, score:, user: and fav: are allowed.",
                    color = if (validation.isFailure || warning != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                ) }, modifier = Modifier.fillMaxWidth())
            suggestions.forEach { suggestion ->
                TextButton(onClick = {
                    val prefix = text.substringBeforeLast(' ', "")
                    text = (if (prefix.isEmpty()) "" else "$prefix ") + (if (text.substringAfterLast(' ').startsWith("-")) "-" else "") + suggestion + " "
                    suggestions = emptyList()
                }) { Text(suggestion) }
            }
            }
        })
}

@Composable
private fun ArtDialog(artist: String?, link: String?, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val safe = link?.takeIf { Policy.safeLink(it) }
    AlertDialog(onDismissRequest = onDismiss, icon = { Icon(Icons.Filled.Face, null) },
        title = { Text("Art Information") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Artist", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(artist?.ifBlank { null } ?: "Unknown", style = MaterialTheme.typography.bodyLarge)
                Text("Source", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (safe != null) Text(safe, color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline,
                    modifier = Modifier.heightIn(min = 48.dp).clickable {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)).addCategory(Intent.CATEGORY_BROWSABLE)) }
                    })
                else Text(link?.ifBlank { null } ?: "Unknown", style = MaterialTheme.typography.bodyLarge)
            }
        })
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("About Catgirl Downloader", textAlign = TextAlign.Center) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Catgirl Downloader", style = MaterialTheme.typography.headlineSmall)
                Text("Version 0.1.0", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Browse and save anime-style images from multiple sources including nekos.moe, waifu.im, Danbooru, and nekos.best.",
                    textAlign = TextAlign.Center)
                Text("Android port of Catgirl Downloader by Nyarch Linux. Licensed under GPL-3.0-or-later.",
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("\u00A9 2026 Nyarch Linux", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
            }
        })
}

@Composable
private fun ZoomableImage(picture: Picture, fill: Boolean) {
    val bitmap = picture.bitmap!!.asImageBitmap()
    var zoom by remember(picture, fill) { mutableFloatStateOf(1f) }
    var pan by remember(bitmap, fill) { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        val imageModifier = Modifier.fillMaxSize()
                .pointerInput(bitmap, fill) { detectTapGestures(onDoubleTap = { zoom = 1f; pan = Offset.Zero }) }
                .pointerInput(bitmap, fill) {
                    detectTransformGestures { _, drag, scale, _ ->
                        zoom = (zoom * scale).coerceIn(1f, 8f)
                        val maxX = size.width * (zoom - 1f) / 2f
                        val maxY = size.height * (zoom - 1f) / 2f
                        pan = Offset((pan.x + drag.x).coerceIn(-maxX, maxX), (pan.y + drag.y).coerceIn(-maxY, maxY))
                    }
                }
                .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y }
        if (picture.drawable != null) {
            val drawable = picture.drawable
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            DisposableEffect(drawable, lifecycle) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_START) (drawable as? Animatable)?.start()
                    if (event == Lifecycle.Event.ON_STOP) (drawable as? Animatable)?.stop()
                }
                lifecycle.addObserver(observer)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) (drawable as? Animatable)?.start()
                onDispose { lifecycle.removeObserver(observer); (drawable as? Animatable)?.stop() }
            }
            AndroidView(factory = { ImageView(it) }, modifier = imageModifier, update = {
                it.scaleType = if (fill) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                it.contentDescription = "Downloaded animated image"
                it.setImageDrawable(drawable)
            })
        } else Image(bitmap, contentDescription = "Downloaded image. Pinch to zoom, drag to pan, double tap to reset.",
            contentScale = if (fill) ContentScale.Crop else ContentScale.Fit, modifier = imageModifier)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun VideoContent(picture: Picture, fill: Boolean, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val errorCallback by rememberUpdatedState(onError)
    val player = remember(picture) {
        ExoPlayer.Builder(context).build().apply {
            // Only the already moderated, bounded bytes can reach ExoPlayer. No network data source.
            val factory = DataSource.Factory { ByteArrayDataSource(picture.bytes) }
            setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri("memory:///" + picture.filename)))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = false
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { errorCallback("Couldn't play this video on this device.") }
            })
            prepare()
        }
    }
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); player.release() }
    }
    AndroidView(factory = { PlayerView(it).apply { this.player = player; useController = true } },
        modifier = Modifier.fillMaxSize(), update = {
            it.player = player
            it.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        })
}
