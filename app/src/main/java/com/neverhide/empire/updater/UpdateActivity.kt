package com.neverhide.empire.updater

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * EMPIRE UPDATE CENTER — v2.14.6
 *
 * Built 2026-12-21 because tapping "Updates" on the home screen still closed the
 * whole app and dropped the owner on the phone home screen, with no message and
 * nothing in the crash table.
 *
 * The old path ran through Compose click -> AdrenalineUpdater -> coroutine ->
 * AlertDialog. Any one of those can take the process down on a device that is
 * unhappy, and none of them can report what went wrong if they do.
 *
 * This screen deliberately uses NONE of it:
 *   - plain Android views, no Compose
 *   - a raw Thread, no coroutines and no dispatchers
 *   - no AlertDialog, every outcome is written into a TextView on screen
 *   - every failure prints its class name and message instead of dying
 *
 * If the app still closes after this, the fault is not in the update code at
 * all, and the text left on screen (or the absence of it) tells us where to look.
 */
class UpdateActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var detail: TextView
    private lateinit var checkBtn: Button
    private lateinit var installBtn: Button
    private lateinit var bar: ProgressBar

    private var pendingUrl: String? = null

    private val manifestUrls = listOf(
        "https://api.github.com/repos/sulimanalhassan123as-code/neverhide-empire/contents/updater/latest.json?ref=main",
        "https://cdn.jsdelivr.net/gh/sulimanalhassan123as-code/neverhide-empire@main/updater/latest.json",
        "https://raw.githubusercontent.com/sulimanalhassan123as-code/neverhide-empire/main/updater/latest.json"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#08080C"))
            setPadding(dp(18), dp(22), dp(18), dp(22))
        }

        root.addView(TextView(this).apply {
            text = "Update Center"
            setTextColor(Color.WHITE)
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
        })

        root.addView(TextView(this).apply {
            text = "Installed: " + buildInfo()
            setTextColor(Color.parseColor("#7B8A9C"))
            textSize = 11f
            setPadding(0, dp(6), 0, 0)
        })

        checkBtn = Button(this).apply {
            text = "Check for updates"
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setBackgroundColor(Color.parseColor("#22D3EE"))
            setTextColor(Color.parseColor("#06121A"))
        }
        checkBtn.setOnClickListener { runCheck() }
        root.addView(checkBtn, lp(top = 16))

        installBtn = Button(this).apply {
            text = "Download and install"
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            visibility = Button.GONE
        }
        installBtn.setOnClickListener { runDownload() }
        root.addView(installBtn, lp(top = 8))

        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = ProgressBar.GONE
        }
        root.addView(bar, lp(top = 10))

        status = TextView(this).apply {
            setTextColor(Color.parseColor("#E9EEF5"))
            textSize = 14f
            text = "Ready."
            setPadding(0, dp(16), 0, 0)
        }
        root.addView(status)

        detail = TextView(this).apply {
            setTextColor(Color.parseColor("#8EA0B5"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, dp(10), 0, 0)
        }
        root.addView(detail)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    /* ---------------- check ---------------- */

    private fun runCheck() {
        checkBtn.isEnabled = false
        installBtn.visibility = Button.GONE
        say("Checking…")
        detail.text = ""

        Thread {
            val log = StringBuilder()
            var manifest: JSONObject? = null
            for (url in manifestUrls) {
                try {
                    log.append("trying ").append(url.substringAfter("//").take(46)).append("… ")
                    manifest = fetch(url, url.contains("api.github.com"))
                    log.append("ok\n")
                    break
                } catch (t: Throwable) {
                    log.append("failed: ").append(t.javaClass.simpleName)
                        .append(t.message?.let { " (" + it.take(80) + ")" } ?: "").append('\n')
                }
            }

            val m = manifest
            ui {
                checkBtn.isEnabled = true
                if (m == null) {
                    say("Could not reach the update server.")
                    detail.text = log.toString()
                    return@ui
                }
                val remote = m.optLong("versionCode", 0L)
                val current = currentCode()
                val name = m.optString("versionName", "?")
                pendingUrl = m.optString("apkUrl", "").takeIf { it.isNotBlank() }

                if (remote > current) {
                    say("Update available: v$name")
                    detail.text = "installed code $current, available code $remote\n" +
                            (m.optString("changelog", "").take(600))
                    if (pendingUrl != null) installBtn.visibility = Button.VISIBLE
                } else {
                    say("You are up to date (v$name).")
                    detail.text = "installed code $current, server code $remote\n" + log
                }
            }
        }.start()
    }

    private fun fetch(url: String, github: Boolean): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("Cache-Control", "no-cache")
            if (github) setRequestProperty("Accept", "application/vnd.github.raw")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    /* ---------------- download ---------------- */

    private fun runDownload() {
        val url = pendingUrl ?: return
        installBtn.isEnabled = false
        bar.visibility = ProgressBar.VISIBLE
        bar.progress = 0
        say("Downloading…")

        Thread {
            val log = StringBuilder()
            try {
                val dir = File(cacheDir, "apk").apply { mkdirs() }
                val out = File(dir, "empire-update.apk")
                if (out.exists()) out.delete()

                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                }
                val code = conn.responseCode
                log.append("http ").append(code).append('\n')
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val total = conn.contentLengthLong
                conn.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var read: Int
                        while (input.read(buf).also { read = it } > 0) {
                            output.write(buf, 0, read)
                            done += read
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != bar.progress) ui { bar.progress = pct }
                            }
                        }
                    }
                }
                log.append("saved ").append(out.length()).append(" bytes\n")

                val authentic = ApkVerifier.signatureMatchesInstalled(this, out) &&
                        ApkVerifier.packageMatchesInstalled(this, out)
                log.append("signature matches: ").append(authentic).append('\n')
                if (!authentic) {
                    out.delete()
                    ui {
                        bar.visibility = ProgressBar.GONE
                        installBtn.isEnabled = true
                        say("Downloaded file failed the security check and was deleted.")
                        detail.text = log.toString()
                    }
                    return@Thread
                }

                ui {
                    bar.visibility = ProgressBar.GONE
                    installBtn.isEnabled = true
                    say("Downloaded and verified. Opening the installer…")
                    detail.text = log.toString()
                }
                runCatching { ApkInstaller.install(this, out) }
                    .onFailure { t ->
                        ui {
                            say("Could not open the installer: " + t.javaClass.simpleName)
                            detail.text = log.toString() + "\n" + (t.message ?: "")
                        }
                    }
            } catch (t: Throwable) {
                ui {
                    bar.visibility = ProgressBar.GONE
                    installBtn.isEnabled = true
                    say("Download failed: " + t.javaClass.simpleName)
                    detail.text = log.toString() + "\n" + (t.message ?: "") +
                            "\n\n" + t.stackTraceToString().take(1200)
                }
            }
        }.start()
    }

    /* ---------------- helpers ---------------- */

    private fun say(s: String) {
        runOnUiThread { status.text = s }
    }

    private fun ui(block: () -> Unit) {
        runOnUiThread { runCatching(block) }
    }

    private fun currentCode(): Long {
        val pkg = packageManager.getPackageInfo(packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) pkg.longVersionCode
        else @Suppress("DEPRECATION") pkg.versionCode.toLong()
    }

    private fun buildInfo(): String {
        val pkg = packageManager.getPackageInfo(packageName, 0)
        return "v" + pkg.versionName + " (" + currentCode() + ") · Android " +
                Build.VERSION.RELEASE + " · " + Build.MANUFACTURER + " " + Build.MODEL
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
