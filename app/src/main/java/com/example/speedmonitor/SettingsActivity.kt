package com.example.speedmonitor

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch

class SettingsActivity : Activity() {

    companion object {
        const val PICK_PHOTO = 7
    }

    private lateinit var settings: Settings
    private lateinit var pal: Palette
    private lateinit var ui: Ui

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        pal = settings.palette()
        ui = Ui(this, pal)

        actionBar?.apply {
            setBackgroundDrawable(ColorDrawable(if (pal.neon) pal.card else pal.primary))
            setDisplayHomeAsUpEnabled(true)
            title = "Settings"
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24))
        }

        // Travel presets
        content.addView(section("Travel presets"))
        content.addView(ui.card().apply {
            addView(ui.text("Tap one to set everything at once. You can still change options below.", 14f, pal.muted))
            val row = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, ui.dp(12), 0, 0)
            }
            Preset.entries.forEach { p ->
                row.addView(button(p.label) {
                    settings.applyPreset(p)
                    syncFloating()
                    recreate()
                }, ui.weightLp(6))
            }
            addView(row)
        }, ui.lp(16))

        // Networks
        content.addView(section("Networks"))
        content.addView(ui.card().apply {
            addView(Switch(this@SettingsActivity).apply {
                text = "Suggest a faster network"
                setTextColor(pal.text)
                isChecked = settings.suggestNetwork
                setOnCheckedChangeListener { _, on -> settings.suggestNetwork = on }
            })
            addView(ui.text(
                "Android does not let apps switch networks by themselves. When a faster network " +
                        "is found, the app shows a Switch button that opens your phone's network " +
                        "panel. You tap the network you want.",
                13f, pal.muted
            ))
        }, ui.lp(16))

        // Automatic checks
        content.addView(section("Automatic checks"))
        content.addView(ui.card().apply {
            addView(Switch(this@SettingsActivity).apply {
                text = "Check speed automatically"
                setTextColor(pal.text)
                isChecked = settings.autoCheck
                setOnCheckedChangeListener { _, on -> settings.autoCheck = on }
            })
            addView(ui.text("Checks run only while the app or its pop-out window is open.", 13f, pal.muted))
            val group = RadioGroup(this@SettingsActivity)
            listOf("30 seconds", "1 minute", "2 minutes", "5 minutes").forEachIndexed { i, label ->
                group.addView(RadioButton(this@SettingsActivity).apply {
                    text = label
                    setTextColor(pal.text)
                    id = i + 1
                })
            }
            group.check(Settings.INTERVALS.indexOf(settings.intervalSec).coerceAtLeast(0) + 1)
            group.setOnCheckedChangeListener { _, checkedId ->
                settings.intervalSec = Settings.INTERVALS[checkedId - 1]
            }
            addView(group)
        }, ui.lp(16))

        // Warning threshold
        content.addView(section("Warn me when download is below"))
        content.addView(ui.card().apply {
            val value = ui.text("${settings.thresholdMbps.toInt()} Mbps", 22f, pal.primary, bold = true)
            addView(value)
            addView(SeekBar(this@SettingsActivity).apply {
                max = 19
                progress = settings.thresholdMbps.toInt() - 1
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, p: Int, fromUser: Boolean) {
                        value.text = "${p + 1} Mbps"
                        if (fromUser) settings.thresholdMbps = (p + 1).toFloat()
                    }

                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            })
            addView(ui.text("3 Mbps is enough for messages and maps. 5 Mbps is better for video.", 13f, pal.muted))
        }, ui.lp(16))

        // Pop-out window
        content.addView(section("Pop-out window"))
        content.addView(ui.card().apply {
            addView(Switch(this@SettingsActivity).apply {
                text = "Pop out when I leave the app"
                setTextColor(pal.text)
                isChecked = settings.popOnHome
                setOnCheckedChangeListener { _, on -> settings.popOnHome = on }
            })
            addView(ui.text(
                "Shows a small floating window with live speed over other apps. " +
                        "You can also tap Pop out window on the main screen.",
                13f, pal.muted
            ))
        }, ui.lp(16))

        // Travel mode
        content.addView(section("Travel mode"))
        content.addView(ui.card().apply {
            addView(Switch(this@SettingsActivity).apply {
                text = "Floating speed meter while the screen is on"
                setTextColor(pal.text)
                isChecked = settings.travelMode
                setOnCheckedChangeListener { _, on ->
                    settings.travelMode = on
                    if (!syncFloating()) {
                        settings.travelMode = false
                        isChecked = false
                    }
                }
            })
            addView(ui.text(
                "A circular meter at the bottom of the screen. Drag it anywhere, tap it to open the app. " +
                        "Choosing the Train / travel preset turns this on.",
                13f, pal.muted
            ))
        }, ui.lp(16))

        // Background
        content.addView(section("Background"))
        content.addView(ui.card().apply {
            val group = RadioGroup(this@SettingsActivity)
            listOf("Sci-Fi grid", "Plain color", "My photo").forEachIndexed { i, label ->
                group.addView(RadioButton(this@SettingsActivity).apply {
                    text = label
                    setTextColor(pal.text)
                    id = i + 1
                })
            }
            group.check(settings.backgroundMode + 1)
            group.setOnCheckedChangeListener { _, checkedId ->
                val mode = checkedId - 1
                if (mode == Settings.BG_PHOTO && settings.backgroundUri == null) {
                    pickPhoto()
                } else {
                    settings.backgroundMode = mode
                    recreate()
                }
            }
            addView(group)
            addView(button("Choose photo") { pickPhoto() }, ui.lp(0))
        }, ui.lp(16))

        // Color theme
        content.addView(section("Color theme"))
        content.addView(ui.card().apply {
            val group = RadioGroup(this@SettingsActivity)
            Themes.all.forEachIndexed { i, theme ->
                group.addView(RadioButton(this@SettingsActivity).apply {
                    text = theme.name
                    setTextColor(pal.text)
                    id = i + 1
                })
            }
            group.check(settings.themeIndex + 1)
            group.setOnCheckedChangeListener { _, checkedId ->
                settings.themeIndex = checkedId - 1
                recreate()
            }
            addView(group)
        }, ui.lp(16))

        // Tips
        content.addView(ui.card().apply {
            addView(ui.label("Travel tips"))
            addView(ui.text(
                "• Keep the app open on the train for live checks.\n" +
                        "• Turn on Pop out when I leave the app to watch speed over other apps.\n" +
                        "• Choose Train / travel for checks every 30 seconds.",
                14f, pal.text
            ))
        })

        tintSwitches(content, pal)
        val scroll = ScrollView(this).apply {
            setBackgroundColor(pal.bg)
            addView(content)
        }
        setContentView(scroll)
    }

    /**
     * Starts the floating service when a float is wanted, stops it otherwise.
     * Returns false (and opens the permission screen) when "Display over other apps" is missing.
     */
    private fun syncFloating(): Boolean {
        val wanted = settings.liveOverlay || settings.travelMode
        if (wanted && !android.provider.Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(
                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:$packageName")
                )
            )
            return false
        }
        val intent = Intent(this, LiveSpeedService::class.java)
        if (wanted) startForegroundService(intent) else stopService(intent)
        return true
    }

    private fun section(title: String) = ui.text(title, 18f, pal.text, bold = true).apply {
        setPadding(0, 0, 0, ui.dp(8))
    }

    private fun button(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        setTextColor(Color.WHITE)
        background = ui.rounded(pal.primary, 10)
        setOnClickListener { onClick() }
    }

    private fun pickPhoto() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, PICK_PHOTO)
    }

    override fun onResume() {
        super.onResume()
        LiveState.appResumed++
    }

    override fun onPause() {
        LiveState.appResumed = (LiveState.appResumed - 1).coerceAtLeast(0)
        super.onPause()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_PHOTO && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: SecurityException) {
                // Permission could not be kept; the photo still shows until the app restarts.
            }
            settings.backgroundUri = uri.toString()
            settings.backgroundMode = Settings.BG_PHOTO
            recreate()
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
