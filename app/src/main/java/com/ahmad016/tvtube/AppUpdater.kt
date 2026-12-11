package com.ahmad016.tvtube

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

internal class AppUpdater(private val activity: Activity) {
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs = activity.getSharedPreferences("update-feed", 0)
    private val dialog by lazy { UpdateDialog(activity) }
    private var release: Release? = null
    private var checked = false
    private var closed = false

    private fun ui(action: () -> Unit) = activity.runOnUiThread {
        if (!closed && !activity.isFinishing) action()
    }

    fun check() {
        if (checked || closed) return
        checked = true
        worker.execute {
            try {
                val now = System.currentTimeMillis()
                val raw = if (now - prefs.getLong("attempt", 0) in 0L until 600000L) {
                    prefs.getString("manifest", null) ?: return@execute
                } else {
                    prefs.edit().putLong("attempt", now).apply()
                    UpdateFeed.text("update.json", 32768).also {
                        Release.parse(it)
                        prefs.edit().putString("manifest", it).apply()
                    }
                }
                val next = Release.parse(raw)
                if (next.code > BuildConfig.VERSION_CODE) ui {
                    release = next
                    dialog.show("Update available", "TVTube ${next.name}",
                        next.changes.joinToString("\n") { "•  $it" },
                        "Install" to { install() }, "Later" to { dialog.dismiss() })
                }
            } catch (e: Exception) {
                Log.d("TVTube", "Update check: ${e.message}")
            }
        }
    }

    fun settingsReturned() {
        if (release != null) install()
    }

    private fun install() {
        val next = release ?: return
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            dialog.show("Allow app updates", "TVTube ${next.name}",
                "In Settings, allow TVTube to install unknown apps. Press Back to continue the update.",
                "Open Settings" to {
                    try {
                        activity.startActivityForResult(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${activity.packageName}")), SETTINGS)
                    } catch (e: Exception) { errorStep(e) }
                }, "Later" to { dialog.dismiss() })
            return
        }
        val status = dialog.show("Installing update", "TVTube ${next.name}", "Downloading… 0%", cancelable = false)
        worker.execute {
            var file: File? = null
            try {
                val apk = File.createTempFile("tvtube-", ".apk", activity.cacheDir)
                file = apk
                UpdateFeed.read(next.apk) { connection ->
                    val size = connection.contentLength.toLong()
                    var received = 0L
                    var last = -1L
                    connection.inputStream.use { input -> apk.outputStream().use { output ->
                        val buffer = ByteArray(32768)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            output.write(buffer, 0, count)
                            received += count
                            val value = if (size > 0) 100 * received / size else received / 1048576
                            if (value != last) {
                                last = value
                                ui { status.text = if (size > 0) "Downloading… $value%" else "Downloading… $value MB" }
                            }
                        }
                    } }
                    check(size < 0 || received == size) { "Incomplete download" }
                }
                verify(apk, next)
                commit(apk)
                ui { dialog.dismiss() }
            } catch (e: Exception) {
                ui { errorStep(e) }
            } finally { file?.delete() }
        }
    }

    private fun errorStep(e: Exception) {
        Log.w("TVTube", "Update failed", e)
        dialog.show("Update interrupted", "TVTube ${release?.name}", e.message ?: "Please try again.",
            "Retry" to { install() }, "Close" to { dialog.dismiss() })
    }

    @Suppress("DEPRECATION")
    private fun verify(apk: File, next: Release) {
        val pm = activity.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val candidate = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: error("Invalid APK")
        val installed = pm.getPackageInfo(activity.packageName, flags)
        fun code(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        fun signers(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners?.toSet()
            else info.signatures?.toSet()
        val expected = signers(installed)
        check(candidate.packageName == installed.packageName && code(candidate) == next.code && next.code > code(installed)) {
            "Package or version mismatch"
        }
        check(!expected.isNullOrEmpty() && expected == signers(candidate)) { "Signing certificate mismatch" }
    }

    private fun commit(apk: File) {
        val installer = activity.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(activity.packageName)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { target ->
                    apk.inputStream().use { it.copyTo(target) }
                    session.fsync(target)
                }
                val options = if (Build.VERSION.SDK_INT >= 35) ActivityOptions.makeBasic().apply {
                    pendingIntentCreatorBackgroundActivityStartMode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                }.toBundle() else null
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val result = PendingIntent.getActivity(activity, id, Intent(activity, InstallResultActivity::class.java),
                    flags, options)
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            installer.abandonSession(id)
            throw e
        }
    }

    fun close() {
        closed = true
        dialog.dismiss()
        worker.shutdownNow()
    }

    companion object { const val SETTINGS = 810 }
}
