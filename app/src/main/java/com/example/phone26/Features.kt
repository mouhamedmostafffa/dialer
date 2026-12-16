package com.example.phone26

import android.app.*
import androidx.compose.material3.AlertDialog
import android.content.*
import android.graphics.Bitmap
import android.hardware.*
import android.net.Uri
import android.os.PowerManager
import android.provider.CallLog
import android.telecom.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

object X {
    var accent by mutableIntStateOf(0xFF007AFF.toInt())
    var glass by mutableFloatStateOf(6f)
    var unknown by mutableStateOf(false)
    fun load(c: Context) { val p = c.x(); accent = p.getInt("accent", accent); glass = p.getFloat("glass", 6f); unknown = p.getBoolean("unknown", false) }
}
fun Context.x(): SharedPreferences = getSharedPreferences("x", 0)
fun key(n: String) = n.filter(Char::isDigit).takeLast(10)
fun Context.blocked(): Set<String> = x().getStringSet("blocked", emptySet())!!

fun Context.whatsapp(n: String) {
    var d = n.filter(Char::isDigit)
    if (d.startsWith("00")) d = d.drop(2) else if (d.startsWith("01")) d = "2$d"
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$d"))) }
}
fun Context.pasted() = getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString().orEmpty().filter { it in "0123456789+*#" }

fun Context.stats(): String = runCatching {
    var i = 0L; var o = 0L
    contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf("type", "duration"), null, null, null)?.use {
        while (it.moveToNext()) if (it.getInt(0) == 2) o += it.getLong(1) else i += it.getLong(1)
    }
    "وارد: ${i / 60} د • صادر: ${o / 60} د"
}.getOrDefault("")

fun group(l: List<Entry>): List<Entry> {
    val out = mutableListOf<Pair<Entry, Int>>()
    l.forEach { if (out.lastOrNull()?.first?.number == it.number) out[out.lastIndex] = out.last().first to out.last().second + 1 else out += it to 1 }
    return out.map { (e, n) -> if (n > 1) e.copy(info = "${e.info} ($n)") else e }
}

private fun vcard(e: Entry) = "BEGIN:VCARD\nVERSION:3.0\nFN:${e.name}\nTEL:${e.number}\nEND:VCARD\n"

private fun qr(text: String): Bitmap {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 512, 512,
        mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8"))
    return Bitmap.createBitmap(512, 512, Bitmap.Config.RGB_565).also { b -> for (i in 0 until 512) for (j in 0 until 512) b.setPixel(i, j, if (m[i, j]) -16777216 else -1) }
}

@Composable
fun Menu(e: Entry, close: () -> Unit, poster: () -> Unit, tone: () -> Unit) {
    val c = LocalContext.current
    var code by remember { mutableStateOf(false) }
    val isBlocked = key(e.number) in c.blocked()
    AlertDialog(close, { TextButton(close) { Text("إغلاق") } }, title = { Text(e.name) }, text = {
        Column {
            if (code) Image(remember { qr(vcard(e)).asImageBitmap() }, "QR", Modifier.fillMaxWidth().aspectRatio(1f))
            else {
                TextButton({ c.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", e.number, null))); close() }) { Text("رسالة") }
                TextButton({ c.x().edit().putStringSet("blocked", if (isBlocked) c.blocked() - key(e.number) else c.blocked() + key(e.number)).apply(); close() }) { Text(if (isBlocked) "إلغاء الحظر" else "حظر") }
                TextButton({ poster(); close() }) { Text("بوستر") }
                if (e.id > 0) TextButton({ tone(); close() }) { Text("نغمة") }
                TextButton({ code = true }) { Text("مشاركة QR") }
            }
        }
    })
}

@Composable
fun Backup(people: List<Entry>) {
    val c = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-vcard")) { u ->
        if (u != null) c.contentResolver.openOutputStream(u)?.use { it.write(people.joinToString("") { p -> vcard(p) }.toByteArray()) }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) runCatching { c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "text/x-vcard").addFlags(1)) }
    }
    Row(Modifier.padding(horizontal = 16.dp)) {
        TextButton({ save.launch("contacts.vcf") }) { Text("نسخ احتياطي") }
        TextButton({ open.launch(arrayOf("*/*")) }) { Text("استرجاع") }
    }
}

