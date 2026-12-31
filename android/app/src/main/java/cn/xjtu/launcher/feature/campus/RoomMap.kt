package cn.xjtu.launcher.feature.campus

import android.annotation.SuppressLint
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import cn.xjtu.launcher.data.*
import cn.xjtu.launcher.design.LocalAccountKey
import cn.xjtu.launcher.design.LocalLook
import cn.xjtu.launcher.diagnostics.Fault
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal val LocalRoomCourses = compositionLocalOf<List<Course>> { emptyList() }

internal fun nextRoomClass(today: LocalDate, minute: Int, plan: TeachingDay, courses: List<Course>): Int? {
    // Between periods the shared clock knows when a multi-period lesson resumes.
    // While class is in progress keep looking for the next separate lesson.
    if (!plan.active && plan.period != null) {
        val next = plan.starts.getOrNull(plan.period - 1)
        if (next != null && next > minute) return next
    }
    return courses.asSequence().filter { it.date == today && it.start in 1..it.end && it.end <= 16 }
        .mapNotNull { plan.starts.getOrNull(it.start - 1) }.filter { it > minute }.minOrNull()
}

internal fun roomMapProblem(code: String): String = when (code) {
    "Network" -> Fault.Network.report()
    "Parse" -> Fault.CampusParse.report()
    "Unavailable", "Http", "Unexpected", "Stale" -> Fault.Campus.report()
    else -> messageFor(code)
}

internal const val ROOM_ORIGIN = "https://room-plugin.invalid/index.html"

private fun Color.roomCss(): String {
    val argb = toArgb()
    return "rgba(${argb ushr 16 and 255},${argb ushr 8 and 255},${argb and 255},$alpha)"
}

// The host already paints the wallpaper. Only send color values to the local map.
@Composable
private fun roomStyle(): String {
    val look = LocalLook.current
    val dark = look.dark
    val glass = look.glass
    val panel = look.panel
    // The map's labels float over both the wallpaper and the building model.
    val legiblePanel = panel.copy(alpha = panel.alpha.coerceAtLeast(if (dark) .82f else .78f))
    val title = if (look.hasImage) look.foreground else look.inkColor
    val fill = if (glass) "linear-gradient(142deg,#ffffff19,transparent 50%,#ffffff08),var(--panel)" else "var(--panel)"
    return """
        :root {
          color-scheme:${if (dark) "dark" else "light"};
          --ink:${look.inkColor.roomCss()};--muted:${look.mutedColor.roomCss()};
          --blue:${look.accent.roomCss()};--on-blue:${look.onAccent.roomCss()};
          --base:${look.surface.roomCss()};--panel:${legiblePanel.roomCss()};
          --pale:${look.mist.roomCss()};--hair:${look.inkColor.copy(alpha = .13f).roomCss()};
          --green:${if (dark) "#65e3bd" else "#006b56"};
          --rim:${if (!glass) "var(--hair)" else if (dark) "#ffffff30" else "#ffffffcb"};
        }
        html,body,#app {background:transparent}
        header h1 {color:${title.roomCss()}}
        header button:first-child,.surface,#panel,#empty {
          background:$fill;border-color:var(--rim);box-shadow:0 4px 16px #0000000d;
        }
        #empty {border-radius:20px;margin-inline:0}
        #finder [data-op=search].circle,.tabs button,.lookup,.top button,.roomlist button,
        .detail,.goals button,.resume,.grade {background:var(--pale)}
        #rail button,.group button,.pin.floor b,.pin em,.pin.number small,
        #panel .foot,.rec svg,.grade {color:var(--muted)}
        #tools .capsule,.detail {color:var(--ink)}
        #rail i {background:var(--hair)}
        .pin {background:var(--base)}
        .pin.chosen,.pin.chosen b,#finder .circle.active,.tabs button[aria-pressed=true],.primary {
          background:var(--blue);color:var(--on-blue)
        }
        .pin.chosen small,.pin.chosen em {color:var(--on-blue)}
        .pin.chosen {box-shadow:0 0 0 2px var(--base),0 4px 12px #0003}
        #pins .pin.building {transition-property:scale}
        #pins .pin.building[data-room-heat] {background:var(--heat);color:#102529}
        #pins .pin.building[data-room-heat] b {background:transparent;color:inherit}
        #pins .pin.building[data-room-heat].chosen {
          box-shadow:0 0 0 2px #102529,0 0 0 4px var(--blue),0 4px 12px #0005;
        }
        .grade.best {color:var(--green);background:${if (dark) "#173d33" else "#d9f3e8"}}
        .grade.long {color:var(--blue);background:var(--pale)}
        dialog,.top,.bottom {background:var(--base);color:var(--ink)}
        dialog::backdrop {background:#0006}
        .lookup input::placeholder {color:var(--muted)}
        .blocks i,.barLegend span:before {background:${if (dark) "#555" else "#dfe6ee"}}
        #notice {background:var(--ink);color:var(--base)}
        ${if (dark) "#app[data-mode=campus] #plan {filter:brightness(.72) saturate(.85)}" else ""}
    """.trimIndent()
}

