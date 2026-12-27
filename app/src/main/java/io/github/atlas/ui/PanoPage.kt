package io.github.atlas.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.opengl.GLES30.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.atlas.core.At
import io.github.atlas.core.Service
import io.github.atlas.core.Shot
import io.github.atlas.core.tr
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

enum class View3(val title: String) { OPEN(tr("Открытые", "Open")), GOOGLE("Google"), APPLE("Apple") }

/** Direction of view, in degrees from the middle of the picture. */
data class Gaze(val yaw: Float = 0f, val pitch: Float = 0f, val fov: Float = 75f) {
    fun turned(dx: Float, dy: Float, zoom: Float, height: Int): Gaze { val k = fov / height; return Gaze(((yaw - dx * k + 540) % 360) - 180, (pitch + dy * k).coerceIn(-85f, 85f), (fov / zoom).coerceIn(25f, 95f)) }
    /** Rows of the matrix that turns a ray of the screen into the world; column order as OpenGL wants it. */
    fun matrix(): FloatArray {
        val y = Math.toRadians(yaw.toDouble()); val p = Math.toRadians(pitch.toDouble()); val cy = cos(y).toFloat(); val sy = sin(y).toFloat(); val cp = cos(p).toFloat(); val sp = sin(p).toFloat()
        return floatArrayOf(cy, 0f, -sy, -sy * sp, cp, -cy * sp, sy * cp, sp, cy * cp)
    }
}

/** Draws a 360° photo on the graphics chip: one rectangle, and for every pixel the direction it looks in. */
private class Globe : GLSurfaceView.Renderer {
    @Volatile var gaze = Gaze(); @Volatile var next: Bitmap? = null
    private var program = 0; private var picture = 0; private var ratio = 1f; private var loaded: Bitmap? = null; private var ready = false
    private val corners = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) {
        fun part(kind: Int, src: String) = glCreateShader(kind).also { glShaderSource(it, src); glCompileShader(it) }
        program = glCreateProgram().also {
            glAttachShader(it, part(GL_VERTEX_SHADER, "#version 300 es\nlayout(location=0) in vec2 a; out vec2 p; void main(){ p=a; gl_Position=vec4(a,0.,1.); }"))
            glAttachShader(it, part(GL_FRAGMENT_SHADER, "#version 300 es\nprecision highp float; uniform sampler2D tex; uniform vec2 wide; uniform mat3 turn; in vec2 p; out vec4 c;\nvoid main(){ vec3 d=normalize(turn*vec3(p*wide,1.)); c=texture(tex,vec2(atan(d.x,d.z)/6.28318531+.5,acos(clamp(d.y,-1.,1.))/3.14159265)); }"))
            glLinkProgram(it)
        }
        val t = IntArray(1); glGenTextures(1, t, 0); picture = t[0]; ready = false
        loaded?.let { if (next == null) next = it }
    }
    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) { glViewport(0, 0, w, h); ratio = w.toFloat() / h.coerceAtLeast(1) }
    override fun onDrawFrame(gl: GL10?) {
        next?.let { b ->
            next = null; loaded = b; glBindTexture(GL_TEXTURE_2D, picture)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0); ready = true
        }
        glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT)
        if (!ready) return
        val g = gaze; val k = tan(Math.toRadians(g.fov / 2.0)).toFloat()
        glUseProgram(program); glBindTexture(GL_TEXTURE_2D, picture)
        glUniform2f(glGetUniformLocation(program, "wide"), k * ratio, k); glUniformMatrix3fv(glGetUniformLocation(program, "turn"), 1, false, g.matrix(), 0)
        glEnableVertexAttribArray(0); glVertexAttribPointer(0, 2, GL_FLOAT, false, 0, corners); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }
}

/** Big enough to look sharp, small enough for every graphics chip. */
fun decode(b: ByteArray): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(b))) { d, i, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; if (i.size.width > 4096) d.setTargetSize(4096, i.size.height * 4096 / i.size.width) }

@Composable
fun PanoPage(d: Deck) {
    val at = d.panoAt ?: return; val s = MaterialTheme.colorScheme; val shot = d.shot; val p by d.book.prefs.collectAsState()
    var gaze by remember(shot?.id == null) { mutableStateOf(Gaze()) }
    LaunchedEffect(shot?.id) { shot?.let { gaze = gaze.copy(yaw = d.startYaw(it)) } }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (d.source) {
            View3.OPEN -> { val pic = d.photo; if (pic != null && shot != null) { if (shot.round) Round(pic, gaze) { gaze = it } else Flat(pic) } }
            View3.GOOGLE -> Page3(google(p.tokens[Service.GOOGLE].orEmpty(), at), "https://atlas.app/")
            View3.APPLE -> Page3(apple(p.tokens[Service.APPLE].orEmpty(), at), "https://atlas.app/")
        }
        Row(Modifier.statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад", "Back")) { d.feel.tick(); d.back() }
            for (v in View3.entries) if (v == View3.OPEN || (if (v == View3.GOOGLE) Service.GOOGLE else Service.APPLE) in p.tokens) FilterChip(d.source == v, { d.feel.tap(); d.source = v }, { Text(v.title) }, shape = CircleShape, colors = FilterChipDefaults.filterChipColors(containerColor = s.surfaceContainerHigh))
        }
        if (d.source == View3.OPEN) Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (shot != null) {
                val look = (shot.azimuth + gaze.yaw + 360) % 360
                RoundButton(Icons.Rounded.KeyboardDoubleArrowUp, tr("Идти вперёд", "Walk on"), size = 64.dp) { d.walk(look) }
                Text("${side(look)} · ${shot.author} · ${shot.licence} · ${shot.year} · ${shot.source}", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).clickable { d.hands.open(shot.page) }.padding(12.dp, 6.dp))
            } else if (!d.busy) Column(Modifier.clip(MaterialTheme.shapes.large).background(s.surfaceContainerHigh).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("Открытых фото здесь нет", "No open photos here"), style = MaterialTheme.typography.titleMedium, color = s.onSurface)
                Button({ d.feel.tap(); if (Service.GOOGLE in p.tokens) d.source = View3.GOOGLE else d.hands.open("https://www.google.com/maps/@?api=1&map_action=pano&viewpoint=${at.lat},${at.lon}") }, Modifier.padding(top = 12.dp)) { Text(tr("Посмотреть в Google", "Look in Google")) }
            }
        }
        if (d.busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
    }
}

