package com.example.phone26

import android.app.*
import android.os.Build
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import android.view.WindowManager
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import android.content.*
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract.PhoneLookup
import android.telecom.*
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

object Current {
    var call by mutableStateOf<Call?>(null)
    var state by mutableIntStateOf(0)
    var muted by mutableStateOf(false)
    var speaker by mutableStateOf(false)
    var count by mutableIntStateOf(0)
    var route by mutableIntStateOf(1)
    var service: CallService? = null
}

@Suppress("DEPRECATION")
class CallService : InCallService() {
    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) = update()
        override fun onParentChanged(call: Call, parent: Call?) = update()
    }
    private val ringer by lazy { Ringer(this) { calls.firstOrNull { it.state == Call.STATE_RINGING }?.reject(false, null) } }
    override fun onCreate() { super.onCreate(); Prefs.load(this) }
    override fun onDestroy() { ringer.set(false); flip.set(false); Recorder.stop(); super.onDestroy() }
    override fun onCallAdded(call: Call) {
        Current.service = this
        val n = call.details.handle?.schemeSpecificPart.orEmpty()
        if (call.state == Call.STATE_RINGING && (key(n) in blocked() || (X.unknown && n.isEmpty()))) { call.reject(false, null); return }
        call.registerCallback(callback)
        update()
        if (call.state != Call.STATE_RINGING) startActivity(screen().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    override fun onCallRemoved(call: Call) { call.unregisterCallback(callback); update() }
    override fun onCallAudioStateChanged(audio: CallAudioState) {
        Current.muted = audio.isMuted
        Current.route = audio.route
        Current.speaker = audio.route == CallAudioState.ROUTE_SPEAKER
    }
    private val flip by lazy { Flip(this) }
    private fun screen() = Intent(this, CallActivity::class.java)

    private fun update() {
        val call = calls.firstOrNull { it.state == Call.STATE_RINGING } ?: calls.firstOrNull { it.parent == null && it.state == Call.STATE_ACTIVE } ?: calls.lastOrNull { it.parent == null }
        Current.count = calls.count { it.parent == null }
        flip.set(call?.state == Call.STATE_RINGING)
        Current.call = call
        Current.state = call?.state ?: Call.STATE_DISCONNECTED
        ringer.set(call?.state == Call.STATE_RINGING)
        if (call == null) Recorder.stop()
        val manager = getSystemService(NotificationManager::class.java)
        if (call == null) { manager.cancel(1); return }
        manager.createNotificationChannel(NotificationChannel("calls", "المكالمات", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) })
        val open = PendingIntent.getActivity(this, 0, screen(), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "calls").setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(if (call.state == Call.STATE_RINGING) "مكالمة واردة" else "مكالمة جارية")
            .setCategory(Notification.CATEGORY_CALL).setOngoing(true).setContentIntent(open)
        if (call.state == Call.STATE_RINGING) note.setFullScreenIntent(open, true)
        if (call.state == Call.STATE_RINGING && Build.VERSION.SDK_INT >= 31) {
            val who = call.details.contactDisplayName ?: call.details.handle?.schemeSpecificPart ?: "مجهول"
            val answer = PendingIntent.getActivity(this, 1, screen().setAction("answer"), PendingIntent.FLAG_IMMUTABLE)
            val decline = PendingIntent.getBroadcast(this, 2, Intent(this, DeclineReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
            note.setStyle(Notification.CallStyle.forIncomingCall(android.app.Person.Builder().setName(who.ifEmpty { "مجهول" }).build(), decline, answer))
        }
        manager.notify(1, note.build())
    }
}

class DeclineReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        Current.service?.calls?.firstOrNull { it.state == Call.STATE_RINGING }?.reject(false, null)
    }
}

class CallActivity : ComponentActivity() {
    private lateinit var backdrop: GraphicsLayer
    private fun handle(intent: Intent?) {
        if (intent?.action == "answer" && Current.state == Call.STATE_RINGING) Current.call?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.load(this)
        handle(intent)
        setContent { AppTheme { InCall() } }
    }

