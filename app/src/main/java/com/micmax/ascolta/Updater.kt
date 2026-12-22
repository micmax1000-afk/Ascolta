package com.micmax.ascolta

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.gson.JsonParser
import java.io.File
import java.util.concurrent.TimeUnit

/** Logica pura dell'aggiornamento (niente classi Android): provata dai test unitari. */
object UpdateLogic {
    data class Release(val tag: String, val code: Int, val name: String, val notes: String, val apkUrl: String, val size: Long)

    /** "v1.4.0-b1020" -> 1020 */
    fun codeFromTag(tag: String): Int? = Regex("""-b(\d+)$""").find(tag.trim())?.groupValues?.get(1)?.toIntOrNull()

    /** Le versioni di prova (chiave di firma temporanea) non si propongono mai. */
    fun isProva(tag: String): Boolean = tag.contains("-prova")

    /** Gli APK possono arrivare solo dai domini HTTPS ufficiali usati da GitHub Releases. */
    fun isAllowedDownloadUrl(raw: String?): Boolean {
        val uri = try { java.net.URI(raw ?: return false) } catch (_: Exception) { return false }
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null &&
            (uri.port == -1 || uri.port == 443) && host in setOf(
                "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"
            )
    }

    /** Legge il JSON di una release GitHub. Null se manca l'APK o il numero di build. */
    fun parseRelease(json: String): Release? = runCatching {
        val o = JsonParser.parseString(json).asJsonObject
        val tag = o.get("tag_name")?.asString ?: return null
        val code = codeFromTag(tag) ?: return null
        val asset = o.getAsJsonArray("assets")?.map { it.asJsonObject }
            ?.firstOrNull { it.get("name")?.asString?.endsWith(".apk") == true } ?: return null
        val apkUrl = asset.get("browser_download_url")?.asString ?: return null
        if (!isAllowedDownloadUrl(apkUrl)) return null
        Release(
            tag = tag, code = code,
            name = o.get("name")?.takeIf { !it.isJsonNull }?.asString ?: tag,
            notes = o.get("body")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
            apkUrl = apkUrl,
            size = asset.get("size")?.asLong ?: 0L
        )
    }.getOrNull()

    fun isNewer(release: Release?, installedCode: Long) = release != null && release.code > installedCode

    /** Dall'elenco delle release GitHub: la build più nuova, escluse bozze, prerelease e versioni «prova». */
    fun pickBest(jsonArray: String): Release? = runCatching {
        JsonParser.parseString(jsonArray).asJsonArray.map { it.asJsonObject }
            .filter { o -> o.get("prerelease")?.asBoolean != true }
            .filter { o -> o.get("draft")?.asBoolean != true }
            .filter { o -> !isProva(o.get("tag_name")?.asString.orEmpty()) }
            .mapNotNull { o -> parseRelease(o.toString()) }
            .maxByOrNull { it.code }
    }.getOrNull()
}

object Updater {
    const val REPO = "micmax1000-afk/Ascolta"
    const val EXTRA_UPDATE = "ascolta_update"
    private const val CHANNEL = "aggiornamenti"
    private const val WORK = "ascolta_update_check"
    private const val PREFS = "ascolta_update"
    private const val NOTIF_ID = 4401

    fun installedCode(c: Context): Long = runCatching {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    }.getOrDefault(0L)

    fun installedName(c: Context): String =
        runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull() ?: "?"

