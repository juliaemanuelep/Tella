package com.juliaemanuelep.tella

import android.os.Bundle
import android.content.Context
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore

private val Bg = Color(0xFF090C12)
private val Panel = Color(0xFF111722)
private val Panel2 = Color(0xFF151E2B)
private val Line = Color(0xFF263346)
private val Txt = Color(0xFFF3F6FB)
private val Muted = Color(0xFF8E9BAD)
private val Blue = Color(0xFF398BFF)
private val BlueDark = Color(0xFF16345A)

private fun updateReminderTitle(
    context: Context,
    titles: SnapshotStateList<TellaTitle>,
    original: TellaTitle,
    updated: TellaTitle,
    onUpdated: (TellaTitle) -> Unit
) {
    val index = titles.indexOfFirst { it.id == original.id }
    if (index >= 0) {
        titles[index] = updated
        onUpdated(updated)
        TellaReminderScheduler.schedule(context, updated)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(9, 12, 18)
        window.navigationBarColor = android.graphics.Color.rgb(12, 18, 29)
        val notificationPrefs = getSharedPreferences("tella_settings", Context.MODE_PRIVATE)
        ReleaseNotificationScheduler.schedule(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !notificationPrefs.getBoolean("notification_permission_requested", false)
        ) {
            notificationPrefs.edit().putBoolean("notification_permission_requested", true).apply()
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4102)
        }
        setContent { TellaApp() }
    }
}

