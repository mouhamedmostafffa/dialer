package com.example.phone26

import android.content.*
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import android.graphics.ImageDecoder
import android.hardware.camera2.*
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

object Prefs {
    private lateinit var sp: SharedPreferences
    var theme by mutableIntStateOf(0)
    var photos by mutableStateOf(true)
    var lastFirst by mutableStateOf(false)
    var flash by mutableStateOf(false)
    var power by mutableStateOf(false)
    var background by mutableStateOf("")
    fun load(c: Context) {
        sp = c.getSharedPreferences("prefs", 0)
        theme = sp.getInt("theme", 0); photos = sp.getBoolean("photos", true); lastFirst = sp.getBoolean("last", false)
        flash = sp.getBoolean("flash", false); power = sp.getBoolean("power", false); background = sp.getString("bg", "").orEmpty()
        X.load(c)
    }
    fun save() = sp.edit().putInt("theme", theme).putBoolean("photos", photos).putBoolean("last", lastFirst)
        .putBoolean("flash", flash).putBoolean("power", power).putString("bg", background).apply()
}

fun Modifier.rim(shape: Shape) = border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(.6f), Color.White.copy(.08f))), shape)

@Composable
fun Modifier.bounce(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) .86f else 1f, spring(dampingRatio = .4f), label = "bounce")
    return scale(s).clickable(source, null, onClick = onClick)
}

@Composable
fun rememberPhoto(uri: String?): ImageBitmap? {
    val c = LocalContext.current
    return remember(uri) {
        if (uri.isNullOrEmpty()) null else runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, Uri.parse(uri))) { d, info, _ ->
                d.setTargetSampleSize((info.size.width / 1080).coerceAtLeast(1))
            }.asImageBitmap()
        }.getOrNull()
    }
}

@Composable
fun Avatar(name: String, photo: String?, size: Dp) {
    val image = rememberPhoto(if (Prefs.photos) photo else null)
    Box(Modifier.size(size).clip(CircleShape).background(Color.Gray), Alignment.Center) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(name.take(1), color = Color.White, fontSize = (size.value / 2.2f).sp)
    }
}

@Composable
fun SlideToAnswer(onAnswer: () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val x = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        BoxWithConstraints(Modifier.fillMaxWidth().height(80.dp).clip(CircleShape).background(Color.White.copy(.2f)).rim(CircleShape).padding(6.dp)) {
            val max = with(LocalDensity.current) { (maxWidth - 68.dp).toPx() }
            Text("اسحب للرد", Modifier.align(Alignment.Center).alpha(1f - x.value / max), fontSize = 20.sp)
            Box(Modifier.offset { IntOffset(x.value.roundToInt(), 0) }.size(68.dp).clip(CircleShape).background(Color.White)
                .draggable(rememberDraggableState { d -> scope.launch { x.snapTo((x.value + d).coerceIn(0f, max)) } }, Orientation.Horizontal,
                    onDragStopped = { if (x.value > max * .85f) onAnswer() else x.animateTo(0f, spring()) }), Alignment.Center) {
                Icon(Icons.Rounded.Call, "رد", tint = Green)
            }
        }
    }
}

class Ringer(private val c: Context, private val reject: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private val camera = c.getSystemService(CameraManager::class.java)
    private var active = false
    private var listening = false
    private var lit = false
    private val blink = object : Runnable {
        override fun run() { lit = !lit; torch(lit); handler.postDelayed(this, 300) }
    }
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = reject()
    }
    fun set(ringing: Boolean) {
        if (ringing == active) return
        active = ringing
        if (ringing) {
            if (Prefs.flash) handler.post(blink)
            if (Prefs.power) { c.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF)); listening = true }
        } else {
            handler.removeCallbacks(blink)
            if (Prefs.flash) torch(false)
            if (listening) c.unregisterReceiver(screenOff)
            listening = false
        }
    }
    private fun torch(on: Boolean) {
        runCatching {
            val id = camera.cameraIdList.first { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            camera.setTorchMode(id, on)
        }
    }
}

