package com.beow.tube

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.webkit.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

val CircleShapeR = RoundedCornerShape(50)

private fun meta(v: Video) = v.channel + if (v.views < 0) "" else
    " · " + android.icu.text.CompactDecimalFormat.getInstance(java.util.Locale.US,
        android.icu.text.CompactDecimalFormat.CompactStyle.SHORT).format(v.views) + " views"

@Composable
fun VideoCard(v: Video, onClick: () -> Unit) =
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).background(Color(0xFF1C1C1E)).clickable(onClick = onClick)) {
        Box {
            AsyncImage(v.thumb, null, Modifier.fillMaxWidth().aspectRatio(16 / 9f), contentScale = ContentScale.Crop)
            Text(v.duration, Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Color(0xCC000000)).padding(horizontal = 6.dp))
        }
        Text(v.title, Modifier.padding(12.dp, 8.dp, 12.dp, 4.dp), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(meta(v), Modifier.padding(12.dp, 0.dp, 12.dp, 10.dp), color = Color.Gray)
    }

// Official IFrame player. It pauses when the app is fully hidden; PiP keeps it visible.
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Player(id: String, modifier: Modifier) {
    val owner = LocalLifecycleOwner.current
    var web by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(owner, web) {
        val o = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) web?.onPause()
            if (e == Lifecycle.Event.ON_START) web?.onResume()
        }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    AndroidView(modifier = modifier, factory = { c ->
        WebView(c).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.isForMainFrame
            }
            val html = """<body style="margin:0;background:#000"><iframe width="100%" height="100%" frameborder="0"
                referrerpolicy="strict-origin-when-cross-origin" allow="autoplay; encrypted-media"
                src="https://www.youtube.com/embed/$id?autoplay=1&playsinline=1&fs=0"></iframe></body>"""
            loadDataWithBaseURL("https://com.beow.tube", html, "text/html", "utf-8", null)
            web = this
        }
    }, onRelease = { web = null; it.destroy() })
}

@Composable
fun PlayerScreen(vm: Vm, v: Video, pip: Boolean) {
    val full = pip || LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var comments by remember(v.id) { mutableStateOf(listOf<Comment>()) }
    var next by remember(v.id) { mutableStateOf<String?>(null) }
    var status by remember(v.id) { mutableStateOf<String?>("Loading comments…") }
    val scope = rememberCoroutineScope()
    suspend fun load() {
        status = "Loading comments…"
        runCatching { Api.comments(v.id, next) }.onSuccess {
            comments = comments + it.items; next = it.next
            status = if (comments.isEmpty()) "No comments" else null
        }.onFailure { status = "Comments unavailable (may be turned off). Tap to retry." }
    }
    LaunchedEffect(v.id) { load() }
    Column(Modifier.fillMaxSize()) {
        key(v.id) { Player(v.id, if (full) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(16 / 9f)) }
        if (!full) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(v.title, style = MaterialTheme.typography.titleLarge)
                Text(meta(v), color = Color.Gray)
            }
            item { HistoryButton(v.id) { vm.save(v) } }
            item { Text("Comments" + if (v.comments >= 0) "  ${v.comments}" else "", fontWeight = FontWeight.Bold) }
            items(comments) {
                Column(Modifier.fillMaxWidth().background(Color(0xFF1C1C1E), RoundedCornerShape(16.dp)).padding(12.dp)) {
                    Text(it.author, color = Color.Gray); Text(it.text)
                }
            }
            status?.let { s -> item { Text(s, Modifier.clickable { if (!s.startsWith("Loading")) scope.launch { load() } }) } }
            if (next != null && status == null) item { TextButton({ scope.launch { load() } }) { Text("More comments") } }
        }
    }
}

@Composable
fun HistoryButton(id: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, label = "press")
    var added by remember(id) { mutableStateOf(false) }
    Button({ onClick(); added = true }, Modifier.fillMaxWidth().height(52.dp).scale(scale),
        shape = RoundedCornerShape(18.dp), interactionSource = source,
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1FA32E), contentColor = Color.White)) {
        Text(if (added) "Added to History ✓" else "Add to History")
    }
}