fun side(a: Float) = listOf(tr("С", "N"), tr("СВ", "NE"), tr("В", "E"), tr("ЮВ", "SE"), tr("Ю", "S"), tr("ЮЗ", "SW"), tr("З", "W"), tr("СЗ", "NW"))[(a / 45f).roundToInt() % 8]

@Composable
private fun Round(pic: Bitmap, gaze: Gaze, change: (Gaze) -> Unit) {
    var size by remember { mutableStateOf(IntSize(1, 1)) }; val now by rememberUpdatedState(gaze); val set by rememberUpdatedState(change)
    val touch = Modifier.fillMaxSize().onSizeChanged { size = it }.pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> set(now.turned(pan.x, pan.y, zoom, size.height)) } }
    // Pictures of the screen for tests have no graphics chip
    if (LocalMapStandIn.current != null || LocalInspectionMode.current) { Image(pic.asImageBitmap(), null, touch, contentScale = ContentScale.Crop); return }
    val globe = remember { Globe() }; var view by remember { mutableStateOf<GLSurfaceView?>(null) }; val owner = LocalLifecycleOwner.current
    AndroidView({ c -> GLSurfaceView(c).apply { setZOrderMediaOverlay(true); setEGLContextClientVersion(3); preserveEGLContextOnPause = true; setRenderer(globe); renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY; view = this } }, touch)
    LaunchedEffect(view, pic) { globe.next = pic; view?.requestRender() }
    LaunchedEffect(view, gaze) { globe.gaze = gaze; view?.requestRender() }
    DisposableEffect(owner, view) {
        val w = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) view?.onResume() else if (e == Lifecycle.Event.ON_PAUSE) view?.onPause() }
        owner.lifecycle.addObserver(w); onDispose { owner.lifecycle.removeObserver(w) }
    }
}

@Composable
private fun Flat(pic: Bitmap) {
    var k by remember(pic) { mutableFloatStateOf(1f) }; var x by remember(pic) { mutableFloatStateOf(0f) }; var y by remember(pic) { mutableFloatStateOf(0f) }
    Image(pic.asImageBitmap(), null, Modifier.fillMaxSize().pointerInput(pic) { detectTransformGestures { _, pan, zoom, _ -> k = (k * zoom).coerceIn(1f, 6f); val mx = size.width * (k - 1) / 2; val my = size.height * (k - 1) / 2; x = (x + pan.x).coerceIn(-mx, mx); y = (y + pan.y).coerceIn(-my, my) } }.graphicsLayer { scaleX = k; scaleY = k; translationX = x; translationY = y })
}

/** Google allows its street view in other apps through this page; it is free of charge. */
fun google(key: String, at: At) = """<!doctype html><meta name="viewport" content="width=device-width"><style>html,body,iframe{margin:0;border:0;width:100%;height:100%;background:#000}</style><iframe allowfullscreen referrerpolicy="origin" src="https://www.google.com/maps/embed/v1/streetview?key=${io.github.atlas.core.enc(key)}&location=${at.lat},${at.lon}&fov=80"></iframe>"""

/** Apple's own script: Look Around where it exists, else its map. */
fun apple(token: String, at: At) = """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width"><style>html,body,#v{margin:0;width:100%;height:100%;background:#000;color:#fff;font:16px sans-serif}</style><div id="v"></div>
<script>
const say=t=>{document.getElementById("v").innerHTML="<p style='padding:120px 24px'>"+t+"</p>"};
window.start=async()=>{ try{
  const at=new mapkit.Coordinate(${at.lat},${at.lon}), box=document.getElementById("v");
  const map=()=>{ box.innerHTML=""; const m=new mapkit.Map(box,{center:at,showsPointsOfInterest:true}); m.region=new mapkit.CoordinateRegion(at,new mapkit.CoordinateSpan(.006,.006)); m.addAnnotation(new mapkit.MarkerAnnotation(at)); };
  mapkit.addEventListener("error",e=>say("Apple: "+e.status));
  new mapkit.Geocoder().reverseLookup(at,(e,r)=>{ const place=!e&&r&&r.results[0]; if(!place) return map(); const l=new mapkit.LookAround(box,place,{}); l.addEventListener("error",map); });
}catch(e){ say("Apple: "+e.message) } };
</script>
<script src="https://cdn.apple-mapkit.com/mk/5.x.x/mapkit.core.js" crossorigin async data-callback="start" data-token=${JSONObject.quote(token)} data-libraries="look-around,full-map,services"></script>"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun Page3(html: String, base: String) {
    if (LocalMapStandIn.current != null) return
    AndroidView({ c: Context ->
        WebView(c).apply {
            setBackgroundColor(android.graphics.Color.BLACK); settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.allowFileAccess = false; settings.allowContentAccess = false
            // Links inside lead nowhere: this window only shows the picture
            webViewClient = object : WebViewClient() { override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.isForMainFrame }
        }
    }, Modifier.fillMaxSize(), onRelease = { it.destroy() }) { v -> if (v.tag != html) { v.tag = html; v.loadDataWithBaseURL(base, html, "text/html", "utf-8", null) } }
}