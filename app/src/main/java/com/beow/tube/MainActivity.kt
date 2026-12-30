package com.beow.tube

import android.app.Application
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class Vm(app: Application) : AndroidViewModel(app) {
    private val dao = Db.open(app).history()
    val history = dao.all()
    var feed by mutableStateOf(listOf<Video>()); private set
    var error by mutableStateOf<String?>(null); private set
    var loading by mutableStateOf(false); private set
    var playing by mutableStateOf<Video?>(null)
    var query by mutableStateOf("")
    private var active = ""
    var next: String? = null; private set
    private var job: Job? = null

    init { load(true) }

    fun load(reset: Boolean) {
        if (reset) { job?.cancel(); active = query.trim(); feed = emptyList(); next = null }
        else if (loading) return
        loading = true; error = null
        job = viewModelScope.launch {
            try {
                val p = Api.videos(active, next)
                feed = (feed + p.items).distinctBy { it.id }; next = p.next
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = "Couldn't load videos. ${e.message.orEmpty()}" }
            loading = false
        }
    }
    fun save(v: Video) = viewModelScope.launch { runCatching { dao.add(v.copy(addedAt = System.currentTimeMillis())) } }
    fun remove(v: Video) = viewModelScope.launch { runCatching { dao.remove(v) } }
    fun clear() = viewModelScope.launch { runCatching { dao.clear() } }
}

class MainActivity : ComponentActivity() {
    private var pip by mutableStateOf(false)
    private var watching = false

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF2ECC40), background = Color.Black,
                surface = Color.Black, surfaceContainer = Color(0xFF1C1C1E))) {
                val vm: Vm = viewModel()
                val active = vm.playing != null
                LaunchedEffect(active) {
                    watching = active
                    if (Build.VERSION.SDK_INT >= 31) runCatching { setPictureInPictureParams(pipParams(active)) }
                }
                Surface(Modifier.fillMaxSize()) {
                    Box(if (pip) Modifier else Modifier.safeDrawingPadding()) {
                        Crossfade(vm.playing, label = "screen") { v ->
                            if (v == null) Tabs(vm) else {
                                BackHandler { vm.playing = null }
                                PlayerScreen(vm, v, pip)
                            }
                        }
                    }
                }
            }
        }
    }
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ enters PiP by itself (auto-enter), including gesture navigation.
        if (watching && Build.VERSION.SDK_INT < 31) runCatching { enterPictureInPictureMode(pipParams(false)) }
    }
    private fun pipParams(auto: Boolean) = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).apply {
        if (Build.VERSION.SDK_INT >= 31) { setAutoEnterEnabled(auto); setSeamlessResizeEnabled(false) }
    }.build()
    override fun onPictureInPictureModeChanged(inPip: Boolean, c: Configuration) {
        super.onPictureInPictureModeChanged(inPip, c); pip = inPip
    }
}

@Composable
fun Tabs(vm: Vm) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    Scaffold(contentWindowInsets = WindowInsets(0), bottomBar = {
        NavigationBar(windowInsets = WindowInsets(0)) {
            NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Home, null) }, label = { Text("Home") })
            NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.DateRange, null) }, label = { Text("History") })
        }
    }) { pad ->
        Crossfade(tab, Modifier.padding(pad), label = "tab") { if (it == 0) Home(vm) else History(vm) }
    }
}

@Composable
fun Home(vm: Vm) = Column {
    OutlinedTextField(vm.query, { vm.query = it }, Modifier.fillMaxWidth().padding(12.dp),
        placeholder = { Text("Search BeowTube") }, singleLine = true, shape = CircleShapeR,
        trailingIcon = { IconButton({ vm.load(true) }) { Icon(Icons.Default.Search, "Search") } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { vm.load(true) }))
    LazyColumn(Modifier.fillMaxSize()) {
        items(vm.feed, key = { it.id }) { VideoCard(it) { vm.playing = it } }
        item {
            Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                when {
                    vm.loading -> CircularProgressIndicator()
                    vm.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(vm.error!!); TextButton({ vm.load(vm.feed.isEmpty()) }) { Text("Retry") }
                    }
                    vm.feed.isEmpty() -> Text("No videos found")
                    vm.next != null -> LaunchedEffect(vm.feed.size) { vm.load(false) }
                }
            }
        }
    }
}

@Composable
fun History(vm: Vm) {
    val list by vm.history.collectAsState(emptyList())
    if (list.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("No history yet") }
    else LazyColumn(Modifier.fillMaxSize()) {
        item { TextButton({ vm.clear() }, Modifier.padding(8.dp)) { Text("Clear all") } }
        items(list, key = { it.id }) { v ->
            Box(Modifier.animateItem()) {
                VideoCard(v) { vm.playing = v }
                FilledTonalIconButton({ vm.remove(v) }, Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                    Icon(Icons.Default.Close, "Remove")
                }
            }
        }
    }
}
