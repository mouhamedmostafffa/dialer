package com.example.phone26

import android.Manifest.permission.*
import android.app.role.RoleManager
import android.content.*
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.TelecomManager
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

data class Entry(val name: String, val number: String, val info: String = "", val missed: Boolean = false, val star: Boolean = false, val photo: String? = null, val id: Long = 0)
val Blue get() = Color(X.accent)
val Green = Color(0xFF34C759)
val Red = Color(0xFFFF3B30)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val colors = if (Prefs.theme == 2 || (Prefs.theme == 0 && isSystemInDarkTheme())) darkColorScheme(primary = Blue, background = Color.Black, surface = Color(0xFF1C1C1E))
        else lightColorScheme(primary = Blue, background = Color(0xFFF2F2F7), surface = Color.White)
    MaterialTheme(colors) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(Modifier.fillMaxSize(), color = colors.background, content = content)
        }
    }
}

@Composable
fun Pad(onKey: (Char) -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            listOf("123", "456", "789", "*0#").forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.padding(5.dp)) {
                    row.forEach { c ->
                        Box(Modifier.size(72.dp).bounce { onKey(c) }.clip(CircleShape).background(Color.Gray.copy(alpha = .22f)).rim(CircleShape), Alignment.Center) { Text("$c", fontSize = 32.sp) }
                    }
                }
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    private var sel by mutableStateOf<Entry?>(null)
    private var target: Entry? = null
    private val poster = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> val e = target
        if (u != null && e != null) { contentResolver.takePersistableUriPermission(u, 1); x().edit().putString("p" + key(e.number), u.toString()).apply() } }
    private val tone = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> val e = target
        @Suppress("DEPRECATION") val u = r.data?.getParcelableExtra<Uri>(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (u != null && e != null) runCatching { contentResolver.update(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, e.id),
            ContentValues().apply { put(ContactsContract.Contacts.CUSTOM_RINGTONE, u.toString()) }, null, null) } }

    private var refresh by mutableIntStateOf(0)
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh++ }

    override fun onResume() { super.onResume(); refresh++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.load(this)
        ask.launch(arrayOf(CALL_PHONE, READ_CALL_LOG, WRITE_CALL_LOG, READ_CONTACTS, WRITE_CONTACTS, READ_PHONE_STATE, RECORD_AUDIO, "android.permission.POST_NOTIFICATIONS"))
        val start = intent?.data?.schemeSpecificPart.orEmpty()
        setContent { AppTheme { Home(start) } }
    }

    private fun call(number: String) {
        if (checkSelfPermission(CALL_PHONE) != 0) { ask.launch(arrayOf(CALL_PHONE)); return }
        getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), null)
    }

    private fun recents(): List<Entry> = runCatching {
        val out = mutableListOf<Entry>()
        contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf("name", "number", "type", "date"), null, null, "date DESC")?.use {
            while (it.moveToNext() && out.size < 200) {
                val number = it.getString(1).orEmpty()
                val type = it.getInt(2)
                val kind = when (type) { 2 -> "صادرة"; 3 -> "فائتة"; 5 -> "مرفوضة"; else -> "واردة" }
                out += Entry(it.getString(0) ?: number, number, "$kind • ${DateUtils.getRelativeTimeSpanString(it.getLong(3))}", type == 3)
            }
        }
        out
    }.getOrDefault(emptyList())

    private fun contacts(): List<Entry> = runCatching {
        val out = mutableListOf<Entry>()
        contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.STARRED, Phone.PHOTO_URI, Phone.CONTACT_ID), null, null, Phone.DISPLAY_NAME)?.use {
            while (it.moveToNext()) out += Entry(it.getString(0).orEmpty(), it.getString(1).orEmpty(), it.getString(1).orEmpty(), star = it.getInt(2) == 1, photo = it.getString(3), id = it.getLong(4))
        }
        out.distinctBy { it.name + it.number.filter(Char::isDigit) }
    }.getOrDefault(emptyList())

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Person(e: Entry) {
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = { call(e.number) }, onLongClick = { sel = e }).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(e.name, e.photo, 44.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(e.name, fontWeight = FontWeight.SemiBold, color = if (e.missed) Red else MaterialTheme.colorScheme.onBackground)
                Text(e.info, fontSize = 13.sp, color = Color.Gray)
            }
            IconButton({ whatsapp(e.number) }) { Icon(Icons.Rounded.Chat, "واتساب", tint = Green) }
            if (e.id > 0) IconButton({ edit(e.id) }) { Icon(Icons.Rounded.Edit, "تعديل", tint = Blue) }
            Icon(Icons.Rounded.Call, "اتصال", tint = Blue)
        }
    }

    private fun edit(id: Long) = startActivity(Intent(Intent.ACTION_EDIT)
        .setDataAndType(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), ContactsContract.Contacts.CONTENT_ITEM_TYPE)
        .putExtra("finishActivityOnSaveCompleted", true))

    private fun add(number: String) = startActivity(Intent(Intent.ACTION_INSERT).setType(ContactsContract.Contacts.CONTENT_TYPE).putExtra("phone", number))

    @Composable
    private fun Home(start: String) {
        var tab by remember { mutableIntStateOf(if (start.isEmpty()) 0 else 2) }
        var number by remember { mutableStateOf(start) }
        var query by remember { mutableStateOf("") }
        var kind by remember { mutableStateOf("الكل") }
        var find by remember { mutableStateOf("") }
        val people = remember(refresh, Prefs.lastFirst) { contacts().let { list -> if (Prefs.lastFirst) list.sortedBy { it.name.substringAfterLast(' ') } else list } }
        val log = remember(refresh, people) { recents().map { r -> people.firstOrNull { it.name == r.name }?.let { r.copy(photo = it.photo, id = it.id) } ?: r } }
        val roles = getSystemService(RoleManager::class.java)
        val isDefault = remember(refresh) { roles.isRoleHeld(RoleManager.ROLE_DIALER) }
        val backdrop = rememberGraphicsLayer()
        val notes = getSystemService(android.app.NotificationManager::class.java)
        val blocked = remember(refresh) { !notes.areNotificationsEnabled() || (android.os.Build.VERSION.SDK_INT >= 34 && !notes.canUseFullScreenIntent()) }
        val colors = MaterialTheme.colorScheme
        val bottom = PaddingValues(bottom = 110.dp)

        sel?.let { e -> Menu(e, { sel = null },
            { target = e; poster.launch(arrayOf("image/*")) },
            { target = e; tone.launch(Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)) }) }
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().capture(backdrop).background(colors.background).systemBarsPadding()) {
                if (!isDefault) Button({ role.launch(roles.createRequestRoleIntent(RoleManager.ROLE_DIALER)) },
                    Modifier.fillMaxWidth().padding(12.dp)) { Text("اجعله تطبيق الهاتف الافتراضي") }
                if (blocked) Button({
                    val action = if (!notes.areNotificationsEnabled()) android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
                        else android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT
                    startActivity(Intent(action).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                        .apply { if (action == android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT) data = Uri.parse("package:$packageName") })
                }, Modifier.fillMaxWidth().padding(12.dp)) { Text("اسمح بظهور المكالمات الواردة") }
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(listOf("المكالمات", "جهات الاتصال", "لوحة المفاتيح", "الإعدادات")[tab], Modifier.weight(1f), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    if (tab == 1) IconButton({ add("") }) { Icon(Icons.Rounded.Add, "إضافة", tint = Blue) }
                }
                AnimatedContent(tab, Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = { (fadeIn() + scaleIn(initialScale = .95f)) togetherWith fadeOut() }, label = "tab") { page ->
                    when (page) {
                        0 -> LazyColumn(contentPadding = bottom) {
                            item {
                                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(listOf("الكل", "واردة", "صادرة", "فائتة", "مرفوضة")) { k -> FilterChip(kind == k, { kind = k }, { Text(k) }) }
                                }
                                OutlinedTextField(find, { find = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text("بحث") }, singleLine = true)
                                Text(remember(refresh) { stats() }, Modifier.padding(horizontal = 16.dp), color = Color.Gray)
                                LazyRow(contentPadding = PaddingValues(12.dp)) {
                                    items(people.filter { it.star }) { f ->
                                        Column(Modifier.width(80.dp).bounce { call(f.number) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                            Avatar(f.name, f.photo, 62.dp)
                                            Text(f.name, maxLines = 1, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                            items(group(log.filter { (kind == "الكل" || it.info.startsWith(kind)) && (it.name.contains(find, true) || it.number.contains(find)) })) { Person(it) }
                        }
                        1 -> Column {
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                placeholder = { Text("بحث") }, shape = CircleShape, singleLine = true)
                            Backup(people)
                            Letters(people.filter { it.name.contains(query, true) || it.number.contains(query) }, bottom) { Person(it) }
                        }
                        2 -> Column(Modifier.fillMaxSize().padding(bottom = 90.dp), Arrangement.Bottom, Alignment.CenterHorizontally) {
                            val match = people.firstOrNull { number.length > 2 && it.number.filter(Char::isDigit).contains(number) }
                            if (match != null) Person(match)
                            Text(number, fontSize = 36.sp, maxLines = 1)
                            TextButton({ number = pasted() }) { Text("لصق") }
                            Pad { number += it }
                            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton({ add(number) }) { Icon(Icons.Rounded.PersonAdd, "إضافة") }
                                Box(Modifier.size(72.dp).bounce { if (number.isNotEmpty()) call(number) else number = log.firstOrNull()?.number.orEmpty() }
                                    .clip(CircleShape).background(Green).rim(CircleShape), Alignment.Center) { Icon(Icons.Rounded.Call, "اتصال", tint = Color.White) }
                                IconButton({ number = number.dropLast(1) }) { Icon(Icons.AutoMirrored.Rounded.Backspace, "مسح") }
                            }
                        }
                        else -> SettingsScreen()
                    }
                }
            }
            val shape = RoundedCornerShape(40.dp)
            BoxWithConstraints(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth().height(64.dp)
                .clip(shape).liquidGlass(backdrop, colors.surface.copy(alpha = .4f))
                .rim(shape).padding(6.dp)) {
                val w = maxWidth / 4
                val x by animateDpAsState(w * tab, spring(dampingRatio = .65f, stiffness = 400f), label = "pill")
                Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(shape).background(Color.Gray.copy(alpha = .25f)).rim(shape))
                Row(Modifier.fillMaxSize()) {
                    listOf(Icons.Rounded.History, Icons.Rounded.Person, Icons.Rounded.Dialpad, Icons.Rounded.Settings).forEachIndexed { i, icon ->
                        Box(Modifier.weight(1f).fillMaxHeight().bounce { tab = i }, Alignment.Center) { Icon(icon, null, tint = if (tab == i) Blue else Color.Gray) }
                    }
                }
            }
        }
    }
}