private fun WebView.applyRoomStyle(css: String) {
    if (url != ROOM_ORIGIN) return
    // Reuse the same stylesheet. Reloading would reset the selected day, camera and pending reads.
    evaluateJavascript("""
        (() => {
          let style = document.getElementById('launcher-room-style');
          if (!style) {
            style = document.createElement('style');
            style.id = 'launcher-room-style';
            document.head.appendChild(style);
          }
          style.textContent = ${JSONObject.quote(css)};
        })()
    """.trimIndent(), null)
}

// The viewer owns its camera, clock, filters and query sequence.
private fun WebView.installRoomObservers() {
    if (url != ROOM_ORIGIN) return
    evaluateJavascript("""
        (() => {
          const empty = document.getElementById('empty'), sheet = document.getElementById('sheet');
          if (!empty || !sheet || !window.MutationObserver) return;
          function showTomorrowIfLate() {
            if (sheet.open || empty.hidden) return;
            // Only automatic time selection after the last known period offers this button.
            // A manual day/period (even today at night) never offers it.
            const tomorrow = empty.querySelector('button[data-op="tomorrow"]:enabled');
            if (tomorrow) tomorrow.click();
          }
          const changes = new MutationObserver(showTomorrowIfLate);
          changes.observe(empty, {childList:true,attributes:true,attributeFilter:['hidden']});
          changes.observe(sheet, {attributes:true,attributeFilter:['open']});
          showTomorrowIfLate();

          // Read only the counts currently displayed by the viewer. It reuses pin nodes
          // across zoom levels, filters and 2D/3D transitions. Never infer zero from absence.
          const pins = document.getElementById('pins');
          if (!pins) return;
          function shadeBuildings() {
            const counts = [];
            for (const pin of pins.querySelectorAll('.pin.building')) {
              const badge = pin.querySelector('b');
              const match = !pin.hidden && badge && /^\s*(\d+)\s*间\s*$/.exec(badge.textContent);
              if (!pin.hidden && pin.dataset.status === 'empty') counts.push([pin, 0]);
              else if (match) counts.push([pin, Number(match[1])]);
              else if (pin.hasAttribute('data-room-heat')) {
                pin.removeAttribute('data-room-heat');
                pin.style.removeProperty('--heat');
              }
            }
            if (!counts.length) return;
            const values = counts.map(entry => entry[1]);
            const min = Math.min(...values), max = Math.max(...values);
            const stops = [[255,140,125],[255,211,91],[78,216,162]];
            for (const [pin,n] of counts) {
              const t = max === min ? (n ? 1 : 0) : 2*(n-min)/(max-min);
              const i = t < 1 ? 0 : 1;
              const rgb = stops[i].map((a,j) => Math.round(a+(stops[i+1][j]-a)*(t-i)));
              const color = 'rgb('+rgb.join(',')+')';
              if (pin.dataset.roomHeat !== color) {
                pin.dataset.roomHeat = color;
                pin.style.setProperty('--heat',color);
              }
            }
          }
          // Never observe our own style or data-room-heat writes.
          const colors = new MutationObserver(shadeBuildings);
          colors.observe(pins, {childList:true,subtree:true,characterData:true,attributes:true,attributeFilter:['class','hidden','data-status']});
          shadeBuildings();
        })()
    """.trimIndent(), null)
}

