package com.vikash.vaultcalls

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Violet = Color(0xFF7C5CFF)
private val Good = Color(0xFF22C55E)
private val Bad = Color(0xFFEF4444)
private val Muted = Color(0xFF9AA3C7)

@Composable
fun VaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Violet, onPrimary = Color.White, secondary = Color(0xFF22D3EE),
            background = Color(0xFF0B1020), surface = Color(0xFF141A33), surfaceVariant = Color(0xFF1B2347),
            onBackground = Color(0xFFE5E7F5), onSurface = Color(0xFFE5E7F5), onSurfaceVariant = Muted, error = Bad
        ), content = content
    )
}

private val REQUIRED: Array<String> = buildList {
    add(Manifest.permission.READ_CONTACTS); add(Manifest.permission.CALL_PHONE)
    add(Manifest.permission.READ_PHONE_STATE); add(Manifest.permission.READ_CALL_LOG)
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

private fun permsOk(c: Context) = REQUIRED.all { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED }

@Composable
fun AppRoot() {
    var tab by remember { mutableIntStateOf(0) }
    val items: List<Pair<String, ImageVector>> = listOf(
        "Home" to Icons.Filled.Home, "Contacts" to Icons.Filled.Person, "Calls" to Icons.Filled.Call, "Settings" to Icons.Filled.Settings
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                items.forEachIndexed { i, (t, ic) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(ic, t) }, label = { Text(t) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> HomeScreen { tab = 3 }
                1 -> ContactsScreen()
                2 -> CallsScreen()
                else -> SettingsScreen()
            }
        }
    }
}

@Composable
private fun Title(text: String, sub: String? = null) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        if (sub != null) Text(sub, color = Muted, fontSize = 13.sp)
    }
}

// ------------------------------------------------------------------ Home
@Composable
fun HomeScreen(goSettings: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { AppState.helperRunning = withContext(Dispatchers.IO) { RecorderClient.ping(ctx) } >= 0; tick++; delay(1500) } }
    val perms = remember(tick) { permsOk(ctx) }
    val serverOk = remember(tick) { Prefs.server(ctx).isNotEmpty() && Prefs.token(ctx).isNotEmpty() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    var showPair by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    if (showPair) AlertDialog(onDismissRequest = { showPair = false }, title = { Text("Helper pairing (sirf ek baar)") },
        text = { Text("1. Phone Wi-Fi se connected ho.\n2. Settings > Developer options > Wireless debugging ON karein.\n3. 'Pair device with pairing code' dabayein. Wo dialog khula rehne dein.\n4. Notification shade kheenchein: 'Pairing code likhein' mein wo 6 digit code type karein.") },
        confirmButton = { TextButton(onClick = {
            showPair = false
            AdbHelper.startDiscovery(ctx)
            AdbHelper.postPairNotification(ctx, "Pairing dialog kholein, phir yahan code likhein", true)
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { Text("Shuru karein") } },
        dismissButton = { TextButton(onClick = { showPair = false }) { Text("Cancel") } })

    Column(Modifier.fillMaxSize()) {
        Title("Vault Calls", "Calls record karke apne server par bhejta hai")
        LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = if (AppState.monitoring) Violet.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp)) {
                    Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (AppState.recording) "● Recording chal rahi hai" else if (AppState.monitoring) "Auto-record ON" else "Auto-record OFF",
                                fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                            Text(if (AppState.monitoring) "Har incoming/outgoing call record hogi" else "Chalu karne ke liye switch dabayein",
                                color = Muted, fontSize = 13.sp)
                        }
                        Switch(checked = AppState.monitoring, onCheckedChange = { on ->
                            if (on) {
                                if (!permsOk(ctx)) launcher.launch(REQUIRED)
                                else { Prefs.setAuto(ctx, true); ContextCompat.startForegroundService(ctx, Intent(ctx, CallMonitorService::class.java)) }
                            } else {
                                Prefs.setAuto(ctx, false)
                                ctx.startService(Intent(ctx, CallMonitorService::class.java).putExtra("stop", true))
                            }
                        })
                    }
                }
            }
            item { Text("Setup", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp)) }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        StepRow("Permissions", "Contacts, Phone, Call log, Notifications", perms, "Allow") { launcher.launch(REQUIRED) }
                        StepRow("Phone helper",
                            when {
                                AppState.helperRunning -> "Chal raha hai, call audio capture ke liye ready"
                                starting -> "Start ho raha hai..."
                                Prefs.paired(ctx) -> "Band hai. Wi-Fi + Wireless debugging ON karke Start dabayein"
                                else -> "Ek baar pairing chahiye (Wireless debugging se)"
                            } + (if (AppState.adbStatus.isNotEmpty() && !AppState.helperRunning) "\n" + AppState.adbStatus else ""),
                            AppState.helperRunning, if (Prefs.paired(ctx)) "Start" else "Pair") {
                            if (Prefs.paired(ctx)) {
                                starting = true; AppState.adbStatus = ""
                                scope.launch { val e = withContext(Dispatchers.IO) { AdbHelper.startHelper(ctx) }; AppState.adbStatus = e; starting = false }
                            } else showPair = true
                        }
                        val unrestricted = remember(tick) { ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }
                        StepRow("Battery", "Unrestricted rakhein (Xiaomi par App info mein Autostart bhi ON)", unrestricted, "Allow") {
                            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
                        }
                        StepRow("Server", if (serverOk) Prefs.server(ctx) else "Server URL aur token daalein", serverOk, "Set up") { goSettings() }
                    }
                }
            }
            val waiting = if (tick >= 0) Uploads.pending(ctx) else 0
            if (waiting > 0) item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("$waiting recording upload hona baaki", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { Uploads.sweep(ctx) }) { Text("Retry") }
                }
            }
            if (AppState.last.isNotEmpty()) item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Last call", color = Muted, fontSize = 12.sp)
                        Text(AppState.last, fontSize = 14.sp)
                    }
                }
            }
            item {
                var sent by remember { mutableStateOf("") }
                OutlinedButton(onClick = {
                    sent = "Bhej rahe hain..."
                    scope.launch { val e = withContext(Dispatchers.IO) { Report.send(ctx) }; sent = if (e.isEmpty()) "✓ Report server par gayi" else "✗ $e" }
                }) { Text("Send report") }
                if (sent.isNotEmpty()) Text(sent, color = Muted, fontSize = 12.sp)
            }
            item {
                Text("Samne wale ki sahmati ke bina call record karna theek nahi hai. Server abhi HTTP par hai, HTTPS lagana baaki hai.",
                    color = Muted, fontSize = 12.sp, modifier = Modifier.padding(4.dp))
            }
        }
    }
}

