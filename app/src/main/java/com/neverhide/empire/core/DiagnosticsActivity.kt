package com.neverhide.empire.core

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.neverhide.empire.updater.AdrenalineUpdater
import java.io.File

/**
 * EMPIRE DIAGNOSTICS
 *
 * Built 2026-12-14 because the owner reported that tapping "Updates" closed the
 * app instantly and dropped him on the phone home screen, with no message at all
 * and nothing reaching the Supabase crash table.
 *
 * This screen does three things, all readable on the phone itself:
 *  1. shows the newest crash trace CrashLogger wrote to disk (screenshot-able)
 *  2. runs the update check with the exception caught and PRINTED instead of
 *     killing the process
 *  3. shows build identity so we never mix up which APK is installed
 *
 * Deliberately plain Android views, no Compose: this screen has to work even if
 * the rest of the UI is the thing that is broken.
 */
class DiagnosticsActivity : Activity() {

    private lateinit var out: TextView
    private lateinit var crashBox: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#08080C"))
            setPadding(dp(18), dp(20), dp(18), dp(20))
        }

        root.addView(title("EMPIRE DIAGNOSTICS"))
        root.addView(label("Build " + buildInfo()))

        val checkBtn = Button(this).apply {
            text = "Run update check (safe)"
            setBackgroundColor(Color.parseColor("#22D3EE"))
            setTextColor(Color.parseColor("#06121A"))
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
        }
        checkBtn.setOnClickListener { runSafeUpdateCheck() }
        root.addView(checkBtn, lp(top = 14))

        val copyBtn = Button(this).apply {
            text = "Copy crash text"
            isAllCaps = false
        }
        copyBtn.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("empire_crash", crashBox.text.toString()))
            Toast.makeText(this, "Crash text copied", Toast.LENGTH_SHORT).show()
        }
        root.addView(copyBtn, lp(top = 6))

        out = TextView(this).apply {
            setTextColor(Color.parseColor("#E9EEF5"))
            textSize = 13f
            text = "Ready. Tap the button above."
            setPadding(0, dp(14), 0, 0)
        }
        root.addView(out)

        root.addView(label("NEWEST CRASH ON THIS PHONE"))
        crashBox = TextView(this).apply {
            setTextColor(Color.parseColor("#FFB4A2"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            text = newestCrash() ?: "No crash file was written. That means the process was killed, not crashed by an exception."
            setTextIsSelectable(true)
            setPadding(0, dp(8), 0, 0)
        }
        root.addView(crashBox)

        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
    }

    private fun runSafeUpdateCheck() {
        out.text = "Checking… (this is the exact call the Updates button makes)"
        try {
            AdrenalineUpdater(this).checkForUpdate { result ->
                runOnUiThread {
                    out.text = "Result: $result\n\nThe call completed without killing the app. " +
                            "If the main screen still dies when you tap Updates, the fault is in the " +
                            "Compose click handler, not in the updater."
                }
            }
        } catch (t: Throwable) {
            // The whole point of this screen: print the failure instead of dying.
            out.text = "CAUGHT " + t.javaClass.simpleName + "\n\n" + (t.message ?: "") +
                    "\n\n" + t.stackTraceToString().take(1500)
            Toast.makeText(this, "Caught: " + t.javaClass.simpleName, Toast.LENGTH_LONG).show()
        }
    }

    private fun newestCrash(): String? {
        return try {
            val dir = File(filesDir, "crash_logs")
            val newest = dir.listFiles()?.filter { it.isFile }?.maxByOrNull { it.lastModified() } ?: return null
            newest.readText().take(4000)
        } catch (t: Throwable) {
            "Could not read crash folder: " + t.message
        }
    }

    private fun buildInfo(): String {
        val pkg = packageManager.getPackageInfo(packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) pkg.longVersionCode else @Suppress("DEPRECATION") pkg.versionCode.toLong()
        return "v" + pkg.versionName + " (" + code + ") · Android " + Build.VERSION.RELEASE + " · " + Build.MANUFACTURER + " " + Build.MODEL
    }

    private fun title(s: String) = TextView(this).apply {
        text = s
        setTextColor(Color.WHITE)
        textSize = 19f
        setTypeface(typeface, Typeface.BOLD)
    }

    private fun label(s: String) = TextView(this).apply {
        text = s
        setTextColor(Color.parseColor("#7B8A9C"))
        textSize = 11f
        setPadding(0, dp(6), 0, 0)
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
