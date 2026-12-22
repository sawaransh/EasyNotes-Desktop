package com.sawaransh.lilacnotes

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.security.MessageDigest

private const val repo = "sawaransh/LilacNotes"
private val versionPattern = Regex("""v(\d{1,6})\.(\d{1,6})\.(\d{1,6})""")
private data class Release(val tag:String, val url:String, val hash:String, val size:Long)
private fun connection(url:String) = (URL(url).openConnection() as HttpsURLConnection).apply {
    connectTimeout = 10000
    readTimeout = 25000
    setRequestProperty("User-Agent", "LilacNotes-Android")
}
private fun latest(context:Context): Release? {
    val c = connection("https://api.github.com/repos/$repo/releases/latest")
    val json = try { JSONObject(c.inputStream.bufferedReader().use { it.readText() }) }
        finally { c.disconnect() }
    check(!json.getBoolean("draft") && !json.getBoolean("prerelease"))
    val tag = json.getString("tag_name")
    require(versionPattern.matches(tag))
    val installed = BuildConfig.VERSION_NAME.substringBefore('-').split('.').map { it.toInt() }
    val next = tag.drop(1).split('.').map { it.toInt() }
    if ((next.indices.firstOrNull { next[it] != installed[it] }?.let { next[it] > installed[it] }) != true) return null
    val name = "LilacNotes.apk"
    val assets = json.getJSONArray("assets")
    val asset = (0 until assets.length()).map { assets.getJSONObject(it) }.single { it.getString("name") == name }
    val url = "https://github.com/$repo/releases/download/$tag/$name"
    require(asset.getString("browser_download_url") == url)
    return Release(tag,url,asset.getString("digest"),asset.getLong("size"))
}
private fun download(ctx:Context,r:Release):File {
    require(r.size in 1L..100_000_000L)
    val dir = File(ctx.cacheDir,"updates").apply { mkdirs() }
    val file = File(dir,"LilacNotes.apk")
    val temp = File(dir,"pending.apk")
    val digest = MessageDigest.getInstance("SHA-256")
    val c = connection(r.url)
    try {
        c.inputStream.use { input ->
            temp.outputStream().use { out ->
                val buffer = ByteArray(65536)
                var count = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    count += n
                    require(count <= r.size)
                    out.write(buffer,0,n)
                    digest.update(buffer,0,n)
                }
                require(count == r.size)
            }
        }
        require("sha256:" + digest.digest().joinToString("") { "%02x".format(it) } == r.hash)
        val pm = ctx.packageManager
        val flags = android.content.pm.PackageManager.GET_SIGNATURES
        val apk = checkNotNull(pm.getPackageArchiveInfo(temp.path,flags))
        val current = pm.getPackageInfo(ctx.packageName,flags)
        require(apk.packageName == ctx.packageName && apk.versionCode > current.versionCode)
        require(apk.versionName?.substringBefore('-') == r.tag.drop(1))
        require(!apk.signatures.isNullOrEmpty() && apk.signatures.contentEquals(current.signatures))
        check(temp.renameTo(file))
        return file
    } finally { c.disconnect(); temp.delete() }
}

private object Updates {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var visible by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var status by mutableStateOf("")
    var release by mutableStateOf<Release?>(null)
    var verified by mutableStateOf<File?>(null)
    fun run(ctx:Context, manual:Boolean, fetch:Release? = null) {
        if (busy) { if (manual) visible = true; return }
        val prefs = ctx.getSharedPreferences("updates",0)
        if (!manual && ((!prefs.getBoolean("check",true) && !prefs.getBoolean("download",false)) ||
            System.currentTimeMillis()-prefs.getLong("last",0) < 86400000)) return
        busy = true
        visible = manual
        status = "Checking GitHub…"
        verified = null
        release = null
        scope.launch {
            try {
                val r = fetch ?: withContext(Dispatchers.IO) { latest(ctx) }
                prefs.edit().putLong("last",System.currentTimeMillis()).apply()
                release = r
                status = if (r == null) "You’re up to date." else "Lilac Notes ${r.tag} is available."
                if (r != null) {
                    visible = true
                    if (fetch != null || prefs.getBoolean("download",false)) {
                        status = "Downloading and verifying ${r.tag}…"
                        verified = withContext(Dispatchers.IO) { download(ctx,r) }
                        status = "Verified ${r.tag}. Android will ask you to confirm installation."
                    }
                }
            } catch (e:Exception) {
                status = if (release == null) "Couldn’t check GitHub. Try again later." else "Download or verification failed. Please retry."
            } finally { busy = false }
        }
    }
}

@Composable fun UpdateSettings() {
    val ctx = LocalContext.current.applicationContext
    val prefs = remember { ctx.getSharedPreferences("updates",0) }
    Column(Modifier.fillMaxWidth().padding(12.dp)) {

        for ((key,label) in listOf("check" to "Update prompts","download" to "Auto-update")) {
            var enabled by remember { mutableStateOf(prefs.getBoolean(key,key=="check")) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label,Modifier.weight(1f))
                Switch(enabled,{ enabled=it; prefs.edit().putBoolean(key,it).apply() })
            }
        }
        Text("Either switch enables a daily check when you open Lilac Notes. Auto-update downloads releases on your current connection. Android asks before installation.",style=MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(14.dp))
        Text(Updates.status.ifEmpty { "Installed version " + BuildConfig.VERSION_NAME.substringBefore('-') })
        if (Updates.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            if (Updates.release != null) TextButton({ Updates.visible = true }) {
                Text(if (Updates.verified == null) "Download update" else "Install update")
            }
            Button({ Updates.run(ctx,true) },Modifier.fillMaxWidth()) { Text("Check now") }
        }
    }
}

@Composable fun UpdateDialog() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Updates.run(ctx.applicationContext,false) }
    if (!Updates.visible) return
    val file = Updates.verified
    val r = Updates.release
    AlertDialog(onDismissRequest={ Updates.visible=false },title={ Text("Lilac Notes updates") },
        text={ Column { Text(Updates.status); if (Updates.busy) LinearProgressIndicator() } },
        dismissButton={ TextButton({ Updates.visible=false }) { Text("Close") } },
        confirmButton={
            if (!Updates.busy && r != null) TextButton({
                if (file == null) Updates.run(ctx.applicationContext,true,r)
                else try {
                    if (!ctx.packageManager.canRequestPackageInstalls()) {
                        Updates.status = "Allow installs from Lilac Notes, then return and tap Install."
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+ctx.packageName)))
                    } else {
                        val uri = FileProvider.getUriForFile(ctx,ctx.packageName+".updates",file)
                        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }
                } catch (_:Exception) { Updates.status = "Couldn’t open the Android installer." }
            }) { Text(if(file == null) "Download" else "Install") }
        })
}