@Composable
private fun StepRow(title: String, sub: String, ok: Boolean, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, tint = if (ok) Good else Color(0xFFF59E0B))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
        if (!ok) TextButton(onClick = onClick) { Text(action) }
    }
}

// ------------------------------------------------------------------ Contacts
private data class Contact(val name: String, val number: String)

@Composable
fun ContactsScreen() {
    val ctx = LocalContext.current
    var all by remember { mutableStateOf(listOf<Contact>()) }
    var q by remember { mutableStateOf("") }
    val granted = permsOk(ctx)
    LaunchedEffect(granted) {
        if (!granted) return@LaunchedEffect
        all = withContext(Dispatchers.IO) {
            val out = LinkedHashMap<String, Contact>()
            ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC")?.use {
                while (it.moveToNext()) {
                    val n = it.getString(1) ?: continue
                    out.putIfAbsent(n.filter { c -> c.isDigit() }.takeLast(10), Contact(it.getString(0) ?: n, n))
                }
            }
            out.values.toList()
        }
    }
    val shown = remember(all, q) { val k = q.trim().lowercase(); if (k.isEmpty()) all else all.filter { it.name.lowercase().contains(k) || it.number.contains(k) } }

    Column(Modifier.fillMaxSize()) {
        Title("Contacts", "${all.size} contacts")
        OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Naam ya number search karein") },
            leadingIcon = { Icon(Icons.Filled.Search, null) }, shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        if (!granted) Text("Home tab mein permissions allow karein.", color = Muted, modifier = Modifier.padding(20.dp))
        LazyColumn(Modifier.padding(top = 8.dp)) {
            items(shown) { c ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(Violet.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
                        Text(c.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) { Text(c.name, fontWeight = FontWeight.Medium); Text(c.number, color = Muted, fontSize = 13.sp) }
                    IconButton(onClick = {
                        Prefs.setPending(ctx, c.name, c.number)
                        ctx.startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(c.number))))
                    }) { Icon(Icons.Filled.Call, "Call", tint = Good) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Calls
private fun fmtDur(s: Int) = "%d:%02d".format(s / 60, s % 60)
private fun fmtTime(t: Double) = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date((t * 1000).toLong()))

@Composable
fun CallsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf(listOf<CallItem>()) }
    var msg by remember { mutableStateOf("Loading...") }
    var playing by remember { mutableIntStateOf(-1) }
    var confirmDel by remember { mutableStateOf<CallItem?>(null) }
    val player = remember { arrayOf<MediaPlayer?>(null) }

    fun stopPlay() { try { player[0]?.release() } catch (_: Exception) {}; player[0] = null; playing = -1 }
    fun load() = scope.launch {
        msg = "Loading..."
        val r = try { withContext(Dispatchers.IO) { Api.calls(ctx) } } catch (e: Exception) { -1 to emptyList() }
        items = r.second
        msg = when { r.first == 200 && r.second.isEmpty() -> "Abhi koi call record nahi hai"; r.first == 200 -> ""
            r.first == 401 -> "Token galat hai. Settings mein check karein"; r.first == -1 -> "Server tak nahi pahunch paaya"; else -> "Error ${r.first}" }
    }
    LaunchedEffect(Unit) { load() }
    DisposableEffect(Unit) { onDispose { stopPlay() } }

    fun play(c: CallItem) {
        stopPlay()
        val url = Prefs.server(ctx) + (c.recording ?: return)
        try {
            val mp = MediaPlayer()
            mp.setDataSource(ctx, Uri.parse(url), mapOf("Authorization" to "Bearer " + Prefs.token(ctx)))
            mp.setOnPreparedListener { it.start() }
            mp.setOnCompletionListener { stopPlay() }
            mp.setOnErrorListener { _, _, _ -> stopPlay(); true }
            mp.prepareAsync(); player[0] = mp; playing = c.id
        } catch (_: Exception) { stopPlay() }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Title("Calls", "${items.size} recordings") }
            IconButton(onClick = { load() }) { Icon(Icons.Filled.Refresh, "Refresh") }
        }
        if (msg.isNotEmpty()) Text(msg, color = Muted, modifier = Modifier.padding(20.dp))
        LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items) { c ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(if (c.direction == "incoming") Color(0xFF22D3EE).copy(alpha = 0.25f) else Violet.copy(alpha = 0.3f)),
                            contentAlignment = Alignment.Center) { Text(if (c.direction == "incoming") "↙" else "↗", fontSize = 18.sp) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name.ifEmpty { c.number }, fontWeight = FontWeight.Medium)
                            Text((if (c.name.isNotEmpty()) c.number + " · " else "") + fmtTime(c.started) + " · " + fmtDur(c.duration), color = Muted, fontSize = 12.sp)
                            if (c.notes.isNotEmpty()) Text(c.notes, fontSize = 12.sp, maxLines = 2)
                        }
                        if (c.recording != null) IconButton(onClick = { if (playing == c.id) stopPlay() else play(c) }) {
                            Icon(if (playing == c.id) Icons.Filled.Close else Icons.Filled.PlayArrow, "Play", tint = Violet)
                        }
                        IconButton(onClick = { confirmDel = c }) { Icon(Icons.Filled.Delete, "Delete", tint = Muted) }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    confirmDel?.let { c ->
        AlertDialog(onDismissRequest = { confirmDel = null }, title = { Text("Delete?") },
            text = { Text("Ye call record aur recording server se hat jayegi.") },
            confirmButton = { TextButton(onClick = {
                confirmDel = null
                scope.launch { withContext(Dispatchers.IO) { try { Api.request(ctx, "DELETE", "/vault/api/calls/${c.id}") } catch (_: Exception) {} }; load() }
            }) { Text("Delete", color = Bad) } },
            dismissButton = { TextButton(onClick = { confirmDel = null }) { Text("Cancel") } })
    }
}