// The viewer receives directory positions only. Resolve against the current account on every read.
internal data class RoomRead(val seq: Int, val campus: String, val building: Choice, val day: LocalDate,
    val period: Int, val force: Boolean, val selected: Boolean) {
    val query get() = ToolQuery("rooms", mapOf("date" to day.toString(), "campus" to campus,
        "building" to building.id, "start" to period.toString()))
}

internal fun ToolPage.roomRead(parts: List<String>, today: LocalDate): RoomRead? {
    if (parts.size != 7) return null
    val p = parts.map { it.toIntOrNull() ?: return null }
    val campus = choices.getOrNull(p[1])?.id ?: return null
    val building = buildings.getOrNull(p[2]) ?: return null
    val day = LocalDate.ofEpochDay(p[3].toLong())
    if (building.campus != null && building.campus != campus || day !in today..today.plusDays(6) ||
        p[0] < 1 || p[4] !in 1..15 || p[4] % 2 != 1 || p[5] !in 0..1 || p[6] !in 0..1) return null
    return RoomRead(p[0], campus, building, day, p[4], p[5] == 1, p[6] == 1)
}

private fun ToolPage.mapDirectory(pair: Pair<String, String>?) = JSONObject().apply {
    put("campusRoot", true)
    put("campuses", JSONArray(choices.map { it.name }))
    put("buildings", JSONArray(buildings.map { b ->
        val index = if (b.campus == null) -1 else choices.indexOfFirst { it.id == b.campus }.let {
            if (it < 0) -2 else it
        }
        JSONObject().put("name", b.name).put("campus", index)
    }))
    if (pair != null) put("preferred", JSONArray(listOf(choices.indexOfFirst { it.id == pair.first },
        buildings.indexOfFirst { it.id == pair.second && (it.campus == null || it.campus == pair.first) })))
}

