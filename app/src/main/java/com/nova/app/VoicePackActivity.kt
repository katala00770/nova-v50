package com.nova.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.*

/**
 * Voice Pack Manager:
 * - Lists 7 offline voice packs (5 female + 2 male)
 * - Auto-registers prebundled offline voices on first launch
 * - Downloads/installs studio-cached & DSP-calibrated voice packs to filesDir/voices/
 * - Links to device System TTS offline HD voice data & ElevenLabs optional cloud voice
 */
class VoicePackActivity : Activity() {
    private lateinit var listCol: LinearLayout
    private lateinit var statusTv: TextView
    private val h = Handler(Looper.getMainLooper())
    private val accent by lazy { Themes.current(this).accent }

    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#0A0D16")
        window.navigationBarColor = Color.parseColor("#0A0D16")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A0D16"))
            fitsSystemWindows = true
        }

        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#111726"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val back = TextView(this).apply {
            text = "←"; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            minWidth = dp(48); minHeight = dp(48); contentDescription = "Back"
            setOnClickListener { finish() }
        }
        val title = TextView(this).apply {
            text = "Offline Voices (5♀ + 2♂)"
            textSize = 18f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
            setPadding(dp(8), 0, 0, 0)
        }
        val sysTtsBtn = TextView(this).apply {
            text = "System HD"; textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent); gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            minHeight = dp(48)
            contentDescription = "Download System HD offline speech voices"
            setOnClickListener {
                try { startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
                catch (_: Exception) { Toast.makeText(this@VoicePackActivity, "TTS installer unavailable", Toast.LENGTH_SHORT).show() }
            }
        }
        bar.addView(back)
        bar.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(sysTtsBtn)
        root.addView(bar)

        statusTv = TextView(this).apply {
            text = "Download any of 5 Female + 2 Male offline voices for lock-screen & Hey NOVA commands"
            textSize = 12f; setTextColor(Color.parseColor("#9BA8BD"))
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        root.addView(statusTv)

        listCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(4), dp(14), dp(24))
        }
        root.addView(ScrollView(this).apply { addView(listCol) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        render()
    }

    private fun render() {
        listCol.removeAllViews()

        val packInstalled = OfflineBrain.isPackInstalled(this)
        val packKb = OfflineBrain.packSizeKb(this)
        val lowDataOn = OfflineBrain.isFastLowData(this)

        val speedCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#131F35"))
                setStroke(dp(2), if (packInstalled) Color.parseColor("#2EE6A6") else accent)
            }

            addView(TextView(this@VoicePackActivity).apply {
                text = if (packInstalled) "⚡ Offline Fast-Brain Speed Pack (${packKb} KB ✓)" else "⚡ Offline Fast-Brain & Speed Pack"
                textSize = 15.5f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (packInstalled) Color.parseColor("#2EE6A6") else Color.WHITE)
            })
            addView(TextView(this@VoicePackActivity).apply {
                text = "Caches 12 instant Urdu/English voice replies + offline command engine for <30ms replies and ultra-low net usage."
                textSize = 12f; setTextColor(Color.parseColor("#C7D2E5"))
                setPadding(0, dp(4), 0, dp(8))
            })

            val lowRow = LinearLayout(this@VoicePackActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
            }
            val lowLbl = TextView(this@VoicePackActivity).apply {
                text = "Fast Low-Data Mode (Instant Offline + Cached Voice)"
                textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
            }
            val lowSw = Switch(this@VoicePackActivity).apply {
                isChecked = lowDataOn
                minimumWidth = dp(52); minimumHeight = dp(48)
                contentDescription = "Toggle Fast Low-Data Mode"
                setOnCheckedChangeListener { _, checked ->
                    OfflineBrain.setFastLowData(this@VoicePackActivity, checked)
                    statusTv.text = if (checked) "Fast Low-Data Mode ON — instant replies & minimal data" else "Full Cloud Voice Mode ON"
                }
            }
            lowRow.addView(lowLbl, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
            lowRow.addView(lowSw, LinearLayout.LayoutParams(-2, -2))
            addView(lowRow)

            val spPb = ProgressBar(this@VoicePackActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100; progress = 0; visibility = View.GONE
            }
            addView(spPb, LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(6); bottomMargin = dp(6) })

            val spStatus = TextView(this@VoicePackActivity).apply {
                text = if (packInstalled) "Installed • Ready for offline & Hey NOVA pop-up replies" else "Not downloaded yet — tap Download Speed Pack"
                textSize = 11.5f; setTextColor(Color.parseColor("#9BA8BD"))
                setPadding(0, 0, 0, dp(8))
            }
            addView(spStatus)

            val spBtns = LinearLayout(this@VoicePackActivity).apply { gravity = Gravity.START }
            val dlBtn = TextView(this@VoicePackActivity).apply {
                text = if (packInstalled) "Re-download Pack" else "Download Speed Pack"
                textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
                minHeight = dp(48); setPadding(dp(14), dp(8), dp(14), dp(8))
                setTextColor(Color.BLACK)
                contentDescription = "Download offline fast brain and cached voice speed pack"
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(accent) }
                setOnClickListener {
                    isEnabled = false
                    spPb.visibility = View.VISIBLE; spPb.progress = 5
                    spStatus.text = "Downloading Offline Speed Pack..."
                    Thread {
                        val ok = OfflineBrain.downloadSpeedPack(applicationContext) { pct, msg ->
                            h.post {
                                spPb.progress = pct
                                spStatus.text = msg
                            }
                        }
                        h.post {
                            isEnabled = true
                            spPb.visibility = View.GONE
                            statusTv.text = if (ok) "Offline Speed Pack ready (${OfflineBrain.packSizeKb(this@VoicePackActivity)} KB)" else "Speed Pack download failed"
                            render()
                        }
                    }.start()
                }
            }
            spBtns.addView(dlBtn, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })

            if (packInstalled) {
                val clrBtn = TextView(this@VoicePackActivity).apply {
                    text = "Clear Pack"
                    textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
                    minHeight = dp(48); setPadding(dp(14), dp(8), dp(14), dp(8))
                    setTextColor(Color.WHITE)
                    contentDescription = "Clear offline speed pack"
                    background = GradientDrawable().apply {
                        cornerRadius = dp(12).toFloat()
                        setColor(Color.parseColor("#1D2842"))
                        setStroke(dp(1), Color.parseColor("#3B4D75"))
                    }
                    setOnClickListener {
                        OfflineBrain.clearPack(this@VoicePackActivity)
                        statusTv.text = "Offline Speed Pack cleared"
                        render()
                    }
                }
                spBtns.addView(clrBtn, LinearLayout.LayoutParams(-2, -2))
            }
            addView(spBtns)
        }
        listCol.addView(speedCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        val activeOnline = Personas.effectiveVoice(this)
        val onlineCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#18223A"))
                setStroke(dp(2), accent)
            }
            addView(TextView(this@VoicePackActivity).apply {
                text = "Real Online Human Voice: $activeOnline"
                textSize = 15.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(accent)
            })
            addView(TextView(this@VoicePackActivity).apply {
                text = "Used automatically when online. Below packs run 100% OFFLINE (WhatsApp open, Lock mobile, Hey NOVA)."
                textSize = 12f; setTextColor(Color.parseColor("#C7D2E5"))
                setPadding(0, dp(4), 0, dp(10))
            })
            addView(TextView(this@VoicePackActivity).apply {
                text = "Change Online Voice & Persona →"
                textSize = 13f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
                minHeight = dp(48); setPadding(dp(14), dp(10), dp(14), dp(10))
                setTextColor(Color.BLACK)
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(accent) }
                setOnClickListener { startActivity(Intent(this@VoicePackActivity, PersonaActivity::class.java)) }
            })
        }
        listCol.addView(onlineCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        val selected = VoiceEngine.selectedId(this)
        val voices = VoiceEngine.all(this)
        val females = voices.filter { it.gender.equals("female", true) }
        val males = voices.filter { !it.gender.equals("female", true) }

        fun addSection(label: String, group: List<VoiceEngine.VoiceProfile>) {
            listCol.addView(TextView(this).apply {
                text = label
                textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.08f
                setTextColor(accent)
                setPadding(dp(4), dp(6), dp(4), dp(8))
            })
            for (v in group) renderVoiceCard(v, selected)
        }

        addSection("FEMALE OFFLINE VOICES (${females.size})", females)
        addSection("MALE OFFLINE VOICES (${males.size})", males)
    }

    private fun renderVoiceCard(v: VoiceEngine.VoiceProfile, selected: String) {
        val isSel = v.id == selected
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#131B2E"))
                setStroke(dp(if (isSel) 2 else 1), if (isSel) accent else Color.parseColor("#2A3652"))
            }
        }

        val topRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val genderIcon = if (v.gender == "female") "♀" else "♂"
        val nameTv = TextView(this).apply {
            text = "$genderIcon ${v.name}"
            textSize = 16f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (isSel) accent else Color.WHITE)
        }
        val sizeLabel = if (v.sizeKb >= 1024) String.format(java.util.Locale.US, "%.1f MB", v.sizeKb / 1024f) else "${v.sizeKb} KB"
        val sizeTv = TextView(this).apply {
            text = sizeLabel
            textSize = 12f; setTextColor(Color.parseColor("#8FA0B8"))
        }
        topRow.addView(nameTv, LinearLayout.LayoutParams(0, -2, 1f))
        topRow.addView(sizeTv)
        card.addView(topRow)

        val descTv = TextView(this).apply {
            text = "${v.description} • ${v.localeTag}" + (if (v.installed) " • Downloaded ✓" else " • Not downloaded")
            textSize = 12.5f; setTextColor(Color.parseColor("#B0BED2"))
            setPadding(0, dp(4), 0, dp(8))
        }
        card.addView(descTv)

        val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0; visibility = View.GONE
        }
        card.addView(pb, LinearLayout.LayoutParams(-1, dp(6)).apply { bottomMargin = dp(8) })

        val actions = LinearLayout(this).apply { gravity = Gravity.START }
        fun btn(label: String, filled: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label; textSize = 12.5f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            minHeight = dp(48); setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextColor(if (filled) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                if (filled) setColor(accent) else { setColor(Color.parseColor("#1D2842")); setStroke(dp(1), Color.parseColor("#3B4D75")) }
            }
            setOnClickListener { onClick() }
        }

        if (v.installed) {
            actions.addView(btn(if (isSel) "Active ✓" else "Use", isSel) {
                VoiceEngine.select(this, v.id)
                statusTv.text = "Selected offline voice: ${v.name}"
                render()
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })

            actions.addView(btn("Test Offline", false) {
                VoiceEngine.select(this, v.id)
                statusTv.text = "Testing offline voice ${v.name}..."
                val owner = Personas.userName(this)
                Thread {
                    VoiceEngine.speakOfflineBlocking(
                        applicationContext,
                        "Assalam o Alaikum $owner, main ${v.name} hoon. Offline voice pack bilkul ready hai.",
                        profileOverride = v
                    )
                    h.post { statusTv.text = "Finished offline test: ${v.name}" }
                }.start()
                render()
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })

            actions.addView(btn("Re-dl", false) {
                pb.visibility = View.VISIBLE; pb.progress = 0
                Thread {
                    val ok = VoiceEngine.downloadPack(applicationContext, v.id) { p -> h.post { pb.progress = p } }
                    h.post {
                        pb.visibility = View.GONE
                        statusTv.text = if (ok) "Re-downloaded ${v.name} studio offline pack" else "Download failed"
                        render()
                    }
                }.start()
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })

            if (!v.bundled) {
                actions.addView(btn("Delete", false) {
                    VoiceEngine.deletePack(this, v.id)
                    statusTv.text = "Deleted ${v.name}"
                    render()
                }, LinearLayout.LayoutParams(-2, -2))
            }
        } else {
            actions.addView(btn("Download ($sizeLabel)", true) {
                pb.visibility = View.VISIBLE; pb.progress = 0
                statusTv.text = "Downloading ${v.name} offline voice pack..."
                Thread {
                    val ok = VoiceEngine.downloadPack(applicationContext, v.id) { p -> h.post { pb.progress = p } }
                    h.post {
                        pb.visibility = View.GONE
                        if (ok) {
                            VoiceEngine.select(this, v.id)
                            statusTv.text = "Downloaded & selected ${v.name}"
                        } else {
                            statusTv.text = "Download failed for ${v.name}"
                        }
                        render()
                    }
                }.start()
            }, LinearLayout.LayoutParams(-2, -2))
        }

        card.addView(actions)
        listCol.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
    }
}