@Composable
private fun TellaApp() {
    val context = LocalContext.current
    val titles = remember {
        mutableStateListOf<TellaTitle>().apply { addAll(loadTitles(context)) }
    }
    LaunchedEffect(titles) {
        snapshotFlow { titles.toList() }.collect { saveTitles(context, it) }
    }
    LaunchedEffect(Unit) {
        TellaReminderScheduler.syncAll(context, titles.toList())
    }
    var page by remember { mutableStateOf("series") }
    var releaseInfo by remember { mutableStateOf(loadReleaseInfo(context)) }
    LaunchedEffect(page) {
        if (page == "series") {
            releaseInfo = loadReleaseInfo(context)
            kotlinx.coroutines.delay(15000)
            releaseInfo = loadReleaseInfo(context)
        }
    }
    var seriesTab by remember { mutableStateOf("watching") }
    var movieTab by remember { mutableStateOf("planned") }
    var search by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var tmdbApiKey by remember { mutableStateOf(context.getSharedPreferences("tella_settings", Context.MODE_PRIVATE).getString("tmdb_api_key", "") ?: "") }
    var apiKeyDraft by remember { mutableStateOf(tmdbApiKey) }
    var notificationsEnabled by remember {
        mutableStateOf(context.getSharedPreferences("tella_settings", Context.MODE_PRIVATE).getBoolean("notifications_enabled", true))
    }
    var selected by remember { mutableStateOf<TellaTitle?>(null) }
    var statDetail by remember { mutableStateOf<String?>(null) }
    var editTarget by remember { mutableStateOf<TellaTitle?>(null) }
    var deleteTarget by remember { mutableStateOf<TellaTitle?>(null) }
    var editName by remember { mutableStateOf("") }
    var editYear by remember { mutableStateOf("") }
    var editGenre by remember { mutableStateOf("") }
    var editStatus by remember { mutableStateOf("planned") }
    var editSeason by remember { mutableStateOf("1") }
    var editEpisode by remember { mutableStateOf("1") }
    var editPending by remember { mutableStateOf("0") }
    var editRating by remember { mutableStateOf(0) }
    var newName by remember { mutableStateOf("") }
    var newType by remember { mutableStateOf("series") }
    var newGenre by remember { mutableStateOf("") }
    var newYear by remember { mutableStateOf("") }
    var pendingBackupImport by remember { mutableStateOf<List<TellaTitle>?>(null) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var firebaseUser by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser) }
    var syncStatus by remember { mutableStateOf("Entre com Google para ativar a sincronização.") }
    var syncReady by remember { mutableStateOf(false) }
    val auth = remember { FirebaseAuth.getInstance() }
    val firestore = remember { FirebaseFirestore.getInstance() }

    fun loadCloudLibrary(uid: String) {
        syncReady = false
        syncStatus = "Verificando biblioteca na nuvem..."
        firestore.collection("users").document(uid).collection("library").document("current")
            .get()
            .addOnSuccessListener { document ->
                if (document.exists()) {
                    val json = document.getString("backupJson")
                    if (!json.isNullOrBlank()) {
                        try {
                            val restored = parseBackupJson(json)
                            titles.clear()
                            titles.addAll(restored)
                            TellaReminderScheduler.syncAll(context, restored)
                            syncStatus = "Biblioteca sincronizada (" + restored.size + " títulos)."
                        } catch (_: Exception) {
                            syncStatus = "Backup na nuvem inválido. Os dados locais foram preservados."
                        }
                    } else {
                        syncStatus = "Documento na nuvem sem biblioteca. Mantidos os dados locais."
                    }
                } else {
                    firestore.collection("users").document(uid).collection("library").document("current")
                        .set(mapOf("backupJson" to createBackupJson(titles.toList()), "updatedAt" to System.currentTimeMillis()))
                        .addOnSuccessListener { syncStatus = "Biblioteca enviada para a nuvem." }
                        .addOnFailureListener { syncStatus = "Falha ao enviar biblioteca: " + it.localizedMessage }
                }
                syncReady = true
            }
            .addOnFailureListener {
                syncStatus = "Não foi possível acessar a nuvem: " + it.localizedMessage
                syncReady = false
            }
    }

    val googleSignInLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            try {
                val account = GoogleSignIn.getSignedInAccountFromIntent(result.data).getResult(ApiException::class.java)
                val credential = GoogleAuthProvider.getCredential(account.idToken, null)
                auth.signInWithCredential(credential).addOnSuccessListener { resultAuth ->
                    firebaseUser = resultAuth.user
                    resultAuth.user?.uid?.let { loadCloudLibrary(it) }
                }.addOnFailureListener { syncStatus = "Falha no login: " + it.localizedMessage }
            } catch (_: Exception) {
                syncStatus = "Login Google cancelado ou não concluído."
            }
        } else {
            syncStatus = "Login Google cancelado."
        }
    }

    LaunchedEffect(firebaseUser?.uid) {
        val uid = firebaseUser?.uid
        if (uid != null) loadCloudLibrary(uid)
        else { syncReady = false; syncStatus = "Entre com Google para ativar a sincronização." }
    }

    LaunchedEffect(firebaseUser?.uid, syncReady) {
        val uid = firebaseUser?.uid ?: return@LaunchedEffect
        if (!syncReady) return@LaunchedEffect
        snapshotFlow { titles.toList() }.collect { currentTitles ->
            firestore.collection("users").document(uid).collection("library").document("current")
                .set(mapOf("backupJson" to createBackupJson(currentTitles), "updatedAt" to System.currentTimeMillis()))
                .addOnFailureListener { syncStatus = "Erro ao sincronizar. Os dados locais continuam salvos." }
        }
    }

    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                val backup = createBackupJson(titles.toList())
                context.contentResolver.openOutputStream(uri)?.use { it.write(backup.toByteArray(Charsets.UTF_8)) }
                    ?: throw IllegalStateException("Não foi possível criar o arquivo.")
                backupMessage = "Backup exportado com ${titles.size} títulos."
            } catch (error: Exception) {
                backupMessage = "Não foi possível exportar o backup."
            }
        }
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalArgumentException("Não foi possível ler o arquivo.")
                pendingBackupImport = parseBackupJson(json)
            } catch (_: Exception) {
                backupMessage = "Arquivo inválido. Nenhum dado foi alterado."
            }
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, primary = Blue, onPrimary = Color(0xFF071426),
        onBackground = Txt, onSurface = Txt
    )) {
        Scaffold(
            containerColor = Bg,
            bottomBar = { BottomNavigationBar(page) { page = it; search = "" } }
        ) { padding ->
            Box(Modifier.fillMaxSize().background(Bg).padding(padding), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.fillMaxHeight().widthIn(max = 520.dp).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF0C121C), Bg)))) {
                    Header { apiKeyDraft = tmdbApiKey; showSettings = true }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 18.dp)) {
                        when (page) {
                            "series" -> SeriesScreen(titles, seriesTab, releaseInfo, { seriesTab = it }, { selected = it }, { id ->
                                val index = titles.indexOfFirst { it.id == id }
                                if (index >= 0) {
                                    val old = titles[index]
                                    titles[index] = old.copy(episode = old.episode + 1, watched = old.watched + 1, pending = (old.pending - 1).coerceAtLeast(0))
                                }
                            }) { showAdd = true }
                            "movies" -> MoviesScreen(titles, movieTab, { movieTab = it }, { selected = it }) { showAdd = true }
                            "discover" -> DiscoverScreen(titles, search, { search = it }, tmdbApiKey, { selected = it }, { showAdd = true }) { result ->
                                val alreadyExists = titles.any { it.catalogId == result.id && it.catalogSource == result.source } ||
                                    (result.source == "tvmaze" && titles.any { it.type == "series" && it.catalogId == result.id && it.catalogSource.isBlank() })
                                if (!alreadyExists) {
                                    titles.add(TellaTitle(
                                        id = (titles.maxOfOrNull { it.id } ?: 0) + 1,
                                        name = result.name, year = result.year, genre = result.genres,
                                        type = result.type, status = "planned", posterUrl = result.posterUrl,
                                        summary = result.summary, catalogId = result.id, catalogSource = result.source
                                    ))
                                }
                                page = if (result.type == "series") "series" else "movies"
                            }
                            else -> ProfileScreen(titles, { statDetail = it }, { apiKeyDraft = tmdbApiKey; showSettings = true }, { selected = it })
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = Panel,
            title = { Text("Adicionar título", color = Txt, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(newType == "series", { newType = "series" }, label = { Text("Série") })
                        FilterChip(newType == "movie", { newType = "movie" }, label = { Text("Filme") })
                    }
                    OutlinedTextField(newName, { newName = it }, label = { Text("Nome") }, singleLine = true)
                    OutlinedTextField(newYear, { newYear = it }, label = { Text("Ano") }, singleLine = true)
                    OutlinedTextField(newGenre, { newGenre = it }, label = { Text("Gênero") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) {
                        titles.add(TellaTitle((titles.maxOfOrNull { it.id } ?: 0) + 1, newName.trim(), newYear.toIntOrNull() ?: 0, newGenre.trim(), newType, if (newType == "series") "watching" else "planned"))
                        page = if (newType == "series") "series" else "movies"
                        showAdd = false; newName = ""; newGenre = ""; newYear = ""
                    }
                }) { Text("Salvar", color = Blue) }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancelar", color = Muted) } }
        )
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false }, containerColor = Panel,
            title = { Text("Configurações", color = Txt, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("SUA CONTA", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    if (firebaseUser == null) {
                        Text("Entre com sua conta Google para manter sua biblioteca sincronizada entre dispositivos.", color = Muted, fontSize = 11.sp)
                        OutlinedButton(onClick = {
                            val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                                .requestIdToken(context.getString(R.string.default_web_client_id))
                                .requestEmail()
                                .build()
                            googleSignInLauncher.launch(GoogleSignIn.getClient(context, options).signInIntent)
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("Entrar com Google", color = Blue)
                        }
                    } else {
                        Text(firebaseUser?.displayName ?: firebaseUser?.email ?: "Conta Google conectada", color = Txt, fontSize = 13.sp)
                        Text(syncStatus, color = Muted, fontSize = 11.sp)
                        OutlinedButton(onClick = {
                            auth.signOut()
                            GoogleSignIn.getClient(context, GoogleSignInOptions.DEFAULT_SIGN_IN).signOut()
                            firebaseUser = null
                            syncReady = false
                        }, modifier = Modifier.fillMaxWidth()) { Text("Sair da conta", color = Blue) }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text("Notificações diárias", color = Txt, fontSize = 13.sp)
                            Text("Estreias e novos episódios", color = Muted, fontSize = 11.sp)
                        }
                        Switch(
                            checked = notificationsEnabled,
                            onCheckedChange = { enabled ->
                                notificationsEnabled = enabled
                                context.getSharedPreferences("tella_settings", Context.MODE_PRIVATE)
                                    .edit().putBoolean("notifications_enabled", enabled).apply()
                                if (enabled) ReleaseNotificationScheduler.schedule(context)
                                else ReleaseNotificationScheduler.cancel(context)
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Blue, checkedTrackColor = BlueDark)
                        )
                    }
                    SettingsRow("Aparência", "Tema escuro")
                    SettingsRow("Privacidade", "Biblioteca pessoal")
                    Text("BACKUP DA BIBLIOTECA", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text("Salve suas séries e filmes em um arquivo JSON ou restaure uma cópia anterior.", color = Muted, fontSize = 11.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { exportBackup.launch("tella-backup.json") }, modifier = Modifier.weight(1f)) {
                            Text("Exportar", color = Blue)
                        }
                        OutlinedButton(onClick = { importBackup.launch(arrayOf("application/json", "text/*")) }, modifier = Modifier.weight(1f)) {
                            Text("Importar", color = Blue)
                        }
                    }
                    Divider(color = Line)
                    Text("ATUALIZAÇÕES", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    TellaUpdateCheck()
                    Divider(color = Line)
                    Text("CATÁLOGO DE FILMES", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    OutlinedTextField(apiKeyDraft, { apiKeyDraft = it.trim() }, modifier = Modifier.fillMaxWidth(), label = { Text("Chave da API TMDB") }, placeholder = { Text("Cole sua chave aqui") }, singleLine = true)
                    Text("A chave gratuita do TMDB habilita a busca de filmes com capas, ano, gêneros e sinopse.", color = Muted, fontSize = 11.sp)
                    Divider(color = Line)
                    Text("TELLA ${BuildConfig.VERSION_NAME}", color = Muted, fontSize = 11.sp)
                }
            },
            confirmButton = { TextButton(onClick = {
                tmdbApiKey = apiKeyDraft
                context.getSharedPreferences("tella_settings", Context.MODE_PRIVATE).edit().putString("tmdb_api_key", tmdbApiKey).apply()
                showSettings = false
            }) { Text("Salvar", color = Blue) } }
        )
    }

    pendingBackupImport?.let { imported ->
        AlertDialog(
            onDismissRequest = { pendingBackupImport = null },
            containerColor = Panel,
            title = { Text("Restaurar backup?", color = Txt, fontWeight = FontWeight.Bold) },
            text = { Text("O arquivo contém ${imported.size} títulos. A restauração substituirá toda a biblioteca atual. Essa ação não pode ser desfeita.", color = Muted) },
            confirmButton = {
                TextButton(onClick = {
                    titles.clear()
                    titles.addAll(imported)
                    TellaReminderScheduler.syncAll(context, imported)
                    pendingBackupImport = null
                    backupMessage = "Biblioteca restaurada com ${imported.size} títulos."
                }) { Text("Restaurar", color = Blue) }
            },
            dismissButton = { TextButton(onClick = { pendingBackupImport = null }) { Text("Cancelar", color = Muted) } }
        )
    }

    backupMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { backupMessage = null },
            containerColor = Panel,
            title = { Text("Backup", color = Txt, fontWeight = FontWeight.Bold) },
            text = { Text(message, color = Muted) },
            confirmButton = { TextButton(onClick = { backupMessage = null }) { Text("OK", color = Blue) } }
        )
    }

    selected?.let { item ->
        AlertDialog(
            onDismissRequest = { selected = null }, containerColor = Panel,
            title = { Text(item.name, color = Txt, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text((if (item.year > 0) item.year.toString() else "Ano não informado") + " · " + item.genre, color = Muted)
                    Text(if (item.type == "series") "Temporada " + item.season + " · Episódio " + item.episode else "Filme", color = Txt)
                    Text("Status: " + statusText(item.status), color = Blue)
                    if (item.type == "series") Text(item.pending.toString() + " episódios pendentes", color = Muted)
                    if (item.type == "series") {
                        val info = releaseInfo[item.id]
                        if (info == null) Text("Aguardando data de retorno do catálogo.", color = Muted, fontSize = 11.sp)
                        else {
                            releaseCountdownText(info)?.let { Text(it, color = Blue, fontSize = 12.sp) }
                            if (info.episodeName.isNotBlank()) Text("Próximo episódio: " + info.episodeName, color = Muted, fontSize = 11.sp)
                        }
                    }
                    if (item.type == "series") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("Avisos de novos episódios", color = Txt, fontSize = 12.sp)
                                Text(if (item.releaseAlertsEnabled) "Ativados para esta série" else "Desativados para esta série", color = Muted, fontSize = 10.sp)
                            }
                            Switch(
                                checked = item.releaseAlertsEnabled,
                                onCheckedChange = { enabled ->
                                    val index = titles.indexOfFirst { it.id == item.id }
                                    if (index >= 0) {
                                        titles[index] = item.copy(releaseAlertsEnabled = enabled)
                                        selected = titles[index]
                                    }
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = Blue, checkedTrackColor = BlueDark)
                            )
                        }
                        Divider(color = Line, modifier = Modifier.padding(vertical = 4.dp))
                        Text("LEMBRETE PERSONALIZADO", color = Blue, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            Text("Permita notificações do TELLA nas configurações do Android para receber este aviso.", color = Muted, fontSize = 10.sp)
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("Ativar lembrete", color = Txt, fontSize = 13.sp)
                                Text(
                                    when {
                                        !item.reminderEnabled -> "Desativado"
                                        item.reminderAtMillis - item.reminderLeadMinutes.toLong() * 60_000L <= System.currentTimeMillis() -> "Horário do lembrete já passou"
                                        else -> "Aviso programado"
                                    },
                                    color = Muted, fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = item.reminderEnabled,
                                onCheckedChange = { enabled ->
                                    val fireAt = item.reminderAtMillis - item.reminderLeadMinutes.toLong() * 60_000L
                                    if (enabled && (item.reminderAtMillis <= 0L || fireAt <= System.currentTimeMillis())) {
                                        Toast.makeText(context, "Escolha primeiro uma data e horário futuros.", Toast.LENGTH_SHORT).show()
                                    } else {
                                        updateReminderTitle(context, titles, item, item.copy(reminderEnabled = enabled)) { selected = it }
                                    }
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = Blue, checkedTrackColor = BlueDark)
                            )
                        }
                        val reminderDateText = if (item.reminderAtMillis > 0L)
                            SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", Locale("pt", "BR")).format(Date(item.reminderAtMillis))
                        else "Nenhuma data escolhida"
                        Text("Data e horário: $reminderDateText", color = Muted, fontSize = 12.sp)
                        OutlinedButton(
                            onClick = {
                                val initial = Calendar.getInstance().apply {
                                    if (item.reminderAtMillis > 0L) timeInMillis = item.reminderAtMillis
                                    else {
                                        add(Calendar.DAY_OF_YEAR, 1)
                                        set(Calendar.HOUR_OF_DAY, 9)
                                        set(Calendar.MINUTE, 0)
                                        set(Calendar.SECOND, 0)
                                        set(Calendar.MILLISECOND, 0)
                                    }
                                }
                                DatePickerDialog(
                                    context,
                                    { _, year, month, day ->
                                        val chosen = Calendar.getInstance().apply {
                                            set(Calendar.YEAR, year)
                                            set(Calendar.MONTH, month)
                                            set(Calendar.DAY_OF_MONTH, day)
                                            set(Calendar.HOUR_OF_DAY, initial.get(Calendar.HOUR_OF_DAY))
                                            set(Calendar.MINUTE, initial.get(Calendar.MINUTE))
                                            set(Calendar.SECOND, 0)
                                            set(Calendar.MILLISECOND, 0)
                                        }
                                        val now = Calendar.getInstance()
                                        if (year == now.get(Calendar.YEAR) && month == now.get(Calendar.MONTH) &&
                                            day == now.get(Calendar.DAY_OF_MONTH) && chosen.timeInMillis <= now.timeInMillis) {
                                            chosen.timeInMillis = now.timeInMillis + 2 * 60_000L
                                        }
                                        TimePickerDialog(
                                            context,
                                            { _, hour, minute ->
                                                chosen.set(Calendar.HOUR_OF_DAY, hour)
                                                chosen.set(Calendar.MINUTE, minute)
                                                val targetMillis = chosen.timeInMillis
                                                val fireAt = targetMillis - item.reminderLeadMinutes.toLong() * 60_000L
                                                if (fireAt <= System.currentTimeMillis()) {
                                                    Toast.makeText(context, "Escolha um horário com antecedência suficiente.", Toast.LENGTH_LONG).show()
                                                } else {
                                                    val updated = item.copy(reminderAtMillis = targetMillis, reminderEnabled = true)
                                                    updateReminderTitle(context, titles, item, updated) { selected = it }
                                                }
                                            },
                                            chosen.get(Calendar.HOUR_OF_DAY),
                                            chosen.get(Calendar.MINUTE),
                                            true
                                        ).show()
                                    },
                                    initial.get(Calendar.YEAR),
                                    initial.get(Calendar.MONTH),
                                    initial.get(Calendar.DAY_OF_MONTH)
                                ).apply { datePicker.minDate = System.currentTimeMillis() }.show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Escolher data e horário", color = Blue) }
                        Text("Avisar com antecedência", color = Txt, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        listOf(0 to "No horário escolhido", 60 to "1 hora antes", 1440 to "1 dia antes").forEach { (minutes, label) ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(
                                    selected = item.reminderLeadMinutes == minutes,
                                    onClick = {
                                        val fireAt = item.reminderAtMillis - minutes.toLong() * 60_000L
                                        if (item.reminderEnabled && fireAt <= System.currentTimeMillis()) {
                                            Toast.makeText(context, "Escolha uma data mais distante para esse aviso.", Toast.LENGTH_SHORT).show()
                                        } else {
                                            updateReminderTitle(context, titles, item, item.copy(reminderLeadMinutes = minutes)) { selected = it }
                                        }
                                    },
                                    colors = RadioButtonDefaults.colors(selectedColor = Blue)
                                )
                                Text(label, color = Muted, fontSize = 12.sp)
                            }
                        }
                        Text("O Android pode aplicar pequenos atrasos por economia de bateria.", color = Muted, fontSize = 10.sp)
                    }
                    if (item.rating > 0) Text("Avaliação: " + "★".repeat(item.rating), color = Color(0xFFF5C45B))
                    if (item.summary.isNotBlank()) Text(item.summary, color = Muted, fontSize = 12.sp)
                    TextButton(onClick = {
                        val index = titles.indexOfFirst { it.id == item.id }
                        if (index >= 0) {
                            val current = titles[index]
                            val statuses = if (item.type == "series") listOf("watching", "paused", "completed", "planned") else listOf("planned", "completed")
                            val next = statuses[(statuses.indexOf(current.status).coerceAtLeast(0) + 1) % statuses.size]
                            titles[index] = current.copy(status = next)
                            selected = titles[index]
                        }
                    }) { Text("Alterar status", color = Blue) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val index = titles.indexOfFirst { it.id == item.id }
                    if (index >= 0) {
                        val old = titles[index]
                        titles[index] = if (item.type == "series") old.copy(episode = old.episode + 1, watched = old.watched + 1, pending = (old.pending - 1).coerceAtLeast(0)) else old.copy(status = "completed")
                    }
                    selected = null
                }) { Text(if (item.type == "series") "Avançar episódio" else "Marcar assistido", color = Blue) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        editTarget = item
                        editName = item.name
                        editYear = if (item.year > 0) item.year.toString() else ""
                        editGenre = item.genre
                        editStatus = item.status
                        editSeason = item.season.toString()
                        editEpisode = item.episode.toString()
                        editPending = item.pending.toString()
                        editRating = item.rating
                        selected = null
                    }) { Text("Editar", color = Blue) }
                    TextButton(onClick = { deleteTarget = item; selected = null }) { Text("Excluir", color = Color(0xFFFF7777)) }
                    TextButton(onClick = { selected = null }) { Text("Fechar", color = Muted) }
                }
            }
        )
    }

    editTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { editTarget = null }, containerColor = Panel,
            title = { Text("Editar título", color = Txt, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editName, { editName = it }, label = { Text("Nome") }, singleLine = true)
                    OutlinedTextField(editYear, { editYear = it.filter(Char::isDigit).take(4) }, label = { Text("Ano") }, singleLine = true)
                    OutlinedTextField(editGenre, { editGenre = it }, label = { Text("Gênero") }, singleLine = true)
                    Text("Status", color = Muted, fontSize = 12.sp)
                    val options = if (item.type == "series") listOf("watching" to "Acompanhando", "paused" to "Pausada", "completed" to "Concluída", "planned" to "Quero assistir") else listOf("planned" to "Quero assistir", "completed" to "Assistido")
                    options.forEach { (value, label) ->
                        FilterChip(selected = editStatus == value, onClick = { editStatus = value }, label = { Text(label) })
                    }
                    if (item.type == "series") {
                        OutlinedTextField(editSeason, { editSeason = it.filter(Char::isDigit).take(3) }, label = { Text("Temporada atual") }, singleLine = true)
                        OutlinedTextField(editEpisode, { editEpisode = it.filter(Char::isDigit).take(4) }, label = { Text("Episódio atual") }, singleLine = true)
                        OutlinedTextField(editPending, { editPending = it.filter(Char::isDigit).take(4) }, label = { Text("Episódios pendentes") }, singleLine = true)
                    }
                    Text("Avaliação", color = Muted, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                        (0..5).forEach { value ->
                            Text(if (value == 0) "—" else "★", color = if (value in 1..editRating) Color(0xFFF5C45B) else Muted,
                                modifier = Modifier.clickable { editRating = value }.padding(5.dp), fontSize = 19.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val index = titles.indexOfFirst { it.id == item.id }
                    if (index >= 0 && editName.isNotBlank()) {
                        titles[index] = item.copy(
                            name = editName.trim(), year = editYear.toIntOrNull() ?: 0,
                            genre = editGenre.trim(), status = editStatus,
                            season = editSeason.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                            episode = editEpisode.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                            pending = editPending.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            rating = editRating
                        )
                    }
                    editTarget = null
                }) { Text("Salvar alterações", color = Blue) }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("Cancelar", color = Muted) } }
        )
    }

    deleteTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null }, containerColor = Panel,
            title = { Text("Excluir título?", color = Txt, fontWeight = FontWeight.Bold) },
            text = { Text("“${item.name}” será removido da sua biblioteca. Essa ação não pode ser desfeita.", color = Muted) },
            confirmButton = {
                TextButton(onClick = {
                    titles.removeAll { it.id == item.id }
                    TellaReminderScheduler.cancel(context, item.id)
                    deleteTarget = null
                }) { Text("Excluir", color = Color(0xFFFF7777)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancelar", color = Muted) } }
        )
    }

    statDetail?.let { stat ->
        val items = when (stat) {
            "Séries acompanhadas" -> titles.filter { it.type == "series" && it.status == "watching" }
            "Séries concluídas" -> titles.filter { it.type == "series" && it.status == "completed" }
            "Episódios assistidos" -> titles.filter { it.type == "series" && it.watched > 0 }
            "Filmes assistidos" -> titles.filter { it.type == "movie" && it.status == "completed" }
            else -> titles.filter { it.watched > 0 || (it.type == "movie" && it.status == "completed") }
        }
        AlertDialog(
            onDismissRequest = { statDetail = null }, containerColor = Panel,
            title = { Text(stat, color = Txt, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (items.isEmpty()) Text("Ainda não há títulos nesta estatística.", color = Muted)
                    items.forEach { item ->
                        Text(item.name, color = Txt, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.fillMaxWidth().clickable { selected = item; statDetail = null }.padding(vertical = 10.dp))
                        HorizontalDivider(color = Line)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { statDetail = null }) { Text("Fechar", color = Blue) } }
        )
    }
}

@Composable
private fun Header(onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(66.dp).background(Color(0xFF0B111B)).border(0.5.dp, Color(0xFF182332)),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(Blue), contentAlignment = Alignment.Center) {
                Text("T", color = Color(0xFF071426), fontSize = 25.sp, fontWeight = FontWeight.Black)
            }
            Text("ELLA", color = Txt, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Text(".", color = Blue, fontSize = 20.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.weight(1f))
        Text("▣ BIBLIOTECA PESSOAL", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.padding(end = 16.dp).size(38.dp).clip(CircleShape).background(Color(0xFF172B49))
            .border(1.dp, Color(0xFF34547B), CircleShape).clickable(onClick = onSettings), contentAlignment = Alignment.Center) {
            Text("J", color = Color(0xFFC9DDFF), fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun BottomNavigationBar(current: String, onSelect: (String) -> Unit) {
    val items = listOf("series" to ("▤" to "Séries"), "movies" to ("▣" to "Filmes"), "discover" to ("⌕" to "Descobrir"), "profile" to ("◉" to "Perfil"))
    Row(Modifier.fillMaxWidth().background(Color(0xFF0C121D)).border(0.5.dp, Line).navigationBarsPadding().height(62.dp),
        horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (key, pair) ->
            Column(Modifier.weight(1f).fillMaxHeight().clickable { onSelect(key) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(pair.first, color = if (current == key) Color(0xFF75B4FF) else Color(0xFF77869A), fontSize = 19.sp)
                Text(pair.second, color = if (current == key) Color(0xFF75B4FF) else Color(0xFF77869A), fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun PageTitle(title: String, subtitle: String = "SUA BIBLIOTECA") {
    Text(subtitle, color = Blue, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
    Text(title, color = Txt, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 3.dp, bottom = 14.dp))
}

@Composable
private fun TabRowTella(labels: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
        labels.forEach { (key, label) ->
            Column(Modifier.clickable { onSelect(key) }.padding(end = 24.dp, top = 8.dp, bottom = 8.dp)) {
                Text(label, color = if (selected == key) Txt else Muted, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                Spacer(Modifier.height(8.dp))
                Box(Modifier.width(52.dp).height(2.dp).background(if (selected == key) Blue else Color.Transparent))
            }
        }
    }
    HorizontalDivider(color = Line)
}

@Composable
private fun SectionHeader(title: String, count: String = "") {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Txt, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.weight(1f))
        Text(count, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun SeriesScreen(titles: SnapshotStateList<TellaTitle>, tab: String, releaseInfo: Map<Int, TellaReleaseInfo>, onTab: (String) -> Unit,
    onOpen: (TellaTitle) -> Unit, onEpisode: (Int) -> Unit, onAdd: () -> Unit) {
    PageTitle("Séries")
    TabRowTella(listOf("watching" to "WATCH LIST", "upcoming" to "UPCOMING"), tab, onTab)
    if (tab == "watching") {
        val watching = titles.filter { it.type == "series" && it.status == "watching" }
        SectionHeader("EM ACOMPANHAMENTO", watching.size.toString() + " séries")
        if (watching.isEmpty()) EmptyState("Nenhuma série em acompanhamento.")
        watching.forEach { item -> SeriesRow(item, { onOpen(item) }, { onEpisode(item.id) }, releaseInfo[item.id]) }
        val planned = titles.filter { it.type == "series" && it.status == "planned" }
        SectionHeader("AINDA NÃO COMECEI", planned.size.toString() + " séries")
        planned.forEach { item ->
            SeriesRow(item, { onOpen(item) }, {
                val index = titles.indexOfFirst { it.id == item.id }
                if (index >= 0) titles[index] = item.copy(status = "watching")
            }, releaseInfo[item.id])
        }
    } else {
        val upcoming = titles.filter { it.type == "series" && it.status != "completed" && releaseInfo.containsKey(it.id) }
            .sortedBy { releaseInfo[it.id]?.date.orEmpty() }
        SectionHeader("RETORNOS E PRÓXIMOS EPISÓDIOS", upcoming.size.toString() + " séries")
        if (upcoming.isEmpty()) EmptyState("Ainda não há datas de retorno confirmadas para suas séries.")
        upcoming.forEach { item -> SeriesRow(item, { onOpen(item) }, { onEpisode(item.id) }, releaseInfo[item.id]) }
    }
    Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = Color(0xFF071426))) {
        Text("+ Adicionar série", fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SeriesRow(item: TellaTitle, onOpen: () -> Unit, onAction: () -> Unit, releaseInfo: TellaReleaseInfo? = null) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Poster(item.name, Modifier.size(width = 58.dp, height = 78.dp), item.posterUrl)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(item.name, color = Txt, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("T" + item.season + " · E" + item.episode, color = Color(0xFFC4CEDB), fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
            Text(item.genre, color = Muted, fontSize = 11.sp)
            Text(item.pending.toString() + " episódios pendentes", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            releaseInfo?.let { info -> releaseCountdownText(info)?.let { Text(it, color = Blue, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp)) } }
            Text(statusText(item.status), color = Color(0xFFA9CFFF), fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF10243B)).border(1.dp, Color(0xFF34506F), CircleShape).clickable(onClick = onAction),
            contentAlignment = Alignment.Center) { Text(if (item.status == "planned") "+" else "✓", color = Color(0xFF8EC0FF), fontSize = 17.sp) }
    }
    HorizontalDivider(color = Color(0xFF1B2635))
}

@Composable
private fun MoviesScreen(titles: List<TellaTitle>, tab: String, onTab: (String) -> Unit,
    onOpen: (TellaTitle) -> Unit, onAdd: () -> Unit) {
    PageTitle("Filmes")
    TabRowTella(listOf("planned" to "WATCHLIST", "completed" to "WATCHED"), tab, onTab)
    val items = titles.filter { it.type == "movie" && it.status == tab }
    SectionHeader(if (tab == "planned") "PARA ASSISTIR" else "JÁ ASSISTIDOS", items.size.toString() + " filmes")
    MovieGrid(items, onOpen)
    Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = Color(0xFF071426))) {
        Text("+ Adicionar filme", fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MovieGrid(items: List<TellaTitle>, onOpen: (TellaTitle) -> Unit) {
    if (items.isEmpty()) { EmptyState("Nenhum título nesta seção."); return }
    items.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            row.forEach { item ->
                Column(Modifier.weight(1f).clickable { onOpen(item) }) {
                    Poster(item.name, Modifier.fillMaxWidth().aspectRatio(2f / 2.8f), item.posterUrl)
                    Text(item.name, color = Txt, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(item.year.toString() + " · " + item.genre + if (item.rating > 0) " · " + "★".repeat(item.rating) else "",
                        color = Muted, fontSize = 10.sp)
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
        Spacer(Modifier.height(15.dp))
    }
}

@Composable
private fun DiscoverScreen(titles: List<TellaTitle>, search: String, onSearch: (String) -> Unit, tmdbApiKey: String,
    onOpen: (TellaTitle) -> Unit, onAdd: () -> Unit, onAddCatalog: (CatalogShow) -> Unit) {
    var catalogType by remember { mutableStateOf("series") }
    var results by remember { mutableStateOf<List<CatalogShow>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(search, catalogType, tmdbApiKey) {
        if (search.trim().length < 2) {
            results = emptyList()
            error = ""
            loading = false
        } else {
            kotlinx.coroutines.delay(450)
            loading = true
            error = ""
            try {
                results = withContext(Dispatchers.IO) {
                    if (catalogType == "series") searchTvMaze(search.trim())
                    else searchTmdbMovies(search.trim(), tmdbApiKey)
                }
            } catch (_: Exception) {
                results = emptyList()
                error = if (catalogType == "movie" && tmdbApiKey.isBlank()) "Adicione sua chave gratuita do TMDB em Configurações para pesquisar filmes." else "Não foi possível consultar o catálogo. Verifique sua conexão e a chave do TMDB."
            }
            loading = false
        }
    }
    PageTitle("Descobrir", "EXPLORE")
    OutlinedTextField(search, onSearch, modifier = Modifier.fillMaxWidth(), placeholder = { Text(if (catalogType == "series") "Buscar séries..." else "Buscar filmes...") }, singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
        FilterChip(selected = catalogType == "series", onClick = { catalogType = "series"; results = emptyList(); error = "" }, label = { Text("Séries") })
        FilterChip(selected = catalogType == "movie", onClick = { catalogType = "movie"; results = emptyList(); error = "" }, label = { Text("Filmes") })
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Em alta", "Mais bem avaliados", "Lançamentos", "Drama", "Ficção").forEach { label ->
            Surface(color = Panel2, shape = RoundedCornerShape(20.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Line)) {
                Text(label, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
    }
    Surface(color = BlueDark, shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF244A78)),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(17.dp)) {
            Text("Encontre sua próxima história", color = Txt, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("Explore títulos e adicione séries ou filmes à sua biblioteca pessoal.", color = Color(0xFFC2D2E5), fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }
    if (search.trim().length >= 2) {
        SectionHeader("RESULTADOS DO CATÁLOGO", if (catalogType == "series") "TVmaze · Séries" else "TMDB · Filmes")
        if (loading) {
            Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Blue) }
        } else if (error.isNotBlank()) {
            Text(error, color = Color(0xFFFF9B9B), fontSize = 12.sp)
        } else if (results.isEmpty()) {
            EmptyState(if (catalogType == "series") "Nenhuma série encontrada no catálogo." else "Nenhum filme encontrado no catálogo.")
        } else {
            results.forEach { show ->
                CatalogResultRow(show, titles.any { it.catalogId == show.id && it.catalogSource == show.source } || (show.source == "tvmaze" && titles.any { it.type == "series" && it.catalogId == show.id && it.catalogSource.isBlank() }), { onAddCatalog(show) })
            }
        }
    } else {
        SectionHeader("MINHA BIBLIOTECA", "Séries e filmes cadastrados")
        val filtered = titles.filter { search.isBlank() || it.name.contains(search, ignoreCase = true) }
        MovieGrid(filtered, onOpen)
    }
    Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = Color(0xFF071426))) {
        Text("+ Adicionar título", fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ProfileScreen(titles: List<TellaTitle>, onStat: (String) -> Unit, onEdit: () -> Unit, onOpen: (TellaTitle) -> Unit) {
    val series = titles.filter { it.type == "series" }
    val movies = titles.filter { it.type == "movie" }
    val watchedEpisodes = series.sumOf { it.watched }
    val completedMovies = movies.count { it.status == "completed" }
    val completedSeries = series.count { it.status == "completed" }
    val watchingSeries = series.count { it.status == "watching" }
    val plannedTitles = titles.count { it.status == "planned" }
    val totalHours = (watchedEpisodes * 45 + completedMovies * 110) / 60
    val genreStats = titles.filter { it.genre.isNotBlank() }
        .flatMap { item -> item.genre.split(",").map { it.trim() }.filter { it.isNotBlank() } }
        .groupingBy { it }.eachCount().toList().sortedByDescending { it.second }.take(5)
    PageTitle("Perfil", "SUA CONTA")
    Box(Modifier.fillMaxWidth().height(125.dp).clip(RoundedCornerShape(12.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF142B48), Color(0xFF1B4B79), Panel)))) {
        Text("J", color = Color(0xFFE3F0FF), fontSize = 24.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.BottomStart).padding(18.dp))
        TextButton(onClick = onEdit, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)) { Text("Configurações", color = Txt) }
    }
    Text("Meu perfil", color = Txt, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 12.dp))
    Text("@meuperfil · Sua coleção pessoal", color = Muted, fontSize = 12.sp)
    SectionHeader("ESTATÍSTICAS", "Toque nos cartões para ver os títulos")
    val stats = listOf(
        Triple(series.count { it.status == "watching" }.toString(), "SÉRIES ACOMPANHADAS", "Séries acompanhadas"),
        Triple(completedSeries.toString(), "SÉRIES CONCLUÍDAS", "Séries concluídas"),
        Triple(watchedEpisodes.toString(), "EPISÓDIOS ASSISTIDOS", "Episódios assistidos"),
        Triple(completedMovies.toString(), "FILMES ASSISTIDOS", "Filmes assistidos"),
        Triple(totalHours.toString() + "h", "TEMPO ESTIMADO", "Horas assistidas")
    )
    stats.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { stat ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Panel)
                    .border(1.dp, Line, RoundedCornerShape(10.dp))
                    .clickable { onStat(stat.third) }.padding(14.dp)) {
                    Text(stat.first, color = Txt, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(stat.second, color = Muted, fontSize = 10.sp)
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
    }
    SectionHeader("VISÃO GERAL DA COLEÇÃO")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel)
        .border(1.dp, Line, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text("Distribuição por tipo", color = Txt, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        TellaStatBar("Séries", series.size, titles.size, Blue)
        TellaStatBar("Filmes", movies.size, titles.size, Color(0xFF6D8FE8))
        HorizontalDivider(color = Line)
        Text("Status dos títulos", color = Txt, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        TellaStatBar("Acompanhando", watchingSeries, titles.size, Blue)
        TellaStatBar("Concluídos", completedSeries + completedMovies, titles.size, Color(0xFF45B889))
        TellaStatBar("Quero assistir", plannedTitles, titles.size, Color(0xFFB18AE8))
    }
    if (genreStats.isNotEmpty()) {
        SectionHeader("GÊNEROS MAIS PRESENTES")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel)
            .border(1.dp, Line, RoundedCornerShape(12.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            genreStats.forEach { (genre, count) -> TellaStatBar(genre, count, genreStats.maxOf { it.second }, Blue) }
        }
    }
    SectionHeader("MEUS FAVORITOS")
    MovieGrid(movies.filter { it.rating >= 4 }, onOpen)
    SectionHeader("MINHA COLEÇÃO")
    MovieGrid(titles.take(3), onOpen)
}

@Composable
private fun TellaStatBar(label: String, value: Int, total: Int, color: Color) {
    val fraction = if (total > 0) value.toFloat().div(total).coerceIn(0f, 1f) else 0f
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Muted, fontSize = 11.sp)
            Text(value.toString(), color = Txt, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(20.dp)).background(Panel2)) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(color))
        }
    }
}

@Composable
private fun Poster(name: String, modifier: Modifier = Modifier, posterUrl: String = "") {
    val palette = when (name.firstOrNull()?.uppercaseChar()) {
        'D', 'S' -> listOf(Color(0xFF234E76), Color(0xFF111827), Color(0xFFB36B3D))
        'T', 'A' -> listOf(Color(0xFF9B4E55), Color(0xFF321D38), Color(0xFFE6A46C))
        'R', 'V' -> listOf(Color(0xFF416D6B), Color(0xFF162A36), Color(0xFFC1A46B))
        else -> listOf(Color(0xFF6752A0), Color(0xFF1D1B39), Color(0xFFD5A3CE))
    }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(Brush.linearGradient(palette)), contentAlignment = Alignment.Center) {
        if (posterUrl.isNotBlank()) {
            AsyncImage(model = posterUrl, contentDescription = "Pôster de $name", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(name.take(16).uppercase(), color = Color(0xFFD9E8FF), fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EmptyState(message: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
        Text(message, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun SettingsRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Txt, fontSize = 13.sp)
        Text(value, color = Muted, fontSize = 11.sp)
    }
}


@Composable
private fun CatalogResultRow(show: CatalogShow, alreadyAdded: Boolean, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Poster(show.name, Modifier.size(width = 58.dp, height = 78.dp), show.posterUrl)
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Text(show.name, color = Txt, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text((if (show.year > 0) show.year.toString() else "Ano não informado") + " · " + show.genres, color = Muted, fontSize = 10.sp)
            if (show.summary.isNotBlank()) Text(show.summary, color = Muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onAdd, enabled = !alreadyAdded) {
            Text(if (alreadyAdded) "Adicionada" else "+ Adicionar", color = if (alreadyAdded) Muted else Blue, fontSize = 11.sp)
        }
    }
    HorizontalDivider(color = Line)
}

private fun statusText(status: String): String = when (status) {
    "watching" -> "Em acompanhamento"
    "planned" -> "Quero assistir"
    "completed" -> "Assistido"
    "paused" -> "Pausada"
    else -> status
}