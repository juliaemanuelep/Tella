package com.juliaemanuelep.tella

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private data class TellaRelease(val versionCode: Int, val versionName: String, val apkUrl: String)

@Composable
fun TellaUpdateCheck() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var available by remember { mutableStateOf<TellaRelease?>(null) }
    var downloaded by remember { mutableStateOf<File?>(null) }

    fun installApk(file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            status = "Permita instalações pelo TELLA e toque novamente em Verificar atualizações."
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    Column {
        Button(
            onClick = {
                if (downloaded?.exists() == true) {
                    installApk(downloaded!!)
                } else {
                    scope.launch {
                        checking = true
                        status = "Verificando..."
                        try {
                            val release = withContext(Dispatchers.IO) { fetchLatestTellaRelease() }
                            if (release.versionCode <= BuildConfig.VERSION_CODE) {
                                status = "O TELLA já está atualizado."
                            } else {
                                available = release
                                status = ""
                            }
                        } catch (_: Exception) {
                            status = "Não foi possível verificar atualizações. Tente novamente."
                        } finally {
                            checking = false
                        }
                    }
                }
            },
            enabled = !checking,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (checking) CircularProgressIndicator()
            else Text(if (downloaded?.exists() == true) "Instalar atualização baixada" else "Verificar atualizações")
        }
        if (status.isNotBlank()) Text(status)
    }

    available?.let { release ->
        AlertDialog(
            onDismissRequest = { if (!checking) available = null },
            title = { Text("Atualização disponível") },
            text = { Text("Nova versão ${release.versionName}. Deseja baixar e instalar agora?") },
            confirmButton = {
                TextButton(
                    enabled = !checking,
                    onClick = {
                        scope.launch {
                            checking = true
                            try {
                                val file = withContext(Dispatchers.IO) { downloadTellaApk(release.apkUrl, context.cacheDir) }
                                downloaded = file
                                available = null
                                installApk(file)
                            } catch (_: Exception) {
                                status = "Falha ao baixar a atualização. Verifique sua conexão e tente novamente."
                            } finally {
                                checking = false
                            }
                        }
                    }
                ) { Text(if (checking) "Baixando..." else "Baixar e instalar") }
            },
            dismissButton = { TextButton(onClick = { available = null }) { Text("Depois") } }
        )
    }
}

private fun fetchLatestTellaRelease(): TellaRelease {
    val connection = URL("https://api.github.com/repos/juliaemanuelep/Tella/releases/latest")
        .openConnection() as HttpURLConnection
    connection.connectTimeout = 15000
    connection.readTimeout = 15000
    connection.setRequestProperty("Accept", "application/vnd.github+json")
    connection.setRequestProperty("User-Agent", "TELLA-Android")
    return try {
        if (connection.responseCode !in 200..299) throw IllegalStateException("GitHub indisponível")
        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val tag = json.optString("tag_name").removePrefix("v")
        val code = tag.toIntOrNull() ?: throw IllegalStateException("Versão inválida")
        val assets = json.optJSONArray("assets") ?: throw IllegalStateException("APK não encontrado")
        var apkUrl = ""
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.optString("name") == "tella.apk") {
                apkUrl = asset.optString("browser_download_url")
                break
            }
        }
        if (apkUrl.isBlank()) throw IllegalStateException("APK não encontrado")
        TellaRelease(code, json.optString("name").ifBlank { "2.0.$code" }, apkUrl)
    } finally {
        connection.disconnect()
    }
}

private fun downloadTellaApk(url: String, cacheDir: File): File {
    val directory = File(cacheDir, "updates").apply { mkdirs() }
    val output = File(directory, "tella-update.apk")
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 20000
    connection.readTimeout = 30000
    connection.instanceFollowRedirects = true
    return try {
        if (connection.responseCode !in 200..299) throw IllegalStateException("Download indisponível")
        connection.inputStream.use { input -> output.outputStream().use { input.copyTo(it) } }
        if (output.length() < 1_000_000) {
            output.delete()
            throw IllegalStateException("Arquivo APK inválido")
        }
        output
    } finally {
        connection.disconnect()
    }
}