object Recorder {
    private var media: MediaRecorder? = null
    var on by mutableStateOf(false)
    @Suppress("DEPRECATION")
    fun toggle(c: Context) {
        if (on) { stop(); return }
        runCatching {
            media = MediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(File(c.getExternalFilesDir("recordings"), "call_${System.currentTimeMillis()}.m4a").path)
                prepare(); start()
            }
            on = true
        }
    }
    fun stop() { runCatching { media?.stop() }; media?.release(); media = null; on = false }
}

@Composable
private fun Option(title: String, value: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(value, { set(it); Prefs.save() })
    }
}

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            Prefs.background = uri.toString(); Prefs.save()
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 110.dp)) {
        Text("المظهر", color = Color.Gray)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("تلقائي", "فاتح", "داكن").forEachIndexed { i, t -> FilterChip(Prefs.theme == i, { Prefs.theme = i; Prefs.save() }, { Text(t) }) }
        }
        Option("صور جهات الاتصال", Prefs.photos) { Prefs.photos = it }
        Option("الترتيب باسم العائلة", Prefs.lastFirst) { Prefs.lastFirst = it }
        Option("فلاش عند الرنين", Prefs.flash) { Prefs.flash = it }
        Option("زر الباور يرفض المكالمة", Prefs.power) { Prefs.power = it }
        Button({ pick.launch(arrayOf("image/*")) }) { Text("اختيار خلفية المكالمة") }
        TextButton({ Prefs.background = ""; Prefs.save() }) { Text("إزالة الخلفية") }
        More()
        Text("التسجيلات", color = Color.Gray)
        context.getExternalFilesDir("recordings")?.listFiles()?.forEach { file ->
            TextButton({ runCatching { MediaPlayer().apply { setDataSource(file.path); setOnCompletionListener { it.release() }; prepare(); start() } } }) { Text(file.name) }
        }
    }
}

private const val GLASS = """
uniform shader content;
uniform float2 size;
uniform float radius;
half4 main(float2 p) {
    float2 q = p - size * 0.5;
    float2 d = abs(q) - (size * 0.5 - radius);
    float2 o = max(d, 0.0);
    float sd = length(o) + min(max(d.x, d.y), 0.0) - radius;
    float edge = clamp(1.0 + sd / min(radius, 70.0), 0.0, 1.0);
    float2 n = length(o) > 0.0 ? normalize(o) * sign(q) : (d.x > d.y ? float2(sign(q.x), 0.0) : float2(0.0, sign(q.y)));
    float2 shift = -n * edge * edge * min(radius, 70.0) * 0.8;
    half4 c = content.eval(p + shift);
    c.r = content.eval(p + shift * 1.15).r;
    c.b = content.eval(p + shift * 0.85).b;
    return c + half4(half3(pow(edge, 8.0) * 0.3), 0.0);
}
"""

fun Modifier.capture(layer: GraphicsLayer) = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

@Composable
fun Modifier.liquidGlass(backdrop: GraphicsLayer, tint: Color): Modifier {
    val lens = rememberGraphicsLayer()
    var position by remember { mutableStateOf(Offset.Zero) }
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(GLASS) else null }
    return onGloballyPositioned { position = it.positionInRoot() }.drawBehind {
        if (Build.VERSION.SDK_INT >= 33 && shader != null) {
            shader.setFloatUniform("size", size.width, size.height)
            shader.setFloatUniform("radius", size.minDimension / 2)
            lens.renderEffect = RenderEffect.createChainEffect(
                RenderEffect.createRuntimeShaderEffect(shader, "content"),
                RenderEffect.createBlurEffect(X.glass, X.glass, Shader.TileMode.CLAMP)
            ).asComposeRenderEffect()
            lens.record { translate(-position.x, -position.y) { drawLayer(backdrop) } }
            drawLayer(lens)
        }
        drawRect(tint)
    }
}
