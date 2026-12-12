package com.juliaemanuelep.tella

import android.os.Bundle
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mescla as barras do sistema com o cabeçalho e a navegação do TELLA.
        window.statusBarColor = android.graphics.Color.rgb(12, 18, 28)
        window.navigationBarColor = android.graphics.Color.rgb(12, 18, 29)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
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

    // Reconstrói o tempo real das séries já existentes, inclusive registros antigos
    // que foram adicionados manualmente e ainda não tinham vínculo com o TVmaze.
    LaunchedEffect(titles.map { listOf(it.id, it.name, it.year, it.catalogId, it.catalogSource, it.watched) }) {
        val snapshot = titles.filter { it.type == "series" && it.watched > 0 }
        val resolved = withContext(Dispatchers.IO) {
            snapshot.associate { item ->
                item.id to runCatching {
                    val catalog = if (item.catalogId > 0 && item.catalogSource == "tvmaze") {
                        CatalogShow(item.catalogId, item.name, item.year, item.genre, item.posterUrl, item.summary)
                    } else {
                        val matches = searchTvMaze(item.name)
                        val exactName = matches.filter { it.name.trim().equals(item.name.trim(), ignoreCase = true) }
                        exactName.firstOrNull { item.year <= 0 || it.year == item.year }
                            ?: exactName.firstOrNull()
                    }
                    val episodes = if (catalog == null) emptyList() else getTvMazeEpisodes(catalog.id)
                    catalog to episodes
                }.getOrNull()
            }
        }
        resolved.forEach { (id, result) ->
            if (result != null) {
                val (catalog, episodes) = result
                val index = titles.indexOfFirst { it.id == id }
                if (index >= 0 && episodes.isNotEmpty()) {
                    val current = titles[index]
                    val linked = if (catalog != null && current.catalogId <= 0) {
                        current.copy(catalogId = catalog.id, catalogSource = "tvmaze")
                    } else current
                    val updated = syncWatchedRuntime(linked, episodes)
                    if (updated != current) titles[index] = updated
                }
            }
        }
    }
    var page by remember { mutableStateOf("series") }
    var showRecentHistory by remember { mutableStateOf(false) }
    val mainScrollState = rememberScrollState()
    val pullThresholdPx = with(LocalDensity.current) { 76.dp.toPx() }
    val pullDistance = remember { mutableFloatStateOf(0f) }
    val historyPullConnection = remember(page, mainScrollState, pullThresholdPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if ((page == "series" || page == "movies") && mainScrollState.value == 0 && available.y > 0f) {
                    pullDistance.floatValue = (pullDistance.floatValue + available.y).coerceAtMost(pullThresholdPx * 1.5f)
                    if (pullDistance.floatValue >= pullThresholdPx) showRecentHistory = true
                }
                return Offset.Zero
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0f) {
                    pullDistance.floatValue = 0f
                    showRecentHistory = false
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(
                consumed: androidx.compose.ui.unit.Velocity,
                available: androidx.compose.ui.unit.Velocity
            ): androidx.compose.ui.unit.Velocity {
                pullDistance.floatValue = 0f
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    var releaseInfo by remember { mutableStateOf(loadReleaseInfo(context)) }
    LaunchedEffect(page) {
        if (page == "series") {
            while (true) {
                releaseInfo = loadReleaseInfo(context)
                kotlinx.coroutines.delay(15000)
            }
        }
    }
    var seriesTab by remember { mutableStateOf("watching") }
    var movieTab by remember { mutableStateOf("watching") }
    var search by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var tmdbApiKey by remember { mutableStateOf(context.getSharedPreferences("tella_settings", Context.MODE_PRIVATE).getString("tmdb_api_key", "") ?: "") }
    var apiKeyDraft by remember { mutableStateOf(tmdbApiKey) }
    var theTvDbApiKey by remember { mutableStateOf(context.getSharedPreferences("tella_settings", Context.MODE_PRIVATE).getString("thetvdb_api_key", "") ?: "") }
    var theTvDbApiKeyDraft by remember { mutableStateOf(theTvDbApiKey) }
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
                            val cloudTitles = parseBackupJson(json)
                            val localTitles = titles.toList().let { if (it == defaultTitles()) emptyList() else it }
                            val merged = mergeTitleLibraries(localTitles, cloudTitles)
                            titles.clear()
                            titles.addAll(merged)
                            syncStatus = "Biblioteca sincronizada: " + merged.size + " títulos. Progresso combinado."
                        } catch (_: Exception) {
                            syncStatus = "Backup na nuvem inválido. Os dados locais foram preservados."
                            syncReady = false
                            return@addOnSuccessListener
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
            bottomBar = { if (page != "statistics") BottomNavigationBar(if (showSettings) "profile" else page, compactSeries = page == "series") {
                showSettings = false
                page = it; search = ""; showRecentHistory = false; pullDistance.floatValue = 0f
            } }
        ) { padding ->
            Box(Modifier.fillMaxSize().background(Bg).padding(padding), contentAlignment = Alignment.TopCenter) {
                if (showSettings) {
                    SettingsScreen(
                        accountName = firebaseUser?.displayName ?: firebaseUser?.email ?: "Conta pessoal",
                        accountEmail = firebaseUser?.email.orEmpty(),
                        isSignedIn = firebaseUser != null,
                        syncStatus = syncStatus,
                        apiKey = apiKeyDraft,
                        onApiKeyChange = { apiKeyDraft = it.trim() },
                        onSaveApiKey = {
                            tmdbApiKey = apiKeyDraft
                            theTvDbApiKey = theTvDbApiKeyDraft
                            context.getSharedPreferences("tella_settings", Context.MODE_PRIVATE)
                                .edit().putString("tmdb_api_key", tmdbApiKey)
                                .putString("thetvdb_api_key", theTvDbApiKey).apply()
                            backupMessage = "Configuração dos catálogos salva."
                        },
                        theTvDbApiKey = theTvDbApiKeyDraft,
                        onTheTvDbApiKeyChange = { theTvDbApiKeyDraft = it.trim() },
                        onBack = { showSettings = false },
                        onSignIn = {
                            val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                                .requestIdToken(context.getString(R.string.default_web_client_id))
                                .requestEmail().build()
                            googleSignInLauncher.launch(GoogleSignIn.getClient(context, options).signInIntent)
                        },
                        onSignOut = {
                            auth.signOut()
                            GoogleSignIn.getClient(context, GoogleSignInOptions.DEFAULT_SIGN_IN).signOut()
                            firebaseUser = null
                            syncReady = false
                        },
                        onExport = { exportBackup.launch("tella-backup.json") },
                        onImport = { importBackup.launch(arrayOf("application/json", "text/*")) },
                        onSync = { firebaseUser?.uid?.let { loadCloudLibrary(it) } }
                    )
                } else {
                Column(Modifier.fillMaxHeight().widthIn(max = 520.dp).fillMaxWidth()
                    .background(if (page == "discover" || page == "series" || page == "movies") Bg else Bg)) {
                    if (page != "statistics" && page != "series" && page != "movies" && page != "discover") Header { apiKeyDraft = tmdbApiKey; showSettings = true }
                    Column(Modifier.weight(1f).fillMaxWidth()
                        .background(if (page == "series" || page == "movies" || page == "discover") Bg else Color.Transparent)
                        .nestedScroll(historyPullConnection)
                        .verticalScroll(mainScrollState)
                        .padding(horizontal = if (page == "series" || page == "movies") 0.dp else 18.dp,
                            vertical = if (page == "series" || page == "movies") 0.dp else 18.dp)) {
                        when (page) {
                            "series" -> SeriesScreen(titles, seriesTab, releaseInfo, showRecentHistory, { seriesTab = it }, { selected = it }, { id, episodes ->
                                val index = titles.indexOfFirst { it.id == id }
                                if (index >= 0) {
                                    val old = titles[index]
                                    val counts = episodes.groupBy { it.season }.mapValues { (_, list) -> list.maxOfOrNull { it.number } ?: 0 }
                                    val updated = syncWatchedRuntime(advanceSeriesEpisode(old, counts), episodes)
                                    if (updated != old) titles[index] = updated
                                }
                            }, { id, episodes ->
                                val index = titles.indexOfFirst { it.id == id }
                                if (index >= 0) {
                                    val updated = syncWatchedRuntime(titles[index], episodes)
                                    if (updated != titles[index]) titles[index] = updated
                                }
                            }) { showAdd = true }
                            "movies" -> MoviesScreen(titles, movieTab, showRecentHistory, tmdbApiKey, { movieTab = it }, { showAdd = true },
                                onAddCatalog = { result, watched ->
                                    val candidate = TellaTitle(
                                        id = (titles.maxOfOrNull { it.id } ?: 0) + 1,
                                        name = result.name, year = result.year, genre = result.genres,
                                        type = "movie", status = if (watched) "completed" else "planned",
                                        posterUrl = result.posterUrl, summary = result.summary,
                                        catalogId = result.id, catalogSource = result.source,
                                        lastWatchedAt = if (watched) System.currentTimeMillis() else 0L
                                    )
                                    if (!isTitleAlreadyInLibrary(titles.toList(), candidate)) titles.add(candidate)
                                },
                                onSetWatched = { movie, watched ->
                                    val index = titles.indexOfFirst { item ->
                                        item.type == "movie" && if (movie.id > 0 && movie.source.isNotBlank()) {
                                            item.catalogId == movie.id && item.catalogSource.equals(movie.source, ignoreCase = true)
                                        } else {
                                            item.name.equals(movie.name, ignoreCase = true) &&
                                                (movie.year <= 0 || item.year <= 0 || item.year == movie.year)
                                        }
                                    }
                                    if (index >= 0) titles[index] = titles[index].copy(
                                        status = if (watched) "completed" else "planned",
                                        lastWatchedAt = if (watched) System.currentTimeMillis() else 0L
                                    )
                                })
                            "discover" -> DiscoverScreen(
                                titles, search, { search = it }, tmdbApiKey, theTvDbApiKey, { selected = it }, { showAdd = true },
                                onAddCatalog = { result, watched ->
                                    val candidate = TellaTitle(
                                        id = (titles.maxOfOrNull { it.id } ?: 0) + 1,
                                        name = result.name, year = result.year, genre = result.genres,
                                        type = result.type, status = if (watched && result.type == "movie") "completed" else "planned",
                                        posterUrl = result.posterUrl, summary = result.summary,
                                        catalogId = result.id, catalogSource = result.source,
                                        lastWatchedAt = if (watched && result.type == "movie") System.currentTimeMillis() else 0L
                                    )
                                    val alreadyAdded = isTitleAlreadyInLibrary(titles.toList(), candidate)
                                    if (!alreadyAdded) titles.add(candidate)
                                    // Manter o usuário na aba Descobrir após adicionar ao catálogo.
                                },
                                onSetWatched = { result, watched ->
                                    val index = titles.indexOfFirst { item ->
                                        item.type == result.type && if (result.id > 0 && result.source.isNotBlank()) {
                                            item.catalogId == result.id && item.catalogSource.equals(result.source, ignoreCase = true)
                                        } else {
                                            item.name.equals(result.name, ignoreCase = true) &&
                                                (result.year <= 0 || item.year <= 0 || item.year == result.year)
                                        }
                                    }
                                    if (index >= 0 && result.type == "movie") titles[index] = titles[index].copy(
                                        status = if (watched) "completed" else "planned",
                                        lastWatchedAt = if (watched) System.currentTimeMillis() else 0L
                                    )
                                }
                            )
                            "statistics" -> StatisticsScreen(titles, { page = "profile" }, { selected = it })
                            else -> ProfileScreen(titles, { stat ->
                                if (stat == "Tempo assistido") page = "statistics" else statDetail = stat
                            }, { apiKeyDraft = tmdbApiKey; showSettings = true }, { selected = it }) { title, favorite ->
                                val index = titles.indexOfFirst { it.id == title.id }
                                if (index >= 0) titles[index] = titles[index].copy(favorite = favorite)
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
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
        if (item.type == "series") {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { selected = null },
                properties = androidx.compose.ui.window.DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = true
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Bg
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 0.dp, vertical = 16.dp)
                    ) {
                        SeriesDetailScreen(
                item = titles.firstOrNull { it.id == item.id } ?: item,
                onBack = { selected = null },
                onAdvance = { episodes ->
                    val index = titles.indexOfFirst { it.id == item.id }
                    if (index >= 0) {
                        val old = titles[index]
                        val counts = episodes.groupBy { it.season }.mapValues { (_, list) -> list.maxOfOrNull { it.number } ?: 0 }
                        val updated = syncWatchedRuntime(advanceSeriesEpisode(old, counts), episodes)
                        if (updated != old) {
                            titles[index] = updated
                            selected = updated
                        }
                    }
                },
                onMarkSeasonWatched = { season, episodes ->
                    val index = titles.indexOfFirst { it.id == item.id }
                    if (index >= 0) {
                        val old = titles[index]
                        val counts = episodes.groupBy { it.season }.mapValues { (_, list) -> list.maxOfOrNull { it.number } ?: 0 }
                        val updated = syncWatchedRuntime(markSeasonWatched(old, season, counts), episodes)
                        if (updated != old) {
                            titles[index] = updated
                            selected = updated
                        }
                    }
                },
                onRuntimeSync = { episodes ->
                    val index = titles.indexOfFirst { it.id == item.id }
                    if (index >= 0) {
                        val updated = syncWatchedRuntime(titles[index], episodes)
                        if (updated != titles[index]) titles[index] = updated
                        selected = updated
                    }
                },
                onStatusChange = { status ->
                    val index = titles.indexOfFirst { it.id == item.id }
                    if (index >= 0) {
                        titles[index] = titles[index].copy(status = status)
                        selected = titles[index]
                    }
                },
                onEdit = {
                    val current = titles.firstOrNull { it.id == item.id } ?: item
                    editTarget = current
                    editName = current.name
                    editYear = if (current.year > 0) current.year.toString() else ""
                    editGenre = current.genre
                    editStatus = current.status
                    editSeason = current.season.toString()
                    editEpisode = current.episode.toString()
                    editPending = current.pending.toString()
                    editRating = current.rating
                    selected = null
                },
                        onDelete = { deleteTarget = item; selected = null }
                        )
                    }
                }
            }
        } else {
            AlertDialog(
                onDismissRequest = { selected = null }, containerColor = Panel,
                title = { Text(item.name, color = Txt, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text((if (item.year > 0) item.year.toString() else "Ano não informado") + " · " + item.genre, color = Muted)
                        Text(if (item.type == "series") "Temporada " + item.season + " · Episódio " + item.episode else "Filme", color = Txt)
                        Text("Status: " + statusText(item.status), color = Blue)
                        if (item.type == "series") Text(item.pending.toString() + " episódios pendentes", color = Muted)
                        if (item.type == "series") {
                            val info = releaseInfo[item.id]
                            if (info == null) Text("Aguardando data de retorno do catálogo.", color = Muted, fontSize = 11.sp)
                            else {
                                releaseCountdownText(info)?.let { Text(it, color = Blue, fontSize = 12.sp) }
                                if (info.episodeName.isNotBlank()) Text(
                                    "Próximo episódio: T" + info.season + " · E" + info.episode + " — " + info.episodeName,
                                    color = Muted, fontSize = 11.sp
                                )
                            }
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
                            titles[index] = if (item.type == "series") advanceSeriesEpisode(old) else old.copy(status = "completed", lastWatchedAt = System.currentTimeMillis())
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
                            rating = editRating,
                            lastWatchedAt = if (editStatus == "completed" && item.status != "completed") System.currentTimeMillis() else item.lastWatchedAt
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
                    deleteTarget = null
                }) { Text("Excluir", color = Color(0xFFFF7777)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancelar", color = Muted) } }
        )
    }

    statDetail?.let { stat ->
        val items = when (stat) {
            "Todos os títulos" -> titles
            "Todas as séries" -> titles.filter { it.type == "series" }
            "Todos os filmes" -> titles.filter { it.type == "movie" }
            "Séries acompanhadas" -> titles.filter { it.type == "series" && it.status == "watching" }
            "Séries concluídas" -> titles.filter { it.type == "series" && it.status == "completed" }
            "Episódios assistidos" -> titles.filter { it.type == "series" && it.watched > 0 }
            "Filmes assistidos" -> titles.filter { it.type == "movie" && it.status == "completed" }
            "Tempo estimado" -> titles.filter { it.watched > 0 || (it.type == "movie" && it.status == "completed") }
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
            Spacer(Modifier.width(5.dp))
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
private fun BottomNavigationBar(current: String, compactSeries: Boolean = false, onSelect: (String) -> Unit) {
    // Keep all main destinations visible, including Movies, on the Series home screen.
    val items = listOf(
        "series" to ("▤" to "Episodes"),
        "movies" to ("▣" to "Movies"),
        "discover" to ("⌕" to "Discover"),
        "profile" to ("◉" to "Profile")
    )
    Row(Modifier.fillMaxWidth().background(Color(0xFF0C121D)).border(0.5.dp, Line)
        .navigationBarsPadding().height(70.dp),
        horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (key, pair) ->
            Column(Modifier.weight(1f).fillMaxHeight().clickable { onSelect(key) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(pair.first, color = if (current == key) Color(0xFF75B4FF) else Color(0xFF77869A), fontSize = 20.sp)
                Spacer(Modifier.height(5.dp))
                Text(pair.second, color = if (current == key) Color(0xFF75B4FF) else Color(0xFF77869A), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun PageTitle(title: String, subtitle: String = "SUA BIBLIOTECA", light: Boolean = false) {
    Text(subtitle, color = if (light) Color(0xFF777777) else Blue, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
    Text(title, color = if (light) Color(0xFF252525) else Txt, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 3.dp, bottom = 14.dp))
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
private fun SectionHeader(title: String, count: String = "", light: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = if (light) Color(0xFF252525) else Txt, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Spacer(Modifier.weight(1f))
        Text(count, color = if (light) Color(0xFF777777) else Muted, fontSize = 11.sp)
    }
}

@Composable
private fun SeriesDetailScreen(
    item: TellaTitle,
    onBack: () -> Unit,
    onAdvance: (List<TellaEpisode>) -> Unit,
    onMarkSeasonWatched: (Int, List<TellaEpisode>) -> Unit,
    onRuntimeSync: (List<TellaEpisode>) -> Unit,
    onStatusChange: (String) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val bg = Bg
    val card = Panel
    val ink = Txt
    val muted = Muted
    val accent = Blue
    var episodes by remember(item.id, item.catalogId) { mutableStateOf<List<TellaEpisode>>(emptyList()) }
    var loading by remember(item.id, item.catalogId) { mutableStateOf(false) }
    var loadError by remember(item.id, item.catalogId) { mutableStateOf("") }
    var selectedSeason by remember(item.id) { mutableIntStateOf(item.season.coerceAtLeast(1)) }
    var detailTab by remember(item.id) { mutableStateOf("episodes") }

    LaunchedEffect(item.id, item.catalogId, item.catalogSource, item.name, item.year) {
        loading = true
        loadError = ""
        try {
            episodes = withContext(Dispatchers.IO) {
                val tvMazeId = if (item.catalogSource == "tvmaze" && item.catalogId > 0) {
                    item.catalogId
                } else {
                    // Catálogos como Trakt e AniList nem sempre fornecem episódios.
                    // Procura a mesma série no TVmaze para carregar temporadas e episódios.
                    val matches = searchTvMaze(item.name)
                    val exactName = matches.filter { it.name.trim().equals(item.name.trim(), ignoreCase = true) }
                    (exactName.firstOrNull { item.year <= 0 || it.year == item.year }
                        ?: exactName.firstOrNull())?.id
                }
                if (tvMazeId != null && tvMazeId > 0) getTvMazeEpisodes(tvMazeId) else emptyList()
            }
            if (episodes.isNotEmpty() && episodes.none { it.season == selectedSeason }) {
                selectedSeason = episodes.firstOrNull { it.season >= item.season }?.season ?: episodes.last().season
            }
            if (episodes.isEmpty()) {
                loadError = "Não encontramos episódios deste título no catálogo. Tente novamente mais tarde."
            }
        } catch (_: Exception) {
            loadError = "Não foi possível carregar os episódios. Verifique sua conexão."
        } finally {
            loading = false
        }
    }
    val seasons = episodes.map { it.season }.distinct().sorted()
    val visibleEpisodes = episodes.filter { it.season == selectedSeason }.sortedBy { it.number }
    val seasonCounts = episodes.groupBy { it.season }.mapValues { (_, list) -> list.maxOfOrNull { it.number } ?: 0 }
    LaunchedEffect(episodes, item.watched, item.watchedMinutes) {
        if (episodes.isNotEmpty() && item.watched > 0) onRuntimeSync(episodes)
    }

    Column(Modifier.fillMaxWidth().background(bg).padding(bottom = 12.dp)) {
        Box(Modifier.fillMaxWidth().height(230.dp).background(Color.DarkGray)) {
            if (item.posterUrl.isNotBlank()) AsyncImage(model = highResolutionPosterUrl(item.posterUrl), contentDescription = "Capa de " + item.name,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x22000000), Color(0xEE000000)))))
            Text("‹", color = Color.White, fontSize = 34.sp,
                modifier = Modifier.align(Alignment.TopStart).clickable(onClick = onBack).padding(14.dp))
            Text("⋯", color = Color.White, fontSize = 25.sp, modifier = Modifier.align(Alignment.TopEnd).padding(15.dp))
            Column(Modifier.align(Alignment.BottomStart).padding(17.dp)) {
                Text(item.name, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text((if (item.year > 0) item.year.toString() + " · " else "") +
                    listOfNotNull(item.genre.takeIf { it.isNotBlank() }, statusText(item.status)).joinToString(" · "),
                    color = Color.White, fontSize = 12.sp)
            }
        }
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)
                .height(50.dp).clip(RoundedCornerShape(50))
                .border(2.dp, if (item.status == "completed") Blue else Color(0xFF555555), RoundedCornerShape(50))
                .clickable { onStatusChange(if (item.status == "completed") "watching" else "completed") },
            contentAlignment = Alignment.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (item.status == "completed") Text("✓", color = Blue, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(if (item.status == "completed") "Assistido" else "Marcar como assistido",
                    color = Txt, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(Modifier.fillMaxWidth().background(card)) {
            listOf("about" to "ABOUT", "episodes" to "EPISODES").forEach { (key, label) ->
                Column(Modifier.weight(1f).clickable { detailTab = key }.padding(top = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, color = ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(11.dp))
                    Box(Modifier.fillMaxWidth().height(3.dp).background(if (detailTab == key) accent else Color.Transparent))
                }
            }
        }
        if (detailTab == "about") {
            Column(Modifier.padding(16.dp)) {
                Text("SOBRE", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(item.summary.ifBlank { "Sinopse não disponível para esta série." },
                    color = muted, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 9.dp))
                Text("SEU PROGRESSO", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 20.dp))
                Text(item.watched.toString() + " episódios assistidos · " + item.pending + " pendentes",
                    color = muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) { Text("Excluir") }
                }
                if (item.status == "watching") TextButton(onClick = { onStatusChange("paused") }) { Text("Pausar acompanhamento") }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                Text("WATCH NEXT", color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 13.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(card)
                    .clickable { if (episodes.isNotEmpty()) onAdvance(episodes) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Poster(item.name, Modifier.size(width = 82.dp, height = 72.dp), item.posterUrl)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text("S%02d | E%02d".format(item.season, item.episode), color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Próximo episódio", color = muted, fontSize = 11.sp)
                    }
                    Text("✓", color = muted, fontSize = 22.sp)
                }
                Text("ALL EPISODES", color = muted, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 15.dp))
                if (loading) CircularProgressIndicator(color = accent, modifier = Modifier.align(Alignment.CenterHorizontally))
                else if (loadError.isNotBlank()) Text(loadError, color = Color(0xFFFF7777), fontSize = 12.sp)
                else if (episodes.isNotEmpty()) {
                    seasons.forEach { season ->
                        val count = episodes.count { it.season == season }
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(8.dp))
                            .background(card).clickable { selectedSeason = season }.padding(horizontal = 15.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Season " + season, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f))
                            Text(count.toString() + " episódios", color = muted, fontSize = 11.sp)
                            if (item.status != "completed" && season >= item.season) {
                                Box(
                                    Modifier.padding(start = 9.dp).size(25.dp).clip(RoundedCornerShape(7.dp))
                                        .background(BlueDark).border(1.dp, Blue, RoundedCornerShape(7.dp))
                                        .clickable { onMarkSeasonWatched(season, episodes) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("✓", color = Blue, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                Text("✓", color = muted, fontSize = 14.sp, modifier = Modifier.padding(start = 9.dp))
                            }
                            Text(if (selectedSeason == season) "⌃" else "⌄", color = muted, modifier = Modifier.padding(start = 9.dp))
                        }
                        if (selectedSeason == season) visibleEpisodes.forEach { episode ->
                            val watched = item.status == "completed" || episode.season < item.season ||
                                (episode.season == item.season && episode.number < item.episode)
                            val isNext = episode.season == item.season && episode.number == item.episode
                            Row(Modifier.fillMaxWidth().padding(bottom = 7.dp).clip(RoundedCornerShape(5.dp))
                                .background(card).padding(9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Poster(item.name, Modifier.size(width = 68.dp, height = 58.dp), item.posterUrl)
                                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                    Text("S%02d | E%02d".format(episode.season, episode.number),
                                        color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    Text(episode.name, color = muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (episode.airDate.isNotBlank()) Text(episode.airDate, color = muted, fontSize = 9.sp)
                                }
                                if (watched) Text("✓", color = muted, fontSize = 20.sp)
                                else if (isNext) TextButton(onClick = { onAdvance(episodes) }) { Text("✓", color = muted) }
                            }
                        }
                    }
                } else {
                    Text("Não há episódios detalhados disponíveis no catálogo.", color = muted, fontSize = 12.sp,
                        modifier = Modifier.padding(12.dp))
                    TextButton(onClick = { onAdvance(episodes) }) { Text("Marcar próximo episódio como assistido") }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onDelete) { Text("Excluir", color = Color(0xFFFF7777)) }
                }
            }
        }
    }
}

@Composable
private fun SeriesScreen(titles: SnapshotStateList<TellaTitle>, tab: String, releaseInfo: Map<Int, TellaReleaseInfo>,
    showRecentHistory: Boolean, onTab: (String) -> Unit, onOpen: (TellaTitle) -> Unit,
    onEpisode: (Int, List<TellaEpisode>) -> Unit,
    onRuntimeSync: (Int, List<TellaEpisode>) -> Unit, onAdd: () -> Unit) {
    val pageBg = Bg
    val cardBg = Panel
    val ink = Txt
    val secondary = Muted
    val accent = Blue
    var catalogEpisodes by remember { mutableStateOf<Map<Int, List<TellaEpisode>>>(emptyMap()) }

    LaunchedEffect(titles.map { it.id to it.catalogId }) {
        val catalogSeries = titles.filter { it.type == "series" && it.catalogSource == "tvmaze" && it.catalogId > 0 }
        val loaded = withContext(Dispatchers.IO) {
            catalogSeries.associate { item -> item.id to runCatching { getTvMazeEpisodes(item.catalogId) }.getOrDefault(emptyList()) }
        }
        catalogEpisodes = loaded
        catalogSeries.forEach { item -> loaded[item.id]?.takeIf { it.isNotEmpty() }?.let { onRuntimeSync(item.id, it) } }
    }
    fun advance(item: TellaTitle) { onEpisode(item.id, catalogEpisodes[item.id].orEmpty()) }

    @Composable
    fun section(label: String, items: List<TellaTitle>, planned: Boolean = false, showCheck: Boolean = true) {
        Text(label, color = secondary, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = 18.dp, bottom = 10.dp))
        if (items.isEmpty()) {
            Text(if (planned) "Suas séries para começar aparecerão aqui." else "Nenhuma série nesta seção.",
                color = secondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 12.dp, horizontal = 5.dp))
        } else items.forEachIndexed { index, item ->
            val currentEpisode = catalogEpisodes[item.id].orEmpty().firstOrNull {
                it.season == item.season && it.number == item.episode
            }
            val release = releaseInfo[item.id]
            Row(Modifier.fillMaxWidth().height(144.dp).clip(RoundedCornerShape(6.dp)).background(cardBg)
                .clickable { onOpen(item) }.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Poster(item.name, Modifier.width(100.dp).fillMaxHeight(), item.posterUrl, squareCorners = true)
                Column(Modifier.weight(1f).padding(start = 14.dp, end = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(item.name, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            if (planned) {
                                val position = titles.indexOfFirst { it.id == item.id }
                                if (position >= 0) titles[position] = titles[position].copy(status = "watching")
                            } else advance(item)
                        }) {
                        Text("S%02d | E%02d".format(item.season.coerceAtLeast(1), item.episode.coerceAtLeast(1)),
                            color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        if (release != null) {
                            Spacer(Modifier.width(7.dp))
                            Box(Modifier.background(BlueDark, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                                Text("ESTREIA", color = Blue, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                            }
                        }
                    }
                    Text(currentEpisode?.name?.takeIf { it.isNotBlank() }
                        ?: release?.episodeName?.takeIf { it.isNotBlank() }
                        ?: if (item.status == "planned") "Ainda não começou" else "Episódio atual",
                        color = secondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (showCheck) {
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(9.dp))
                            .background(BlueDark)
                            .border(1.dp, Blue, RoundedCornerShape(9.dp))
                            .clickable {
                                if (planned) {
                                    val position = titles.indexOfFirst { it.id == item.id }
                                    if (position >= 0) titles[position] = titles[position].copy(status = "watching")
                                } else advance(item)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✓", color = Blue, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (index != items.lastIndex) Spacer(Modifier.height(10.dp))
        }
    }

    Column(Modifier.fillMaxWidth().background(pageBg).padding(horizontal = 5.dp, vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth().height(58.dp).background(cardBg), verticalAlignment = Alignment.CenterVertically) {
            listOf("watching" to "WATCH LIST", "upcoming" to "UPCOMING").forEach { (key, label) ->
                Column(Modifier.weight(1f).clickable { onTab(key) }.padding(top = 13.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(11.dp))
                    Box(Modifier.fillMaxWidth().height(3.dp).background(if (tab == key) accent else Color.Transparent))
                }
            }
        }
        if (showRecentHistory) {
            val recent = titles.filter { it.type == "series" && it.lastWatchedAt > 0L }
                .sortedByDescending { it.lastWatchedAt }.take(6)
            section("LAST WATCHED", recent)
        }
        if (tab == "watching") {
            section("WATCH NEXT", titles.filter { it.type == "series" && it.status == "watching" })
            section("HAVEN'T STARTED", titles.filter { it.type == "series" && it.status == "planned" }, planned = true)
        } else {
            // Upcoming must contain only episodes with an air date of today or later.
            // Parse the stored date again at display time so stale cached releases never appear.
            val today = java.time.LocalDate.now()
            val upcoming = titles.filter { item ->
                val info = releaseInfo[item.id]
                val releaseDate = info?.date?.let { raw ->
                    runCatching { java.time.LocalDate.parse(raw) }.getOrNull()
                }
                item.type == "series" && item.status != "completed" &&
                    releaseDate != null && !releaseDate.isBefore(today)
            }.sortedBy { releaseInfo[it.id]?.date.orEmpty() }
            section("UPCOMING EPISODES", upcoming, showCheck = false)
        }
    }
}

@Composable
private fun MoviesScreen(titles: List<TellaTitle>, tab: String, showRecentHistory: Boolean, tmdbApiKey: String,
    onTab: (String) -> Unit, onAdd: () -> Unit,
    onAddCatalog: (CatalogShow, Boolean) -> Unit,
    onSetWatched: (CatalogShow, Boolean) -> Unit) {
    val pageBg = Bg
    val cardBg = Panel
    val ink = Txt
    val secondary = Muted
    val accent = Blue
    var selectedMovie by remember { mutableStateOf<CatalogShow?>(null) }
    var similarMovies by remember { mutableStateOf<List<CatalogShow>>(emptyList()) }
    var similarLoading by remember { mutableStateOf(false) }

    LaunchedEffect(selectedMovie, tmdbApiKey) {
        val current = selectedMovie
        if (current == null || tmdbApiKey.isBlank()) {
            similarMovies = emptyList()
            similarLoading = false
            return@LaunchedEffect
        }
        similarLoading = true
        similarMovies = try {
            withContext(Dispatchers.IO) {
                val catalogMatch = if (current.id > 0) current else {
                    val matches = searchTmdbMovies(current.name, tmdbApiKey)
                    matches.firstOrNull { it.name.equals(current.name, ignoreCase = true) }
                        ?: matches.firstOrNull()
                }
                if (catalogMatch != null && catalogMatch.id > 0) getSimilarCatalog(catalogMatch, tmdbApiKey)
                else emptyList()
            }
        } catch (_: Exception) { emptyList() }
        similarLoading = false
    }

    fun openMovie(item: TellaTitle) {
        selectedMovie = CatalogShow(
            id = item.catalogId, name = item.name, year = item.year, genres = item.genre,
            posterUrl = item.posterUrl, summary = item.summary, type = "movie",
            source = item.catalogSource.ifBlank { "tmdb" }
        )
    }

    val currentMovie = selectedMovie
    if (currentMovie != null) {
        val libraryMovie = titles.firstOrNull { item ->
            item.type == "movie" && (
                (currentMovie.id > 0 && item.catalogId == currentMovie.id && item.catalogSource == currentMovie.source &&
                    item.name.equals(currentMovie.name, ignoreCase = true) &&
                    (currentMovie.year <= 0 || item.year <= 0 || item.year == currentMovie.year)) ||
                (item.name.equals(currentMovie.name, ignoreCase = true) &&
                    (currentMovie.year <= 0 || item.year <= 0 || item.year == currentMovie.year))
            )
        }
        val alreadyAdded = libraryMovie != null
        val isWatched = libraryMovie?.status == "completed"
        CatalogDetailScreen(
            show = currentMovie,
            similar = similarMovies.filterNot { it.id == currentMovie.id && it.source == currentMovie.source },
            loadingSimilar = similarLoading,
            alreadyAdded = alreadyAdded,
            onBack = { selectedMovie = null },
            onAdd = { onAddCatalog(currentMovie, false) },
            onSetWatched = { watched ->
                if (alreadyAdded) onSetWatched(currentMovie, watched)
                else onAddCatalog(currentMovie, true)
            },
            isWatched = isWatched,
            onOpenSimilar = { selectedMovie = it }
        )
    } else {
        Column(Modifier.fillMaxWidth().background(pageBg).padding(horizontal = 5.dp, vertical = 5.dp)) {
            Row(Modifier.fillMaxWidth().height(58.dp).background(cardBg), verticalAlignment = Alignment.CenterVertically) {
                listOf("watching" to "WATCH LIST", "completed" to "WATCHED").forEach { (key, label) ->
                    Column(Modifier.weight(1f).clickable { onTab(key) }.padding(top = 13.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(11.dp))
                        Box(Modifier.fillMaxWidth().height(3.dp).background(if (tab == key) accent else Color.Transparent))
                    }
                }
            }
            val movies = titles.filter { it.type == "movie" && it.status == if (tab == "completed") "completed" else "planned" }
            Text(if (tab == "completed") "WATCHED" else "WATCH NEXT", color = secondary, fontSize = 11.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = 18.dp, bottom = 10.dp))
            if (movies.isEmpty()) {
                Text(if (tab == "completed") "Os filmes assistidos aparecerão aqui." else "Seus filmes aparecerão aqui quando forem adicionados pela aba Descobrir.",
                    color = secondary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 12.dp, horizontal = 5.dp))
            } else MovieLibraryRows(movies, ink, secondary, cardBg, ::openMovie, onSetWatched, tab != "completed")
        }
    }
}

@Composable
private fun MovieLibraryRows(
    items: List<TellaTitle>, ink: Color, secondary: Color, cardBg: Color,
    onOpen: (TellaTitle) -> Unit, onSetWatched: (CatalogShow, Boolean) -> Unit, showCheck: Boolean
) {
    items.forEachIndexed { index, item ->
        Row(Modifier.fillMaxWidth().height(144.dp).clip(RoundedCornerShape(6.dp)).background(cardBg)
            .clickable { onOpen(item) }.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Poster(item.name, Modifier.width(100.dp).fillMaxHeight(), item.posterUrl, squareCorners = true)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 6.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(item.name, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text((if (item.year > 0) item.year.toString() else "Filme") +
                    if (item.genre.isNotBlank()) " · " + item.genre else "",
                    color = secondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (item.status == "completed") "Assistido" else "Na lista",
                    color = secondary, fontSize = 12.sp)
            }
            if (showCheck) {
                Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(BlueDark)
                    .border(1.dp, Blue, RoundedCornerShape(9.dp))
                    .clickable {
                        onSetWatched(CatalogShow(
                            id = item.catalogId, name = item.name, year = item.year, genres = item.genre,
                            posterUrl = item.posterUrl, summary = item.summary, type = "movie",
                            source = item.catalogSource.ifBlank { "tmdb" }
                        ), true)
                    }, contentAlignment = Alignment.Center) {
                    Text("✓", color = Blue, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (index != items.lastIndex) Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun MoviePosterOnlyGrid(items: List<TellaTitle>, onOpen: (TellaTitle) -> Unit) {
    items.chunked(3).forEach { rowItems ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            rowItems.forEach { item ->
                Poster(
                    item.name,
                    Modifier.weight(1f).aspectRatio(2f / 2.8f).clickable { onOpen(item) },
                    item.posterUrl
                )
            }
            repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
        }
        Spacer(Modifier.height(15.dp))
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
                    Text(item.name, color = Color(0xFF252525), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2,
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
private fun DiscoverScreen(titles: List<TellaTitle>, search: String, onSearch: (String) -> Unit, tmdbApiKey: String, theTvDbApiKey: String,
    onOpen: (TellaTitle) -> Unit, onAdd: () -> Unit,
    onAddCatalog: (CatalogShow, Boolean) -> Unit,
    onSetWatched: (CatalogShow, Boolean) -> Unit) {
    var catalogType by remember { mutableStateOf("series") }
    var seriesFilter by remember { mutableStateOf("all") }
    var results by remember { mutableStateOf<List<CatalogShow>>(emptyList()) }
    var suggestions by remember { mutableStateOf<List<CatalogShow>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var suggestionsLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var suggestionError by remember { mutableStateOf("") }
    var selectedCatalog by remember { mutableStateOf<CatalogShow?>(null) }
    var similarTitles by remember { mutableStateOf<List<CatalogShow>>(emptyList()) }
    var similarLoading by remember { mutableStateOf(false) }
    LaunchedEffect(selectedCatalog, tmdbApiKey) {
        val current = selectedCatalog
        if (current == null) { similarTitles = emptyList(); return@LaunchedEffect }
        similarLoading = true
        similarTitles = try { withContext(Dispatchers.IO) { getSimilarCatalog(current, tmdbApiKey) } } catch (_: Exception) { emptyList() }
        similarLoading = false
    }
    LaunchedEffect(search, catalogType, tmdbApiKey, theTvDbApiKey) {
        if (search.trim().length < 2) {
            results = emptyList()
            error = ""
            loading = false
            suggestionsLoading = true
            suggestionError = ""
            try {
                suggestions = withContext(Dispatchers.IO) {
                    if (catalogType == "series") getSuggestedTvMaze() else getSuggestedTmdbMovies(tmdbApiKey)
                }
            } catch (_: Exception) {
                suggestions = emptyList()
                suggestionError = if (catalogType == "movie" && tmdbApiKey.isBlank()) "Configure sua chave gratuita do TMDB nas Configurações para ver sugestões de filmes." else "Não foi possível carregar sugestões. Verifique sua conexão."
            }
            suggestionsLoading = false
        } else {
            suggestions = emptyList()
            suggestionError = ""
            kotlinx.coroutines.delay(450)
            loading = true
            error = ""
            try {
                results = withContext(Dispatchers.IO) {
                    if (catalogType == "series") searchAllSeries(search.trim(), theTvDbApiKey)
                    else searchTmdbMovies(search.trim(), tmdbApiKey)
                }
            } catch (_: Exception) {
                results = emptyList()
                error = if (catalogType == "movie" && tmdbApiKey.isBlank()) "Adicione sua chave gratuita do TMDB em Configurações para pesquisar filmes." else "Não foi possível consultar o catálogo. Verifique sua conexão e a chave do TMDB."
            }
            loading = false
        }
    }
    if (selectedCatalog != null) {
        val current = selectedCatalog!!
        val libraryItem = titles.firstOrNull { item ->
            item.type == current.type && (
                (current.id > 0 && item.catalogId == current.id && item.catalogSource == current.source &&
                    item.name.equals(current.name, ignoreCase = true) &&
                    (current.year <= 0 || item.year <= 0 || item.year == current.year)) ||
                (item.name.equals(current.name, ignoreCase = true) &&
                    (current.year <= 0 || item.year <= 0 || item.year == current.year))
            )
        }
        val alreadyAdded = libraryItem != null
        val isWatched = libraryItem?.status == "completed"
        CatalogDetailScreen(
            show = current,
            similar = similarTitles.filterNot { it.id == current.id && it.source == current.source },
            loadingSimilar = similarLoading,
            alreadyAdded = alreadyAdded,
            isWatched = isWatched,
            onBack = { selectedCatalog = null },
            onAdd = { onAddCatalog(current, false) },
            onSetWatched = { watched ->
                if (alreadyAdded) onSetWatched(current, watched)
                else onAddCatalog(current, true)
            },
            onOpenSimilar = { selectedCatalog = it }
        )
    } else {
        PageTitle("Descobrir", "EXPLORE")
        OutlinedTextField(
            value = search, onValueChange = onSearch, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(if (catalogType == "series") "Buscar séries..." else "Buscar filmes...", color = Muted) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Txt, unfocusedTextColor = Txt,
                focusedBorderColor = Line, unfocusedBorderColor = Line,
                cursorColor = Blue, focusedContainerColor = Panel,
                unfocusedContainerColor = Panel
            )
        )
        val chipColors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = BlueDark, selectedLabelColor = Txt,
            containerColor = Color.Transparent, labelColor = Muted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
            FilterChip(selected = catalogType == "series", onClick = { catalogType = "series"; results = emptyList(); error = "" }, label = { Text("Séries") }, colors = chipColors)
            FilterChip(selected = catalogType == "movie", onClick = { catalogType = "movie"; results = emptyList(); error = "" }, label = { Text("Filmes") }, colors = chipColors)
        }
        if (catalogType == "series") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState())) {
                FilterChip(selected = seriesFilter == "all", onClick = { seriesFilter = "all" }, label = { Text("Todas") }, colors = chipColors)
                FilterChip(selected = seriesFilter == "anime", onClick = { seriesFilter = "anime" }, label = { Text("Animes") }, colors = chipColors)
                FilterChip(selected = seriesFilter == "reality", onClick = { seriesFilter = "reality" }, label = { Text("Reality shows") }, colors = chipColors)
            }
        }
        if (search.trim().length >= 2) {
            SectionHeader("RESULTADOS DO CATÁLOGO", if (catalogType == "series") "TVmaze · Séries" else "TMDB · Filmes")
            if (loading) Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Blue) }
            else if (error.isNotBlank()) Text(error, color = Color(0xFFFF7777), fontSize = 12.sp)
            else {
                val visibleResults = if (catalogType == "series") results.filter { show ->
                    when (seriesFilter) {
                        "anime" -> show.genres.contains("Anime", ignoreCase = true)
                        "reality" -> show.format.equals("Reality", ignoreCase = true)
                        else -> true
                    }
                } else results
                if (visibleResults.isEmpty()) EmptyState("Nenhum título encontrado para esse filtro.")
                else CatalogPosterGrid(visibleResults) { selectedCatalog = it }
            }
        } else {
            SectionHeader("SUGESTÕES PARA VOCÊ", if (catalogType == "series") "Séries populares do catálogo" else "Filmes populares do TMDB")
            if (suggestionsLoading) Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Blue) }
            else if (suggestionError.isNotBlank()) Text(suggestionError, color = Muted, fontSize = 12.sp)
            else {
                val visibleSuggestions = if (catalogType == "series") suggestions.filter { show ->
                    when (seriesFilter) {
                        "anime" -> show.genres.contains("Anime", ignoreCase = true)
                        "reality" -> show.format.equals("Reality", ignoreCase = true)
                        else -> true
                    }
                } else suggestions
                if (visibleSuggestions.isEmpty()) EmptyState("Nenhuma sugestão disponível para esse filtro.")
                else CatalogPosterGrid(visibleSuggestions) { selectedCatalog = it }
            }
        }
    }
}

@Composable
private fun CatalogPosterGrid(items: List<CatalogShow>, light: Boolean = false, onOpen: (CatalogShow) -> Unit) {
    items.chunked(3).forEach { rowItems ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            rowItems.forEach { show ->
                Column(Modifier.weight(1f).clickable { onOpen(show) }) {
                    Poster(show.name, Modifier.fillMaxWidth().aspectRatio(0.68f), show.posterUrl)
                    Text(show.name, color = if (light) Color(0xFF252525) else Txt, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
                }
            }
            repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun MovieDetailActions(
    alreadyAdded: Boolean,
    isWatched: Boolean,
    onAdd: () -> Unit,
    onSetWatched: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val green = Color(0xFF00E85B)
    val outline = Color(0xFF555555)
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (!alreadyAdded) {
            Box(
                Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(50))
                    .background(Color.White).clickable(onClick = onAdd),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BookmarkGlyph(Color(0xFF111111), filled = false, size = 22.dp)
                    Text("Adicionar à lista", color = Color(0xFF111111), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                Modifier.size(48.dp).clip(CircleShape).border(2.dp, outline, CircleShape)
                    .clickable { onSetWatched(true) },
                contentAlignment = Alignment.Center
            ) {
                Text("✓", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Normal)
            }
        } else {
            Box(
                Modifier.size(48.dp).clip(CircleShape).border(2.dp, green, CircleShape)
                    .clickable { onSetWatched(!isWatched) },
                contentAlignment = Alignment.Center
            ) {
                BookmarkGlyph(green, filled = true, size = 24.dp)
            }
            Box(
                Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(50))
                    .border(2.dp, outline, RoundedCornerShape(50))
                    .clickable { onSetWatched(!isWatched) },
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isWatched) Text("✓", color = Color.White, fontSize = 18.sp)
                    Text(if (isWatched) "Assistido" else "Marcar como visto",
                        color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun BookmarkGlyph(color: Color, filled: Boolean, size: androidx.compose.ui.unit.Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val shape = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.22f, h * 0.08f)
            lineTo(w * 0.78f, h * 0.08f)
            quadraticTo(w * 0.86f, h * 0.08f, w * 0.86f, h * 0.18f)
            lineTo(w * 0.86f, h * 0.92f)
            lineTo(w * 0.50f, h * 0.68f)
            lineTo(w * 0.14f, h * 0.92f)
            lineTo(w * 0.14f, h * 0.18f)
            quadraticTo(w * 0.14f, h * 0.08f, w * 0.22f, h * 0.08f)
            close()
        }
        if (filled) drawPath(shape, color)
        else drawPath(shape, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
    }
}

@Composable
private fun CatalogDetailScreen(show: CatalogShow, similar: List<CatalogShow>, loadingSimilar: Boolean, alreadyAdded: Boolean, isWatched: Boolean, onBack: () -> Unit, onAdd: () -> Unit, onSetWatched: (Boolean) -> Unit, onOpenSimilar: (CatalogShow) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("‹", color = Txt, fontSize = 32.sp, modifier = Modifier.clickable(onClick = onBack).padding(end = 16.dp))
        Text("Detalhes", color = Txt, fontSize = 21.sp, fontWeight = FontWeight.Bold)
    }
    Box(Modifier.fillMaxWidth().height(330.dp).clip(RoundedCornerShape(18.dp)).background(Panel2)) {
        if (show.posterUrl.isNotBlank()) AsyncImage(model = highResolutionPosterUrl(show.posterUrl), contentDescription = "Pôster de " + show.name, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE090C12)))))
        Text(show.name, color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.align(Alignment.BottomStart).padding(20.dp))
    }
    if (show.type == "movie") {
        MovieDetailActions(
            alreadyAdded = alreadyAdded,
            isWatched = isWatched,
            onAdd = onAdd,
            onSetWatched = onSetWatched,
            modifier = Modifier.padding(top = 18.dp)
        )
    } else {
        Button(onClick = onAdd, enabled = !alreadyAdded, modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (alreadyAdded) Panel2 else Blue,
                contentColor = if (alreadyAdded) Muted else Color(0xFF071426))) {
            Text(if (alreadyAdded) "Já está na sua biblioteca" else "＋  Adicionar à lista", fontWeight = FontWeight.Bold)
        }
    }
    Text((if (show.year > 0) "Lançamento · " + show.year else "Ano não informado") + (if (show.type == "series") " · Série" else " · Filme"), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 20.dp))
    if (show.summary.isNotBlank()) Text(show.summary, color = Txt, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 12.dp))
    if (show.genres.isNotBlank()) Text(show.genres, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
    SectionHeader("OUTRAS PESSOAS TAMBÉM ASSISTIRAM", "Títulos parecidos por gênero")
    if (loadingSimilar) Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Blue) }
    else if (similar.isEmpty()) EmptyState("Ainda não há recomendações semelhantes disponíveis.")
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        similar.forEach { item ->
            Column(Modifier.width(112.dp).clickable { onOpenSimilar(item) }) {
                Poster(item.name, Modifier.fillMaxWidth().height(158.dp), item.posterUrl)
                Text(item.name, color = Txt, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                Text(if (item.year > 0) item.year.toString() else "", color = Muted, fontSize = 10.sp)
            }
        }
    }
}
@Composable
private fun ProfileScreen(titles: List<TellaTitle>, onStat: (String) -> Unit, onEdit: () -> Unit, onOpen: (TellaTitle) -> Unit, onFavoriteChange: (TellaTitle, Boolean) -> Unit) {
    val context = LocalContext.current
    val stats = calculateLibraryStats(titles)
    val totalWatchedMinutes = titles.filter { it.type == "series" }.sumOf { it.watchedMinutes.coerceAtLeast(0) }
    val watchedMonths = totalWatchedMinutes / (60 * 24 * 30)
    val watchedDays = (totalWatchedMinutes % (60 * 24 * 30)) / (60 * 24)
    val watchedHours = (totalWatchedMinutes % (60 * 24)) / 60
    val series = titles.filter { it.type == "series" }
    val movies = titles.filter { it.type == "movie" }
    val favoriteSeries = series.filter { it.favorite }
    val favoriteMovies = movies.filter { it.favorite }
    var picker by remember { mutableStateOf<String?>(null) }
    val profilePrefs = remember { context.getSharedPreferences("tella_profile", Context.MODE_PRIVATE) }
    var profilePhotoUri by remember { mutableStateOf(profilePrefs.getString("photo_uri", null)) }
    var profileCoverUri by remember { mutableStateOf(profilePrefs.getString("cover_uri", null)) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            profilePhotoUri = uri.toString()
            profilePrefs.edit().putString("photo_uri", profilePhotoUri).apply()
        }
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            profileCoverUri = uri.toString()
            profilePrefs.edit().putString("cover_uri", profileCoverUri).apply()
        }
    }
    val customLists = remember { mutableStateListOf<TellaCustomList>().apply { addAll(loadCustomLists(context)) } }
    var editingListId by remember { mutableStateOf<Long?>(null) }
    var showListEditor by remember { mutableStateOf(false) }
    var listName by remember { mutableStateOf("") }
    var selectedTitleIds by remember { mutableStateOf<Set<Int>>(emptySet()) }

    fun persistLists() { saveCustomLists(context, customLists.toList()) }
    fun startNewList() {
        showListEditor = true
        editingListId = null
        listName = ""
        selectedTitleIds = emptySet()
    }
    fun startEditList(list: TellaCustomList) {
        showListEditor = true
        editingListId = list.id
        listName = list.name
        selectedTitleIds = list.titleIds.toSet()
    }

    PageTitle("Perfil", "SUA CONTA")
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 18.dp)) {
        Box(Modifier.fillMaxWidth().height(142.dp).clip(RoundedCornerShape(16.dp))
            .background(Panel2).border(1.dp, Line, RoundedCornerShape(16.dp))) {
            if (!profileCoverUri.isNullOrBlank()) {
                AsyncImage(model = Uri.parse(profileCoverUri), contentDescription = "Capa do perfil",
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC090C12)))))
            }
            TextButton(onClick = { coverPicker.launch(arrayOf("image/*")) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)) {
                Text(if (profileCoverUri.isNullOrBlank()) "＋ Adicionar capa" else "✎ Alterar capa",
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(82.dp).clip(CircleShape).background(Color(0xFF172B49))
                .border(2.dp, Color(0xFF34547B), CircleShape).clickable { photoPicker.launch(arrayOf("image/*")) },
                contentAlignment = Alignment.Center) {
                if (!profilePhotoUri.isNullOrBlank()) {
                    AsyncImage(model = Uri.parse(profilePhotoUri), contentDescription = "Foto de perfil",
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Text("J", color = Color(0xFFC9DDFF), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text("Meu perfil", color = Txt, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(top = 9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { photoPicker.launch(arrayOf("image/*")) }) {
                    Text("FOTO DE PERFIL", color = Blue, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onEdit) {
                    Text("EDITAR", color = Blue, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(16.dp)).background(Panel)
                .border(1.dp, Line, RoundedCornerShape(16.dp))
                .clickable { onStat("Tempo assistido") }.padding(12.dp)
        ) {
            Text("TEMPO ASSISTIDO", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(
                    watchedMonths.toString().padStart(2, '0') to "Meses",
                    watchedDays.toString().padStart(2, '0') to "Dias",
                    watchedHours.toString().padStart(2, '0') to "Horas"
                ).forEach { (value, label) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(value, color = Txt, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(label, color = Muted, fontSize = 9.sp)
                    }
                }
            }
        }
        Column(
            Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(16.dp)).background(Panel)
                .border(1.dp, Line, RoundedCornerShape(16.dp))
                .padding(12.dp)
        ) {
            Text("EPISÓDIOS ASSISTIDOS", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stats.watchedEpisodes.toString(), color = Txt, fontSize = 27.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
        }
    }
    ProfileTitleRow("Séries", series.size)
    if (series.isEmpty()) EmptyState("Suas séries adicionadas aparecerão aqui.")
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        series.forEach { item ->
            Column(Modifier.width(112.dp).clickable { onOpen(item) }) {
                Poster(item.name, Modifier.fillMaxWidth().height(158.dp), item.posterUrl)
                Text(item.name, color = Txt, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
            }
        }
    }

    ProfileTitleRow("Minhas listas", customLists.size)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        customLists.forEach { list ->
            val entries = titles.filter { it.id in list.titleIds }
            Column(Modifier.width(112.dp).clickable { startEditList(list) }) {
                Box(Modifier.fillMaxWidth().height(158.dp).clip(RoundedCornerShape(12.dp))
                    .background(Panel).border(1.dp, Line, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center) {
                    val cover = entries.firstOrNull()
                    if (cover != null) {
                        Poster(cover.name, Modifier.fillMaxSize(), cover.posterUrl)
                    } else {
                        Text("☷", color = Blue, fontSize = 34.sp)
                    }
                }
                Text(list.name, color = Txt, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 7.dp))
                Text("${entries.size} títulos", color = Muted, fontSize = 10.sp)
            }
        }
        Column(Modifier.width(112.dp)) {
            Box(Modifier.fillMaxWidth().height(158.dp).clip(RoundedCornerShape(12.dp))
                .border(1.dp, Muted.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                .clickable { startNewList() }, contentAlignment = Alignment.Center) {
                Text("+", color = Blue, fontSize = 38.sp, fontWeight = FontWeight.Light)
            }
            Text("Criar lista", color = Txt, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
        }
    }

    ProfileTitleRow("Séries favoritas", favoriteSeries.size)
    if (favoriteSeries.isEmpty()) FavoriteAddTile { picker = "series" }
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        favoriteSeries.forEach { item -> FavoritePoster(item, onOpen) { onFavoriteChange(item, false) } }
        FavoriteAddTile { picker = "series" }
    }
    ProfileTitleRow("Filmes", movies.size)
    if (movies.isEmpty()) EmptyState("Seus filmes adicionados aparecerão aqui.")
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        movies.forEach { item ->
            Column(Modifier.width(112.dp).clickable { onOpen(item) }) {
                Poster(item.name, Modifier.fillMaxWidth().height(158.dp), item.posterUrl)
                Text(item.name, color = Txt, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                Text(if (item.status == "completed") "Visto ✓" else statusText(item.status), color = Muted, fontSize = 10.sp)
            }
        }
    }
    ProfileTitleRow("Filmes favoritos", favoriteMovies.size)
    if (favoriteMovies.isEmpty()) FavoriteAddTile { picker = "movie" }
    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        favoriteMovies.forEach { item -> FavoritePoster(item, onOpen) { onFavoriteChange(item, false) } }
        FavoriteAddTile { picker = "movie" }
    }

    if (showListEditor) {
        val editing = customLists.firstOrNull { it.id == editingListId }
        AlertDialog(
            onDismissRequest = { showListEditor = false; showListEditor = false; editingListId = null; listName = "" },
            containerColor = Panel,
            title = { Text(if (editing == null) "Criar lista personalizada" else "Editar lista", color = Txt) },
            text = {
                Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = listName, onValueChange = { listName = it },
                        label = { Text("Nome da lista") }, singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Txt, unfocusedTextColor = Txt,
                            focusedBorderColor = Blue, unfocusedBorderColor = Line, focusedLabelColor = Blue,
                            unfocusedLabelColor = Muted, cursorColor = Blue))
                    Text("Adicionar títulos", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    if (titles.isEmpty()) Text("Adicione séries ou filmes à biblioteca primeiro.", color = Muted)
                    titles.forEach { item ->
                        val checked = item.id in selectedTitleIds
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable { selectedTitleIds = if (checked) selectedTitleIds - item.id else selectedTitleIds + item.id }
                            .padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Poster(item.name, Modifier.size(width = 38.dp, height = 52.dp), item.posterUrl)
                            Text(item.name, color = Txt, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(horizontal = 9.dp))
                            Checkbox(checked = checked, onCheckedChange = {
                                selectedTitleIds = if (it) selectedTitleIds + item.id else selectedTitleIds - item.id
                            }, colors = CheckboxDefaults.colors(checkedColor = Blue))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (listName.isNotBlank()) {
                        val updated = TellaCustomList(editingListId ?: System.currentTimeMillis(), listName.trim(), selectedTitleIds.toList())
                        if (editing == null) customLists.add(updated)
                        else {
                            val index = customLists.indexOfFirst { it.id == editing.id }
                            if (index >= 0) customLists[index] = updated
                        }
                        persistLists()
                        showListEditor = false
                        editingListId = null
                        listName = ""
                    }
                }, enabled = listName.isNotBlank()) { Text("Salvar", color = Blue) }
            },
            dismissButton = {
                Row {
                    if (editing != null) TextButton(onClick = {
                        customLists.removeAll { it.id == editing.id }; persistLists()
                        editingListId = null; listName = ""
                    }) { Text("Excluir", color = Color(0xFFFF7777)) }
                    TextButton(onClick = { editingListId = null; listName = "" }) { Text("Cancelar", color = Muted) }
                }
            }
        )
    }
    picker?.let { type ->
        val candidates = titles.filter { it.type == type && !it.favorite }
        AlertDialog(onDismissRequest = { picker = null }, containerColor = Panel,
            title = { Text(if (type == "series") "Adicionar série favorita" else "Adicionar filme favorito", color = Txt) },
            text = {
                if (candidates.isEmpty()) Text("Não há outros títulos desse tipo na biblioteca.", color = Muted)
                else Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    candidates.forEach { item ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable { onFavoriteChange(item, true); picker = null }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Poster(item.name, Modifier.width(54.dp).height(78.dp), item.posterUrl)
                            Text(item.name, color = Txt, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picker = null }) { Text("Fechar", color = Blue) } })
    }
}

@Composable
private fun ProfileTitleRow(title: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Txt, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(count.toString() + "  ›", color = Muted, fontSize = 14.sp)
    }
}

@Composable
private fun FavoriteAddTile(onClick: () -> Unit) {
    Box(Modifier.width(112.dp).height(158.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, Muted.copy(alpha = 0.35f), RoundedCornerShape(12.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text("+", color = Muted, fontSize = 38.sp, fontWeight = FontWeight.Light)
    }
}

@Composable
private fun FavoritePoster(title: TellaTitle, onOpen: (TellaTitle) -> Unit, onRemove: () -> Unit) {
    Column(Modifier.width(112.dp)) {
        Box {
            Poster(title.name, Modifier.fillMaxWidth().height(158.dp).clickable { onOpen(title) }, title.posterUrl)
            Text("×", color = Txt, fontSize = 18.sp, modifier = Modifier.align(Alignment.TopEnd).clip(CircleShape).background(Color(0xAA090C12)).clickable(onClick = onRemove).padding(horizontal = 8.dp, vertical = 2.dp))
        }
        Text(title.name, color = Txt, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable
private fun StatisticsScreen(titles: List<TellaTitle>, onBack: () -> Unit, onOpen: (TellaTitle) -> Unit) {
    val stats = calculateLibraryStats(titles)
    val now = System.currentTimeMillis()
    val dayMs = 86400000L
    val activity = titles.filter { it.lastWatchedAt > 0L }
    val last7 = activity.count { now - it.lastWatchedAt < 7 * dayMs }
    val last30 = activity.count { now - it.lastWatchedAt < 30 * dayMs }
    val series = titles.filter { it.type == "series" }
    val movies = titles.filter { it.type == "movie" }
    val completedMovies = movies.filter { it.status == "completed" }
    val rated = titles.filter { it.rating in 1..5 }.sortedByDescending { it.rating }
    var chartMode by remember { mutableStateOf("Registros") }

    Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("‹", color = Txt, fontSize = 32.sp, modifier = Modifier.clickable(onClick = onBack).padding(end = 18.dp))
        Text("Estatísticas", color = Txt, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF142B48), Color(0xFF351D32)))).padding(20.dp)) {
        Text("SUA VIDA NA FRENTE DA TV", color = Color(0xFF9BC7FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(stats.estimatedHours.toString() + " horas", color = Txt, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 10.dp))
        Text(stats.watchedEpisodes.toString() + " episódios assistidos", color = Color(0xFFC4CEDB), fontSize = 14.sp)
        Text("Tempo calculado pela duração real dos episódios cadastrados no catálogo.", color = Color(0xFFD6DCE6), fontSize = 10.sp, modifier = Modifier.padding(top = 18.dp))
    }
    SectionHeader("ATIVIDADE")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        StatMetricCard("ÚLTIMOS 7 DIAS", last7.toString(), "títulos com registro", Modifier.weight(1f))
        StatMetricCard("ÚLTIMOS 30 DIAS", last30.toString(), "títulos com registro", Modifier.weight(1f))
    }
    Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        StatMetricCard("MÉDIA DIÁRIA", String.format(java.util.Locale.getDefault(), "%.1f", last7 / 7.0), "registros por dia", Modifier.weight(1f))
        StatMetricCard("NA BIBLIOTECA", titles.size.toString(), "títulos cadastrados", Modifier.weight(1f))
    }
    SectionHeader("EXIBIÇÕES POR SEMANA")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Panel2).padding(4.dp)) {
        listOf("Registros", "Tempo assistido").forEach { mode ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(if (chartMode == mode) BlueDark else Color.Transparent)
                .clickable { chartMode = mode }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                Text(mode, color = if (chartMode == mode) Txt else Muted, fontSize = 11.sp)
            }
        }
    }
    val counts = (6 downTo 0).map { offset ->
        val start = now - (offset + 1) * dayMs
        val end = now - offset * dayMs
        activity.count { it.lastWatchedAt in start until end }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(14.dp)) {
        Text(if (chartMode == "Registros") counts.sum().toString() + " registros nos últimos 7 dias" else (stats.watchedMinutes / 60).toString() + "h de séries assistidas",
            color = Txt, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().height(112.dp).padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
            val labels = listOf("7d", "6d", "5d", "4d", "3d", "2d", "Hoje")
            counts.forEachIndexed { index, count ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    Box(Modifier.width(18.dp).height((12 + count * 18).coerceAtMost(76).dp).clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)).background(Blue))
                    Text(labels[index], color = Muted, fontSize = 8.sp, modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    }
    SectionHeader("SEUS DIAS", "Dias com atividade registrada")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(13.dp)) {
        Text("Últimos 28 dias", color = Muted, fontSize = 10.sp)
        (27 downTo 0).toList().chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                week.forEach { offset ->
                    val start = now - offset * dayMs
                    val active = activity.any { it.lastWatchedAt in start until (start + dayMs) }
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(3.dp)).background(if (active) Blue else Panel2))
                }
            }
            Spacer(Modifier.height(5.dp))
        }
        Text("Marca os dias em que há um registro de título assistido.", color = Muted, fontSize = 9.sp)
    }
    SectionHeader("HALL DA FAMA")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        StatMetricCard("EPISÓDIOS VISTOS", stats.watchedEpisodes.toString(), "em todas as séries", Modifier.weight(1f))
        StatMetricCard("FILMES VISTOS", stats.completedMovies.toString(), "filmes concluídos", Modifier.weight(1f))
    }
    SectionHeader("PARA FICAR EM DIA")
    StatMetricCard("EPISÓDIOS PENDENTES", stats.pendingEpisodes.toString(), "somados nas suas séries", Modifier.fillMaxWidth())
    SectionHeader("SUAS SÉRIES")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatMetricCard("EM ANDAMENTO", stats.watchingSeries.toString(), "séries", Modifier.weight(1f))
        StatMetricCard("CONCLUÍDAS", stats.completedSeries.toString(), "séries", Modifier.weight(1f))
        StatMetricCard("NA LISTA", stats.plannedSeries.toString(), "séries", Modifier.weight(1f))
    }
    SectionHeader("SEUS FILMES")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatMetricCard("ASSISTIDOS", completedMovies.size.toString(), "filmes", Modifier.weight(1f))
        StatMetricCard("NA WATCHLIST", movies.count { it.status != "completed" }.toString(), "filmes", Modifier.weight(1f))
    }
    SectionHeader("SEU GOSTO")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(14.dp)) {
        Text("Série com mais episódios vistos", color = Muted, fontSize = 10.sp)
        Text(series.maxByOrNull { it.watched }?.name ?: "Ainda sem dados", color = Txt, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 10.dp))
        Text("Gêneros mais presentes", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        if (stats.genres.isEmpty()) Text("Adicione gêneros aos títulos para ver esta análise.", color = Muted, fontSize = 10.sp)
        else stats.genres.forEach { (genre, count) -> TellaStatBar(genre, count, stats.genres.maxOf { it.second }, Blue) }
    }
    SectionHeader("MAIORES AVALIAÇÕES")
    if (rated.isEmpty()) EmptyState("Avalie seus títulos para ver suas maiores notas.")
    else MovieGrid(rated.take(6), onOpen)
}