private fun WebView.sendRooms(name: String, payload: JSONObject, callback: ((String?) -> Unit)? = null) {
    // Serialize data as a single quoted JSON string, never as executable school content.
    val arg = JSONObject.quote(payload.toString()).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
    evaluateJavascript("window.roomHost && window.roomHost.$name(...JSON.parse($arg).args)", callback)
}
private fun args(vararg data: Any?) = JSONObject().put("args", JSONArray(data.toList()))

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun RoomMap(tools: CampusTools, directory: ToolPage, back: () -> Unit, fallback: () -> Unit) {
    val scope = rememberCoroutineScope()
    val latestBack by rememberUpdatedState(back)
    val latestFallback by rememberUpdatedState(fallback)
    val prefs = LocalContext.current.getSharedPreferences("room-locations", 0)
    val owner = roomKey(LocalAccountKey.current)
    val config = remember(directory, owner) {
        val saved = tools.roomLocation ?: owner?.let { prefs.getString(it, null) }?.split('|')
            ?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
        directory.mapDirectory(saved?.let { directory.roomPair(it) })
    }
    var viewer by remember { mutableStateOf<WebView?>(null) }
    var initialized by remember { mutableStateOf(false) }
    val style = roomStyle()
    LaunchedEffect(viewer, style) { viewer?.applyRoomStyle(style) }
    val visible = LocalMapVisible.current
    DisposableEffect(visible) {
        visible.value = true
        onDispose { visible.value = false }
    }
    val now = campusNow()
    val today = now.campusTime().toLocalDate()
    val courses = LocalRoomCourses.current
    LaunchedEffect(viewer, now, courses) {
        val web = viewer ?: return@LaunchedEffect
        val plans = withContext(Dispatchers.Default) {
            List(7) { n ->
                try { teachingDay(today.plusDays(n.toLong()), if (n == 0) courses else emptyList()) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { TeachingDay() }
                catch (_: LinkageError) { TeachingDay() }
            }
        }
        if (web !== viewer) return@LaunchedEffect
        val minute = now.campusTime().toLocalTime().toSecondOfDay() / 60
        val clock = JSONObject().put("today", today.toEpochDay())
            .put("minute", minute)
            .put("nextClass", nextRoomClass(today, minute, plans.first(), courses) ?: JSONObject.NULL)
            .put("starts", JSONArray(plans.map { JSONArray(it.starts) }))
            .put("suggested", plans.first().roomStart ?: JSONObject.NULL)
        if (initialized) web.sendRooms("tick", args(clock))
        else web.sendRooms("start", args(config, clock)) {
            if (web === viewer) {
                if (it == "true") initialized = true else latestFallback()
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(12000)
        if (!initialized) latestFallback()
    }
    BackHandler {
        val web = viewer
        if (!initialized || web == null) latestBack()
        else web.sendRooms("back", args()) { if (it != "true" && web === viewer) latestBack() }
    }
    val guide = if (initialized) roomMapGuide(viewer) else Modifier
    AndroidView(modifier = Modifier.fillMaxSize().then(guide), factory = { context ->
        WebView(context).apply {
            // A wrap-content WebView reports a zero-height CSS viewport during first layout.
            layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.javaScriptEnabled = true
            settings.useWideViewPort = true
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            webViewClient = object : WebViewClient() {
                private var pending: Job? = null
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    if (request.isForMainFrame && request.url.toString() == ROOM_ORIGIN) {
                        val stream = runCatching { context.assets.open("room-plugin/index.html") }.getOrNull()
                        if (stream != null) return WebResourceResponse("text/html", "utf-8", stream)
                    }
                    return WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), null)
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (url == ROOM_ORIGIN && view.url == url && viewer !== view) {
                        view.installRoomObservers()
                        viewer = view
                    }
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    pending?.cancel()
                    viewer = null
                    latestFallback()
                    return true
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (viewer !== view || view.url != ROOM_ORIGIN || !request.isForMainFrame ||
                        uri.scheme != "room-map") return true
                    if (uri.host == "back" && request.hasGesture()) latestBack()
                    if (uri.host != "read") return true
                    val read = directory.roomRead(uri.pathSegments, campusToday()) ?: return true
                    pending?.cancel()
                    pending = scope.launch {
                        val page = tools.load(read.query, read.force, interactive = read.selected)
                        ensureActive()
                        if (viewer !== view || !view.isAttachedToWindow) return@launch
                        val error = page.error
                        if (error == null && read.selected && (read.building.campus == read.campus || page.rooms.isNotEmpty())) {
                            tools.roomLocation = read.campus to read.building.id
                            if (owner != null) prefs.edit().putString(owner, "${read.campus}|${read.building.id}").apply()
                        }
                        val rows = JSONArray()
                        if (error == null) for (r in page.rooms) rows.put(JSONObject().put("name", r.name)
                            .put("building", r.building).put("category", r.category).put("capacity", r.capacity))
                        view.sendRooms("reply", args(read.seq, rows, error?.let(::roomMapProblem)))
                    }
                    return true
                }
            }
            post { if (isAttachedToWindow) loadUrl(ROOM_ORIGIN) }
        }
    }, onRelease = { viewer = null; it.stopLoading(); it.destroy() }, update = {})
}