@Composable
fun Letters(list: List<Entry>, pad: PaddingValues, row: @Composable (Entry) -> Unit) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Row {
        LazyColumn(Modifier.weight(1f), state, pad) { items(list) { row(it) } }
        LazyColumn(Modifier.width(24.dp), contentPadding = pad) {
            items(list.map { it.name.take(1).uppercase() }.distinct()) { l ->
                Text(l, Modifier.clickable { scope.launch { state.scrollToItem(list.indexOfFirst { it.name.take(1).uppercase() == l }) } }.padding(4.dp), fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun More() {
    val c = LocalContext.current
    Row { Text("حظر الأرقام المخفية", Modifier.weight(1f)); Switch(X.unknown, { X.unknown = it; c.x().edit().putBoolean("unknown", it).apply() }) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0xFF007AFF, 0xFF34C759, 0xFFAF52DE, 0xFFFF9500).forEach { v ->
            Button({ X.accent = v.toInt(); c.x().edit().putInt("accent", X.accent).apply() }, colors = ButtonDefaults.buttonColors(androidx.compose.ui.graphics.Color(v))) {}
        }
    }
    Text("قوة الزجاج")
    Slider(X.glass, { X.glass = it; c.x().edit().putFloat("glass", it).apply() }, valueRange = 1f..30f)
}

@Composable
fun Proximity(on: Boolean) {
    val c = LocalContext.current
    DisposableEffect(on) {
        val lock = c.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "phone26:near")
        if (on) lock.acquire(3_600_000L)
        onDispose { if (lock.isHeld) lock.release() }
    }
}

@Suppress("DEPRECATION")
@Composable
fun Routes(call: Call) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("الأذن" to CallAudioState.ROUTE_WIRED_OR_EARPIECE, "بلوتوث" to CallAudioState.ROUTE_BLUETOOTH, "سبيكر" to CallAudioState.ROUTE_SPEAKER).forEach { (t, r) ->
            FilterChip(Current.route and r != 0, { Current.service?.setAudioRoute(r) }, { Text(t, color = androidx.compose.ui.graphics.Color.White) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = androidx.compose.ui.graphics.Color(X.accent)))
        }
    }
    if (Current.count > 1) Row {
        TextButton({ Current.service?.calls?.firstOrNull { it.state == Call.STATE_HOLDING }?.unhold() }) { Text("تبديل") }
        TextButton({ call.conferenceableCalls.firstOrNull()?.let { call.conference(it) } ?: call.mergeConference() }) { Text("دمج") }
    }
}

@Composable
fun Replies(call: Call) {
    val c = LocalContext.current
    listOf("مشغول، هكلمك بعدين", "في الطريق").forEach { m -> TextButton({ call.reject(true, m) }) { Text(m) } }
    Row {
        val n = call.details.handle?.schemeSpecificPart.orEmpty()
        TextButton({ c.remind(n, System.currentTimeMillis() + 3_600_000); call.reject(false, null) }) { Text("فكرني بعد ساعة") }
        TextButton({
            val t = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 21); set(java.util.Calendar.MINUTE, 0) }
            if (t.timeInMillis < System.currentTimeMillis()) t.add(java.util.Calendar.DATE, 1)
            c.remind(n, t.timeInMillis); call.reject(false, null)
        }) { Text("بالليل") }
    }
}

fun Context.remind(n: String, at: Long) {
    val p = PendingIntent.getBroadcast(this, n.hashCode(), Intent(this, Remind::class.java).putExtra("n", n), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
}

class Remind : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val n = i.getStringExtra("n").orEmpty()
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("remind", "تذكير", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, n.hashCode(), Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", n, null), c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        m.notify(n.hashCode(), Notification.Builder(c, "remind").setSmallIcon(android.R.drawable.sym_action_call).setContentTitle("اتصل بـ $n").setContentIntent(open).setAutoCancel(true).build())
    }
}

class Flip(private val c: Context) : SensorEventListener {
    private val sensors = c.getSystemService(SensorManager::class.java)
    private var active = false
    private var up = false
    fun set(on: Boolean) {
        if (on == active) return
        active = on; up = false
        if (on) sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_NORMAL)
        else sensors.unregisterListener(this)
    }
    override fun onSensorChanged(e: SensorEvent) {
        if (e.values[2] > 5) up = true
        if (up && e.values[2] < -8) { up = false; runCatching { c.getSystemService(TelecomManager::class.java).silenceRinger() } }
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