// ------------------------------------------------------------------ Settings
@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(Prefs.server(ctx)) }
    var token by remember { mutableStateOf(Prefs.token(ctx)) }
    var status by remember { mutableStateOf("") }
    var source by remember { mutableIntStateOf(Prefs.source(ctx)) }

    LazyColumn(Modifier.fillMaxSize()) {
        item { Title("Settings") }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Server", color = Muted, fontSize = 13.sp)
                OutlinedTextField(url, { url = it }, label = { Text("Server URL") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(token, { token = it }, label = { Text("App token (Vault > Profile)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { Prefs.save(ctx, url, token); Uploads.sweep(ctx); status = "Saved" }) { Text("Save") }
                    OutlinedButton(onClick = {
                        Prefs.save(ctx, url, token); status = "Testing..."
                        scope.launch {
                            val code = try { withContext(Dispatchers.IO) { Api.request(ctx, "GET", "/vault/api/calls?limit=1").first } } catch (e: Exception) { -1 }
                            status = when (code) { 200 -> "✓ Connected"; 401 -> "✗ Token galat hai"; -1 -> "✗ Server tak nahi pahunch paaya"; else -> "✗ Error $code" }
                        }
                    }) { Text("Test connection") }
                }
                if (status.isNotEmpty()) Text(status, color = if (status.startsWith("✓") || status == "Saved") Good else if (status == "Testing...") Muted else Bad)
            }
        }
        item {
            Column(Modifier.padding(16.dp)) {
                Text("Audio source", color = Muted, fontSize = 13.sp)
                listOf(4 to "Dono taraf (VOICE_CALL)", RecorderServer.SOURCE_MIX to "Dono taraf, alag capture karke mix", 3 to "Sirf samne wala (VOICE_DOWNLINK)", 2 to "Sirf aap (VOICE_UPLINK)", 1 to "Microphone (speaker par call)").forEach { (v, label) ->
                    Row(Modifier.fillMaxWidth().selectable(selected = source == v, onClick = { source = v; Prefs.setSource(ctx, v) }).padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = source == v, onClick = { source = v; Prefs.setSource(ctx, v) })
                        Text(label)
                    }
                }
                Text("Agar recording khamosh aaye to dusra source try karein.", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) { Text("Battery optimisation settings") }
            }
        }
    }
}
