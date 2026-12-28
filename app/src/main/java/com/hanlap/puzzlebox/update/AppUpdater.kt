package com.hanlap.puzzlebox.update

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.ProgressBar
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import com.hanlap.puzzlebox.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

data class ReleaseInfo(
    val tag: String,
    val version: String,
    val releaseUrl: String,
    val apkUrl: String?,
    val notes: String
)

object AppUpdater {
    private const val API_URL =
        "https://api.github.com/repos/hanlap091019-sketch/puzzlebox-android/releases/latest"

    private val mainHandler = Handler(Looper.getMainLooper())

    fun checkForUpdates(activity: Activity, manual: Boolean) {
        thread {
            try {
                val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "PuzzleBox-Android/${BuildConfig.VERSION_NAME}")
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val code = conn.responseCode
                if (code != 200) {
                    if (manual) postToast(activity, "Không kiểm tra được cập nhật (HTTP $code)")
                    return@thread
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val json = JSONObject(body)
                val tag = json.optString("tag_name", "")
                val cleanRemote = tag.removePrefix("v").trim()
                val releaseUrl = json.optString("html_url", "https://github.com/hanlap091019-sketch/puzzlebox-android/releases")
                val notes = json.optString("body", "").take(400)
                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url", null)
                            break
                        }
                    }
                }

                val info = ReleaseInfo(tag, cleanRemote, releaseUrl, apkUrl, notes)
                val isNewer = compareVersions(cleanRemote, BuildConfig.VERSION_NAME) > 0

                mainHandler.post {
                    if (activity.isFinishing || activity.isDestroyed) return@post
                    if (isNewer) {
                        showUpdateDialog(activity, info)
                    } else if (manual) {
                        Toast.makeText(
                            activity,
                            "Bạn đang dùng bản mới nhất (v${BuildConfig.VERSION_NAME})",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (e: Exception) {
                if (manual) {
                    postToast(activity, "Lỗi mạng khi kiểm tra cập nhật")
                }
            }
        }
    }

    private fun showUpdateDialog(activity: Activity, info: ReleaseInfo) {
        val message = buildString {
            append("Đã có phiên bản mới: ${info.tag}\n")
            append("Hiện tại: v${BuildConfig.VERSION_NAME}\n")
            if (info.notes.isNotBlank()) {
                append("\n").append(info.notes)
            }
        }
        AlertDialog.Builder(activity)
            .setTitle("Cập nhật PuzzleBox")
            .setMessage(message)
            .setPositiveButton("Tải & Cài đặt") { _, _ ->
                if (info.apkUrl != null) {
                    downloadAndInstall(activity, info.apkUrl, info.tag, info.releaseUrl)
                } else {
                    openBrowser(activity, info.releaseUrl)
                }
            }
            .setNeutralButton("Mở GitHub") { _, _ ->
                openBrowser(activity, info.releaseUrl)
            }
            .setNegativeButton("Để sau", null)
            .show()
    }

    private fun downloadAndInstall(activity: Activity, apkUrl: String, tag: String, fallbackUrl: String) {
        val dp = activity.resources.displayMetrics.density
        val pad = (20 * dp).toInt()
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        val tv = TextView(activity).apply { text = "Đang tải $tag... 0%" }
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
        }
        container.addView(tv)
        container.addView(bar)

        val dialog = AlertDialog.Builder(activity)
            .setTitle("Đang tải bản cập nhật")
            .setView(container)
            .setCancelable(false)
            .create()
        dialog.show()

        thread {
            try {
                val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(dir, "PuzzleBox-$tag.apk")
                if (outFile.exists()) outFile.delete()

                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "PuzzleBox-Android/${BuildConfig.VERSION_NAME}")
                }
                val total = conn.contentLength.toLong()
                var downloaded = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(8192)
                        var n: Int
                        while (input.read(buf).also { n = it } != -1) {
                            output.write(buf, 0, n)
                            downloaded += n
                            if (total > 0) {
                                val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                mainHandler.post {
                                    bar.progress = pct
                                    tv.text = "Đang tải $tag... $pct%"
                                }
                            }
                        }
                    }
                }
                conn.disconnect()

                mainHandler.post {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        dialog.dismiss()
                        installApk(activity, outFile)
                    }
                }
            } catch (_: Exception) {
                mainHandler.post {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        dialog.dismiss()
                        Toast.makeText(activity, "Tải thất bại, mở trình duyệt...", Toast.LENGTH_SHORT).show()
                        openBrowser(activity, fallbackUrl)
                    }
                }
            }
        }
    }

    private fun installApk(activity: Activity, file: File) {
        try {
            val uri: Uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(
                activity,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    "Hãy bật quyền cài ứng dụng từ nguồn không xác định cho PuzzleBox"
                else
                    "Không mở được trình cài đặt APK",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun openBrowser(activity: Activity, url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(activity, url, Toast.LENGTH_LONG).show()
        }
    }

    private fun postToast(activity: Activity, msg: String) {
        mainHandler.post {
            if (!activity.isFinishing && !activity.isDestroyed) {
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    internal fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
