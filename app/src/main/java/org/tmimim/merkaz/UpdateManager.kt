package org.tmimim.merkaz

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks this repo's latest GitHub Release for a newer APK and installs it on tap.
 * The release tag is "v<versionCode>" (set by the GitHub Actions build), so the tag's
 * number is compared against BuildConfig.VERSION_CODE.
 *
 * Note: the app's *content/UI* updates on its own every time the app opens, because the
 * WebView loads the live site. This self-update only replaces the native wrapper itself,
 * which rarely changes.
 */
class UpdateManager(private val activity: Activity) {

    fun checkAsync() {
        Thread {
            try {
                val api = "https://api.github.com/repos/${BuildConfig.GH_OWNER}/${BuildConfig.GH_REPO}/releases/latest"
                val json = httpGetString(api) ?: return@Thread
                val obj = JSONObject(json)
                val tag = obj.optString("tag_name", "")
                val latestCode = tag.filter { it.isDigit() }.toIntOrNull() ?: return@Thread
                if (latestCode <= BuildConfig.VERSION_CODE) return@Thread

                val assets = obj.optJSONArray("assets") ?: return@Thread
                var apkUrl: String? = null
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) {
                        apkUrl = a.optString("browser_download_url"); break
                    }
                }
                val url = apkUrl ?: return@Thread
                val notes = obj.optString("body", "")
                activity.runOnUiThread { promptUpdate(tag, notes, url) }
            } catch (e: Exception) { /* silent: never block the app on update checks */ }
        }.start()
    }

    private fun promptUpdate(tag: String, notes: String, apkUrl: String) {
        if (activity.isFinishing) return
        val msg = StringBuilder("גרסה חדשה של האפליקציה ($tag) זמינה.")
        if (notes.isNotBlank()) msg.append("\n\n").append(notes.take(300))
        msg.append("\n\nלהתקין עכשיו?")
        AlertDialog.Builder(activity)
            .setTitle("עדכון זמין")
            .setMessage(msg.toString())
            .setPositiveButton("עדכן") { _, _ -> ensureCanInstallThenDownload(apkUrl) }
            .setNegativeButton("אחר כך", null)
            .show()
    }

    private fun ensureCanInstallThenDownload(apkUrl: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            // Send the user to enable "install unknown apps" for this app, then they tap update again.
            Toast.makeText(activity, "אשר התקנת אפליקציות ממקור זה, ואז נסה לעדכן שוב", Toast.LENGTH_LONG).show()
            try {
                val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                activity.startActivity(i)
            } catch (e: Exception) {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES))
            }
            return
        }
        downloadAndInstall(apkUrl)
    }

    private fun downloadAndInstall(apkUrl: String) {
        Toast.makeText(activity, "מוריד עדכון…", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val dir = File(activity.cacheDir, "downloads")
                if (!dir.exists()) dir.mkdirs()
                val apk = File(dir, "update.apk")
                if (apk.exists()) apk.delete()

                var conn = URL(apkUrl).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 20000
                conn.readTimeout = 60000
                conn.setRequestProperty("User-Agent", "MerkazHanihul")
                conn.connect()
                // Handle manual redirect if needed
                if (conn.responseCode in 301..308) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    conn = URL(loc).openConnection() as HttpURLConnection
                    conn.setRequestProperty("User-Agent", "MerkazHanihul")
                    conn.connect()
                }
                conn.inputStream.use { input ->
                    FileOutputStream(apk).use { out -> input.copyTo(out, 64 * 1024) }
                }
                conn.disconnect()

                val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", apk)
                val install = Intent(Intent.ACTION_VIEW)
                install.setDataAndType(uri, "application/vnd.android.package-archive")
                install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                activity.runOnUiThread {
                    try {
                        activity.startActivity(install)
                    } catch (e: Exception) {
                        Toast.makeText(activity, "ההתקנה נכשלה. נסה שוב.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    Toast.makeText(activity, "הורדת העדכון נכשלה.", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun httpGetString(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "MerkazHanihul")
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
