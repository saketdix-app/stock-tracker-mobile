package com.saket.stockmarket

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as SysSettings
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * In-app updates from the GitHub releases of this app's repository: check the latest release, download its APK
 * and hand it to Android's installer. Android installs it over the app only if it's signed with the same key,
 * so the APK's signer is checked first and a mismatch is explained instead of failing at install.
 */
object Updater {
    private const val REPO = "saketdix-app/stock-tracker-mobile"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    const val PAGE = "https://github.com/$REPO/releases/latest"

    data class Release(val version: String, val apkUrl: String, val size: Long, val published: String)

    /** idle, checking, latest, available, downloading, ready, keyMismatch, error */
    data class State(val step: String = "idle", val release: Release? = null, val progress: Float = 0f,
                     val message: String = "", val file: File? = null)

    val state = MutableStateFlow(State())

    fun installed(ctx: Context): String = runCatching { info(ctx).versionName }.getOrNull() ?: "?"

    @Suppress("DEPRECATION")
    private fun info(ctx: Context): PackageInfo = ctx.packageManager.getPackageInfo(ctx.packageName,
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)

    /** "1.0.12" > "1.0.9"; missing parts count as 0. */
    fun newer(a: String, b: String): Boolean {
        val x = a.trim().removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val y = b.trim().removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { 0 }; val q = y.getOrElse(i) { 0 }
            if (p != q) return p > q
        }
        return false
    }

    /** Blocking; call off the main thread. */
    fun check(ctx: Context, quiet: Boolean = false) {
        if (!quiet) state.value = State("checking")
        state.value = runCatching {
            val c = URL(API).openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 20000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            if (c.responseCode != 200) throw IOException("GitHub answered ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            val assets = j.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
                ?: throw IOException("the latest release has no APK")
            val rel = Release(j.getString("tag_name").removePrefix("v"), apk.getString("browser_download_url"),
                apk.optLong("size"), j.optString("published_at").take(10))
            Settings(ctx).p.edit().putLong("update_checked", System.currentTimeMillis()).apply()
            if (newer(rel.version, installed(ctx))) State("available", rel) else State("latest", rel)
        }.getOrElse { if (quiet) state.value else State("error", message = "Couldn't check for updates: ${it.message}") }
    }

    /** At most every 6 hours, silently (on app open). */
    fun checkIfDue(ctx: Context) {
        val last = Settings(ctx).p.getLong("update_checked", 0)
        if (System.currentTimeMillis() - last > 6 * 3600_000L && state.value.step == "idle") check(ctx, quiet = true)
    }

    /** Blocking; downloads the APK into the app's cache, then checks its signing key. */
    fun download(ctx: Context) {
        val rel = state.value.release ?: return
        state.value = state.value.copy(step = "downloading", progress = 0f, message = "")
        state.value = runCatching {
            val u = URL(rel.apkUrl)
            if (u.protocol != "https" || u.host != "github.com" || !u.path.startsWith("/$REPO/releases/download/"))
                throw IOException("unexpected download address")
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val out = File(dir, "StockMarket-${rel.version}.apk")
            val c = u.openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 60000; c.instanceFollowRedirects = true
            if (c.responseCode != 200) throw IOException("download answered ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: rel.size
            c.inputStream.use { inp ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024); var n: Int; var done = 0L
                    while (inp.read(buf).also { n = it } >= 0) {
                        o.write(buf, 0, n); done += n
                        if (total > 0) state.value = state.value.copy(progress = (done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
            when (sameSigner(ctx, out)) {
                false -> State("keyMismatch", rel, 1f, file = out)
                else -> State("ready", rel, 1f, file = out)
            }
        }.getOrElse { State("error", rel, message = "Download failed: ${it.message}") }
    }

    /** true / false, or null if it can't be told (Android then decides at install). */
    @Suppress("DEPRECATION")
    fun sameSigner(ctx: Context, apk: File): Boolean? = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val a = ctx.packageManager.getPackageArchiveInfo(apk.path, flags) ?: return null
        if (a.packageName != ctx.packageName) return false
        signers(a) == signers(info(ctx))
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun signers(p: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.orEmpty().map { md.digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }.toSet()
    }

    /** Opens Android's installer; asks for "install unknown apps" for this app first if needed. */
    fun install(ctx: Context) {
        val f = state.value.file ?: return
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            state.value = state.value.copy(message = "Allow \"Install unknown apps\" for Stock Market, then come back and tap Install.")
            ctx.startActivity(Intent(SysSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", f)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openPage(ctx: Context) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