    fun autoCheck(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("auto", true)
    fun setAutoCheck(c: Context, on: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("auto", on).apply(); schedule(c)
    }
    fun lastCheck(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("last", 0L)

    /** Chiamata di rete: da eseguire fuori dal thread principale. */
    fun fetchLatest(c: Context): UpdateLogic.Release? {
        val conn = java.net.URL("https://api.github.com/repos/$REPO/releases?per_page=15").openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 10000; conn.readTimeout = 15000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "Ascolta-Updater")
        try {
            if (conn.responseCode == 404) return null
            if (conn.responseCode !in 200..299) error("GitHub ha risposto HTTP ${conn.responseCode}")
            val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("last", System.currentTimeMillis()).apply()
            return UpdateLogic.pickBest(body)
        } finally { conn.disconnect() }
    }

    /** Scarica l'APK nella cache. [progress] riceve 0..100 (o -1 se la dimensione è ignota). */
    fun download(c: Context, r: UpdateLogic.Release, progress: (Int) -> Unit): File {
        val dir = File(c.cacheDir, "update").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "ascolta-${r.code}.apk")
        var url = r.apkUrl
        if (!UpdateLogic.isAllowedDownloadUrl(url)) error("Indirizzo di download non autorizzato")
        var conn: java.net.HttpURLConnection
        var hops = 0
        while (true) { // GitHub rimanda al suo server dei file: seguiamo i rimandi a mano (https -> https)
            conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000; conn.readTimeout = 30000
            conn.setRequestProperty("User-Agent", "Ascolta-Updater")
            val code = conn.responseCode
            if (code in 300..399 && hops++ < 5) {
                val location = conn.getHeaderField("Location") ?: run { conn.disconnect(); error("Download non riuscito (HTTP $code)") }
                val nextUrl = runCatching { java.net.URL(java.net.URL(url), location).toString() }.getOrNull()
                conn.disconnect()
                if (!UpdateLogic.isAllowedDownloadUrl(nextUrl)) error("Reindirizzamento di download non autorizzato")
                url = nextUrl!!
                continue
            }
            if (code != 200) { conn.disconnect(); error("Download non riuscito (HTTP $code)") }
            break
        }
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.size
        conn.inputStream.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024); var done = 0L; var last = -2
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    o.write(buf, 0, n); done += n
                    val p = if (total > 0) (done * 100 / total).toInt() else -1
                    if (p != last) { last = p; progress(p) }
                }
            }
        }
        conn.disconnect()
        if (!out.isFile || out.length() <= 0L || (r.size > 0L && out.length() != r.size)) {
            out.delete()
            error("Download incompleto o dimensione non valida")
        }
        return out
    }

    /** True se l'APK scaricato è firmato con la stessa chiave dell'app installata (aggiornamento senza disinstallare). */
    @Suppress("DEPRECATION")
    fun sameSignature(c: Context, apk: File): Boolean? = runCatching {
        val pm = c.packageManager
        if (Build.VERSION.SDK_INT >= 28) {
            val a = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)?.signingInfo?.apkContentsSigners
            val b = pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
            if (a == null || b == null) null else a.map { it.toCharsString() }.toSet() == b.map { it.toCharsString() }.toSet()
        } else {
            val a = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES)?.signatures
            val b = pm.getPackageInfo(c.packageName, PackageManager.GET_SIGNATURES).signatures
            if (a == null || b == null) null else a.map { it.toCharsString() }.toSet() == b.map { it.toCharsString() }.toSet()
        }
    }.getOrNull()

    fun canInstall(c: Context) = c.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(c: Context) =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${c.packageName}"))

    fun install(c: Context, apk: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(c, "${c.packageName}.files", apk)
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Controllo periodico ogni 12 ore (se l'avviso è acceso); da chiamare all'apertura dell'app. */
    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (!autoCheck(c)) { wm.cancelUniqueWork(WORK); return }
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(12, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Avvisa di una nuova versione una sola volta per build; toccando la notifica si apre il controllo. */
    fun notifyIfNew(c: Context, r: UpdateLogic.Release) {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getInt("notified", 0) >= r.code) return
        p.edit().putInt("notified", r.code).apply()
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Aggiornamenti", NotificationManager.IMPORTANCE_DEFAULT))
        val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_UPDATE, true)
        val pi = PendingIntent.getActivity(c, NOTIF_ID, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Nuova versione di Ascolta")
            .setContentText("${r.name}: tocca per aggiornare")
            .setAutoCancel(true).setContentIntent(pi).build()
        runCatching { nm.notify(NOTIF_ID, n) }
    }

    /** Note della versione in installazione, da mostrare una volta dopo l'aggiornamento («Novità»). */
    fun rememberNotes(c: Context, r: UpdateLogic.Release) =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("notesCode", r.code).putString("notes", r.notes).putString("notesName", r.name).apply()

    /** Restituisce (nome, note) se l'app è appena stata aggiornata e le novità non sono ancora state mostrate. */
    fun pendingNews(c: Context): Pair<String, String>? {
        val p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = installedCode(c).toInt()
        val seen = p.getInt("seenCode", 0)
        p.edit().putInt("seenCode", now).apply()
        if (seen == 0 || seen >= now) return null
        val notes = p.getString("notes", null)?.takeIf { p.getInt("notesCode", 0) == now && it.isNotBlank() } ?: return null
        return (p.getString("notesName", null) ?: installedName(c)) to notes
    }
}

class UpdateWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val c = applicationContext
        val r = runCatching { Updater.fetchLatest(c) }.getOrElse { return Result.retry() }
        if (UpdateLogic.isNewer(r, Updater.installedCode(c))) Updater.notifyIfNew(c, r!!)
        return Result.success()
    }
}