@Composable
private fun StatMetricCard(title: String, value: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(14.dp)).padding(13.dp)) {
        Text(title, color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Text(value, color = Txt, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
        Text(subtitle, color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 3.dp))
    }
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

private fun highResolutionPosterUrl(url: String): String {
    if (url.isBlank()) return url
    return when {
        url.contains("image.tmdb.org/t/p/w500/") -> url.replace("/t/p/w500/", "/t/p/original/")
        url.contains("image.tmdb.org/t/p/w342/") -> url.replace("/t/p/w342/", "/t/p/original/")
        url.contains("image.tmdb.org/t/p/w185/") -> url.replace("/t/p/w185/", "/t/p/original/")
        url.contains("tvmaze.com") && url.contains("/medium_portrait/") -> url.replace("/medium_portrait/", "/original_untouched/")
        url.contains("tvmaze.com") && url.contains("/medium_") -> url.replace("/medium_", "/original_")
        else -> url
    }
}

@Composable
private fun Poster(name: String, modifier: Modifier = Modifier, posterUrl: String = "", squareCorners: Boolean = false) {
    val palette = when (name.firstOrNull()?.uppercaseChar()) {
        'D', 'S' -> listOf(Color(0xFF234E76), Color(0xFF111827), Color(0xFFB36B3D))
        'T', 'A' -> listOf(Color(0xFF9B4E55), Color(0xFF321D38), Color(0xFFE6A46C))
        'R', 'V' -> listOf(Color(0xFF416D6B), Color(0xFF162A36), Color(0xFFC1A46B))
        else -> listOf(Color(0xFF6752A0), Color(0xFF1D1B39), Color(0xFFD5A3CE))
    }
    Box(modifier.clip(if (squareCorners) RoundedCornerShape(0.dp) else RoundedCornerShape(8.dp))
        .background(Brush.linearGradient(palette)), contentAlignment = Alignment.Center) {
        if (posterUrl.isNotBlank()) {
            AsyncImage(model = highResolutionPosterUrl(posterUrl), contentDescription = "Pôster de $name", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(name.take(16).uppercase(), color = Color(0xFFD9E8FF), fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EmptyState(message: String, light: Boolean = false) {
    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
        Text(message, color = if (light) Color(0xFF777777) else Muted, fontSize = 12.sp)
    }
}

@Composable
private fun SettingsScreen(
    accountName: String,
    accountEmail: String,
    isSignedIn: Boolean,
    syncStatus: String,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    onSaveApiKey: () -> Unit,
    theTvDbApiKey: String,
    onTheTvDbApiKeyChange: (String) -> Unit,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onSync: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().widthIn(max = 520.dp).background(Bg)
    ) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("‹", color = Blue, fontSize = 34.sp,
                modifier = Modifier.clickable(onClick = onBack).padding(end = 18.dp))
            Text("Configurações", color = Txt, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsSectionTitle("CONTA")
            SettingsCard {
                Row(
                    Modifier.fillMaxWidth().clickable { if (!isSignedIn) onSignIn() }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(BlueDark),
                        contentAlignment = Alignment.Center) {
                        Text("J", color = Color(0xFFD9E8FF), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(if (isSignedIn) accountName else "Conta pessoal", color = Txt,
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (isSignedIn) accountEmail.ifBlank { "Conta conectada" } else "Conecte sua conta para sincronizar",
                            color = Muted, fontSize = 11.sp)
                    }
                    Text(if (isSignedIn) "Conectada" else "Conectar", color = Blue, fontSize = 11.sp)
                }
                HorizontalDivider(color = Line)
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onSync).padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("⟳", color = Blue, fontSize = 22.sp, modifier = Modifier.width(38.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Sincronização", color = Txt, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(syncStatus, color = Muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text("›", color = Muted, fontSize = 24.sp)
                }
                if (isSignedIn) {
                    HorizontalDivider(color = Line)
                    TextButton(onClick = onSignOut) { Text("Desconectar conta Google", color = Muted) }
                }
            }

            SettingsSectionTitle("CATÁLOGOS")
            SettingsCard {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text("Filmes · TMDB", color = Txt, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Chave da API para pesquisar filmes e carregar sugestões", color = Muted, fontSize = 11.sp)
                    OutlinedTextField(
                        value = apiKey, onValueChange = onApiKeyChange,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        singleLine = true, placeholder = { Text("Cole sua chave TMDB") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Txt, unfocusedTextColor = Txt,
                            focusedBorderColor = Blue, unfocusedBorderColor = Line,
                            cursorColor = Blue, focusedContainerColor = Panel,
                            unfocusedContainerColor = Panel
                        )
                    )
                    HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = 10.dp))
                    Text("Séries · TheTVDB", color = Txt, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Chave de projeto da API TheTVDB V4. Opcional; AniList funciona sem chave.", color = Muted, fontSize = 11.sp)
                    OutlinedTextField(
                        value = theTvDbApiKey, onValueChange = onTheTvDbApiKeyChange,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        singleLine = true, placeholder = { Text("Cole sua chave TheTVDB") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Txt, unfocusedTextColor = Txt,
                            focusedBorderColor = Blue, unfocusedBorderColor = Line,
                            cursorColor = Blue, focusedContainerColor = Panel,
                            unfocusedContainerColor = Panel
                        )
                    )
                    TextButton(onClick = onSaveApiKey) { Text("Salvar chaves", color = Blue) }
                }
            }

            SettingsSectionTitle("SOBRE O TELLA")
            SettingsCard {
                SettingsEntry("ⓘ", "Versão", "TELLA v${BuildConfig.VERSION_NAME}")
                HorizontalDivider(color = Line, modifier = Modifier.padding(start = 42.dp))
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Text("Atualizações", color = Txt, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Verifique se existe uma nova versão do aplicativo", color = Muted, fontSize = 11.sp)
                    TellaUpdateCheck()
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(5.dp).height(22.dp).clip(RoundedCornerShape(4.dp)).background(Blue))
        Text(title, color = Txt, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Panel2)
            .border(1.dp, Line, RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
        content = content
    )
}

@Composable
private fun SettingsEntry(icon: String, title: String, subtitle: String, trailing: String = "") {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, color = Blue, fontSize = 23.sp, modifier = Modifier.width(42.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Txt, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 12.sp)
        }
        if (trailing.isNotBlank()) Text(trailing, color = Muted, fontSize = 11.sp)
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