    private fun lookup(number: String): Pair<String, String?> = runCatching {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_URI), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) to it.getString(1) else null
        }
    }.getOrNull() ?: (number to null)

    @Composable
    private fun Round(icon: ImageVector, label: String, color: Color = Color.White.copy(alpha = .18f), onClick: () -> Unit) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(76.dp).bounce(onClick).clip(CircleShape).liquidGlass(backdrop, color).rim(CircleShape), Alignment.Center) { Icon(icon, label) }
            Text(label, fontSize = 13.sp)
        }
    }

    @Suppress("DEPRECATION")
    @Composable
    private fun InCall() {
        backdrop = rememberGraphicsLayer()
        val call = Current.call
        LaunchedEffect(call) { if (call == null) finishAndRemoveTask() }
        if (call == null) return
        var keys by remember { mutableStateOf(false) }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
        val ringing = Current.state == Call.STATE_RINGING
        LaunchedEffect(ringing) {
            if (ringing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val locked = remember(call) { getSystemService(KeyguardManager::class.java).isKeyguardLocked }
        val person = remember(call) { lookup(call.details.handle?.schemeSpecificPart.orEmpty()) }
        val image = rememberPhoto(x().getString("p" + key(call.details.handle?.schemeSpecificPart.orEmpty()), null) ?: Prefs.background.ifEmpty { person.second })
        val status = when (Current.state) {
            Call.STATE_RINGING -> "مكالمة واردة"
            Call.STATE_ACTIVE -> DateUtils.formatElapsedTime(((now - call.details.connectTimeMillis) / 1000).coerceAtLeast(0))
            Call.STATE_HOLDING -> "قيد الانتظار"
            else -> "جارٍ الاتصال…"
        }
        Proximity(!ringing && Current.route != CallAudioState.ROUTE_SPEAKER)
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().capture(backdrop).background(Brush.verticalGradient(listOf(Color(0xFF3A3F5C), Color(0xFF0B0B12))))) {
                if (image != null) {
                    Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .4f)))
                }
                }
                Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp).animateContentSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(person.first, person.second, 110.dp)
                    Text(status)
                    Text(person.first, fontSize = 36.sp)
                    Spacer(Modifier.weight(1f))
                    if (ringing) Replies(call)
                    if (!ringing) Routes(call)
                    if (ringing && locked) {
                        Round(Icons.Rounded.CallEnd, "رفض", Red) { call.reject(false, null) }
                        Spacer(Modifier.height(24.dp))
                        SlideToAnswer { call.answer(VideoProfile.STATE_AUDIO_ONLY) }
                    } else if (ringing) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                            Round(Icons.Rounded.CallEnd, "رفض", Red) { call.reject(false, null) }
                            Round(Icons.Rounded.Call, "رد", Green) { call.answer(VideoProfile.STATE_AUDIO_ONLY) }
                        }
                    } else {
                        if (keys) Pad { call.playDtmfTone(it); call.stopDtmfTone() }
                        else Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                            Round(Icons.Rounded.MicOff, "كتم", if (Current.muted) Blue else Color.White.copy(alpha = .18f)) { Current.service?.setMuted(!Current.muted) }
                            Round(Icons.Rounded.Pause, "انتظار", if (Current.state == Call.STATE_HOLDING) Blue else Color.White.copy(alpha = .18f)) {
                                if (Current.state == Call.STATE_HOLDING) call.unhold() else call.hold()
                            }
                        }
                        Spacer(Modifier.height(32.dp))
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                            Round(Icons.Rounded.Dialpad, "الأرقام") { keys = !keys }
                            Round(Icons.Rounded.CallEnd, "إنهاء", Red) { call.disconnect() }
                            Round(Icons.Rounded.FiberManualRecord, "تسجيل", if (Recorder.on) Red else Color.White.copy(alpha = .18f)) { Recorder.toggle(this@CallActivity) }
                        }
                    }
                }
            }
        }
    }
}
