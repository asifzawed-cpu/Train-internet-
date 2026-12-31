package com.example.speedmonitor

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch

class SettingsActivity : Activity() {

    private lateinit var settings: Settings
    private lateinit var pal: Palette
    private lateinit var ui: Ui

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        pal = settings.palette()
        ui = Ui(this, pal)

        actionBar?.apply {
            setBackgroundDrawable(ColorDrawable(pal.primary))
            setDisplayHomeAsUpEnabled(true)
            title = "Settings"
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24))
        }

        // Presets
        content.addView(ui.text("Travel presets", 18f, pal.text, bold = true), ui.lp(8))
        content.addView(ui.card().apply {
            addView(ui.text("Tap one to set everything at once. You can still change the options below.", 14f, pal.muted))
            val row = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, ui.dp(12), 0, 0)
            }
            Preset.entries.forEach { p ->
                val button = Button(this@SettingsActivity).apply {
                    text = p.label
                    isAllCaps = false
                    textSize = 12f
                    setTextColor(Color.WHITE)
                    background = ui.rounded(pal.primary, 10)
                    setOnClickListener {
                        settings.applyPreset(p)
                        this@SettingsActivity.recreate()
                    }
                }
                row.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { setMargins(0, 0, ui.dp(6), 0) })
            }
            addView(row)
        }, ui.lp(16))

        // Auto-check
        content.addView(ui.text("Automatic checks", 18f, pal.text, bold = true), ui.lp(8))
        content.addView(ui.card().apply {
            addView(Switch(this@SettingsActivity).apply {
                text = "Check speed automatically"
                setTextColor(pal.text)
                isChecked = settings.autoCheck
                setOnCheckedChangeListener { _, on -> settings.autoCheck = on }
            })
            addView(ui.text("Checks run only while the app is open, which saves battery.", 13f, pal.muted))
        }, ui.lp(16))

        // Interval
        content.addView(ui.text("How often to check", 18f, pal.text, bold = true), ui.lp(8))
        content.addView(ui.card().apply {
            val group = RadioGroup(this@SettingsActivity)
            val labels = listOf("30 seconds", "1 minute", "2 minutes", "5 minutes")
            labels.forEachIndexed { i, label ->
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

        // Threshold
        content.addView(ui.text("Warn me when download is below", 18f, pal.text, bold = true), ui.lp(8))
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

        // Theme
        content.addView(ui.text("Color theme", 18f, pal.text, bold = true), ui.lp(8))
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
                this@SettingsActivity.recreate()
            }
            addView(group)
        }, ui.lp(16))

        // Tips
        content.addView(ui.card().apply {
            addView(ui.label("Travel tips"))
            addView(ui.text(
                "• Keep the app open on the train for live checks.\n" +
                        "• The app re-tests when you switch between Wi-Fi and mobile data.\n" +
                        "• Choose Train / travel for checks every 30 seconds.",
                14f, pal.text
            ))
        })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(pal.bg)
            addView(content)
        }
        setContentView(scroll)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
