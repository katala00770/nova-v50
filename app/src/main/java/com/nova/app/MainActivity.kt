package com.nova.app

import android.Manifest
import android.animation.ObjectAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * NOVA Sunset / Pastel Peach Main Workspace:
 * - 4-Tab Workspace via floating curved SunsetNavBar: Home, Chat, Mic (center), Settings, Updates
 * - Preserves 100% of existing features: LiveService voice, Text/Code/Hosting Chat, Audio Share,
 *   Camera Vision, 98 Hub, Browser, Downloads, Backups, Wallpapers, Macros, Terminal, Reminders.
 */
class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var rootFrame: FrameLayout
    private lateinit var navBar: SunsetNavBar

    // Pages
    private lateinit var pageHome: LinearLayout
    private lateinit var pageChat: LinearLayout
    private lateinit var pageSettingsContainer: FrameLayout
    private lateinit var pageUpdates: LinearLayout

    // Home Views
    private lateinit var greetingTv: TextView
    private lateinit var orbView: SunsetOrbView
    private lateinit var statusTv: TextView
    private lateinit var muteNovaPill: TextView
    private lateinit var muteNovaIcon: IconView
    private lateinit var muteMicPill: TextView
    private lateinit var muteMicIcon: IconView
    private lateinit var heyNovaPill: LinearLayout
    private lateinit var heyNovaPillLabel: TextView
    private lateinit var heyNovaPillIcon: IconView
    private lateinit var cardWeatherTv: TextView
    private lateinit var cardWeatherSub: TextView
    private lateinit var cardTimeTv: TextView
    private lateinit var cardAzanTv: TextView
    private lateinit var cardAzanSub: TextView
    private lateinit var cardMusicTv: TextView
    private lateinit var cardMusicSub: TextView
    private lateinit var cardRemTv: TextView

    // Chat Views
    private lateinit var chatScroll: ScrollView
    private lateinit var chatList: LinearLayout
    private lateinit var chatInput: EditText
    private lateinit var speakReplyChip: TextView

    // Updates Feed
    private lateinit var updatesFeedList: LinearLayout

    // Drawer
    private lateinit var drawer: FrameLayout
    private lateinit var drawerPanel: LinearLayout
    private lateinit var drawerList: LinearLayout
    private var selectedDrawerKey = "hey_nova"
    private val expandedGroups = mutableSetOf("voice_ai", "browser_media")

    private var currentTab = 0
    private var active = false
    private var autoTried = false
    private var speakReplies = false
    private var activeAudioPlayer: MediaPlayer? = null
    private val textTurns = ArrayList<Pair<String, String>>()
    private val h = Handler(Looper.getMainLooper())
    private var tickRun: Runnable? = null
    private var tickN = 0
    private var fileMode = "decode"
    private var lastUiSig = ""

    private val REQ_FILE = 25; private val REQ_WALL = 24; private val REQ_CAM = 21
    private val REQ_PICK = 22; private val REQ_CAM_PERM = 23; private val REQ_MEDIA = 40
    private val REQ_BG_PHOTO = 26
    private val REQ_BG_VIDEO = 27
    private var bgVideoView: android.view.TextureView? = null
    private var bgVideoDimView: View? = null
    private var bgVideoPlayer: MediaPlayer? = null
    private var bgVideoPathLoaded: String? = null
    private var bgVideoMutedLoaded = true

    private val homeCircleBtns = ArrayList<FrameLayout>()
    private val homeCards = ArrayList<Triple<LinearLayout, IconView, TextView>>()
    private val homeSecondaryPills = ArrayList<Pair<LinearLayout, IconView>>()

    private val feedListener: (List<WallBus.FeedEvt>) -> Unit = { list ->
        h.post {
            navBar.hasUpdatesDot = list.isNotEmpty() && currentTab != 3
            if (::updatesFeedList.isInitialized) renderUpdatesFeed(list)
        }
    }

    private fun dp(x: Int) = SunsetUiHelper.dp(this, x)
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private fun sysDim(name: String): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }
    private fun statusBarH() = sysDim("status_bar_height")
    private fun navBarH() = sysDim("navigation_bar_height")
    private fun fmtTime(ms: Long, pattern: String = "h:mm a"): String =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("Asia/Karachi") }.format(Date(ms))

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.parseColor("#080D1B")
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN

        prefs = getSharedPreferences("nova", MODE_PRIVATE)
        prefs.edit().putBoolean("college", false).apply()
        I18n.applyDirection(this)
        try { Memory.init(this) } catch (_: Throwable) {}
        try { ChatLog.init(this) } catch (_: Throwable) {}
        try { ClipStore.start(this) } catch (_: Throwable) {}
        try { TaskStore.purgeExpired(this) } catch (_: Throwable) {}
        try { Prayer.scheduleNext(this) } catch (_: Throwable) {}
        Thread { try { Memory.pruneChat(applicationContext, 3) } catch (_: Throwable) {} }.start()

        rootFrame = FrameLayout(this).apply {
            background = SunsetUiHelper.pageBg(this@MainActivity)
        }

        pageHome = buildHomePage()
        pageChat = buildChatPage()
        pageSettingsContainer = FrameLayout(this)
        pageUpdates = buildUpdatesPage()

        val pagesHolder = FrameLayout(this).apply {
            setPadding(0, statusBarH(), 0, 0)
            addView(pageHome, FrameLayout.LayoutParams(-1, -1))
            addView(pageChat, FrameLayout.LayoutParams(-1, -1))
            addView(pageSettingsContainer, FrameLayout.LayoutParams(-1, -1))
            addView(pageUpdates, FrameLayout.LayoutParams(-1, -1))
        }
        val vidView = android.view.TextureView(this).apply {
            visibility = View.GONE
            surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    syncVideoBackground()
                }
                override fun onSurfaceTextureSizeChanged(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    val p = bgVideoPlayer
                    if (p != null && p.videoWidth > 0 && p.videoHeight > 0) {
                        VideoWallHelper.applyCenterCropMatrix(this@apply, p.videoWidth, p.videoHeight)
                    }
                }
                override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture): Boolean {
                    releaseBgVideoPlayer()
                    return true
                }
                override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) {}
            }
        }
        bgVideoView = vidView
        val vidDim = View(this).apply {
            visibility = View.GONE
        }
        bgVideoDimView = vidDim
        rootFrame.addView(vidView, FrameLayout.LayoutParams(-1, -1))
        rootFrame.addView(vidDim, FrameLayout.LayoutParams(-1, -1))
        rootFrame.addView(pagesHolder, FrameLayout.LayoutParams(-1, -1))

        navBar = SunsetNavBar(this).apply {
            onTabSelected = { idx -> switchTab(idx) }
            onMicClick = { toggle() }
        }
        rootFrame.addView(navBar, FrameLayout.LayoutParams(-1, dp(96), Gravity.BOTTOM).apply {
            bottomMargin = navBarH()
        })

        // Curved Glassmorphic Side Drawer
        drawer = FrameLayout(this).apply { visibility = View.GONE }
        drawer.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#99040712"))
            contentDescription = "Close drawer backdrop"
            setOnClickListener { closeDrawer() }
        }, FrameLayout.LayoutParams(-1, -1))
        drawerPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SunsetUiHelper.curvedSidebarBg(this@MainActivity)
            elevation = dp(16).toFloat()
            setPadding(dp(12), dp(14), dp(16), dp(14))
            isClickable = true
        }
        drawerList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pw = minOf(dp(294), (resources.displayMetrics.widthPixels * 0.80f).toInt())
        drawer.addView(drawerPanel, FrameLayout.LayoutParams(pw, -1, Gravity.START).apply {
            leftMargin = dp(10)
            topMargin = statusBarH() + dp(10)
            bottomMargin = navBarH() + dp(12)
        })
        rootFrame.addView(drawer, FrameLayout.LayoutParams(-1, -1))

        setContentView(rootFrame)
        buildDrawer()
        rebuildSettingsPage()
        lastUiSig = computeUiSig()
        syncVideoBackground()
        switchTab(0)

        val saved = prefs.getInt("vol", 100)
        Vol.boost = if (saved > 100) saved / 100f else 1f
        try { ClipWatch.autoStart(this) } catch (_: Throwable) {}
        try { askStartupPerms() } catch (_: Throwable) {}
        try { WakeService.syncWithPrefs(this) } catch (_: Throwable) {}
        try {
            if (prefs.getBoolean("robot", true) && Settings.canDrawOverlays(this)) RobotPet.show(this)
        } catch (_: Throwable) {}
        try { handleDeepLink(intent) } catch (_: Throwable) {}
    }

    // ==================== TAB 0: HOME ====================
    private fun buildHomePage(): LinearLayout {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(96) + navBarH())
        }

        // Top Header: Menu | NOVA + Greeting | Browser + Hub
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        val menuBtn = SunsetUiHelper.circleIconBtn(this, "menu", "Open navigation menu") { openDrawer() }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
        }
        titleCol.addView(TextView(this).apply {
            text = "NOVA"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.22f
            setTextColor(SunsetColors.TEXT_PRIMARY)
            gravity = Gravity.CENTER
        })
        greetingTv = TextView(this).apply {
            text = "Ready for ${Personas.userName(this@MainActivity)}"
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            gravity = Gravity.CENTER
        }
        titleCol.addView(greetingTv)
        val styleBtn = SunsetUiHelper.circleIconBtn(this, "palette", "Change Background Photo and Liquid Colors") { openStyleStudio() }.apply {
            tag = "home_bg_style_btn"
        }
        val browserBtn = SunsetUiHelper.circleIconBtn(this, "cloud", "Open NOVA Browser") { NovaBrowser.openUi(this) }
        val hubBtn = SunsetUiHelper.circleIconBtn(this, "grid", "Open NOVA 98 Tools Hub") {
            startActivity(Intent(this, NovaHubActivity::class.java))
        }
        homeCircleBtns.clear()
        homeCircleBtns.addAll(listOf(menuBtn, styleBtn, browserBtn, hubBtn))
        top.addView(menuBtn, lp(dp(48), dp(48)))
        top.addView(titleCol, lp(0, -2, 1f))
        top.addView(styleBtn, lp(dp(48), dp(48)).apply { rightMargin = dp(6) })
        top.addView(browserBtn, lp(dp(48), dp(48)).apply { rightMargin = dp(6) })
        top.addView(hubBtn, lp(dp(48), dp(48)))
        page.addView(top, lp(-1, -2))

        // Center Glowing Particle Orb
        val orbContainer = FrameLayout(this).apply {
            setPadding(dp(16), 0, dp(16), 0)
        }
        orbView = SunsetOrbView(this).apply {
            setOnClickListener { toggle() }
        }
        orbContainer.addView(orbView, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        page.addView(orbContainer, lp(-1, 0, 1f))

        // Live Status Pill
        statusTv = TextView(this).apply {
            text = "Ready"
            textSize = 13f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(dp(20), dp(2), dp(20), dp(8))
        }
        page.addView(statusTv, lp(-1, -2))

        // Stylish 3D Glassmorphic Quick Action Pills
        val ctrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), dp(10))
        }
        val heyOn = WakeService.isHeyNovaEnabled(this)
        val heyTriple = SunsetUiHelper.stylishActionPill(
            this, "sparkle", if (heyOn) "Hey NOVA ON" else "Hey NOVA",
            "Configure Hey NOVA hands-free wake (long-press for fast pop-up)",
            primary = heyOn, tagName = "hey_nova_pill"
        ) { startActivity(Intent(this, VoiceBiometricsActivity::class.java)) }
        heyNovaPill = heyTriple.first
        heyNovaPillIcon = heyTriple.second
        heyNovaPillLabel = heyTriple.third
        heyNovaPill.setOnLongClickListener {
            WakeService.triggerManualPopup(this)
            true
        }

        val stylePillTriple = SunsetUiHelper.stylishActionPill(
            this, "palette", "BG & Color", "Customize background picture and liquid glass colors", tagName = "bg_style_pill"
        ) { openStyleStudio() }

        val camTriple = SunsetUiHelper.stylishActionPill(
            this, "camera", "Vision", "Camera Vision", tagName = "vision_pill"
        ) { takePhoto() }

        val muteNovaTriple = SunsetUiHelper.stylishActionPill(
            this, "vol_up", "Voice ON", "Mute NOVA speaker", tagName = "mute_nova_pill"
        ) {
            Vol.speakerMuted = !Vol.speakerMuted
            refreshMute()
        }
        muteNovaIcon = muteNovaTriple.second
        muteNovaPill = muteNovaTriple.third

        val muteMicTriple = SunsetUiHelper.stylishActionPill(
            this, "mic", "Mic ON", "Mute Microphone", tagName = "mute_mic_pill"
        ) {
            val m = !Vol.micMuted
            val c = LiveService.liveClient
            if (c != null) c.setMicMuted(m) else Vol.micMuted = m
            refreshMute()
        }
        muteMicIcon = muteMicTriple.second
        muteMicPill = muteMicTriple.third

        val voicesTriple = SunsetUiHelper.stylishActionPill(
            this, "music", "7 Voices", "Downloadable Offline Voice Packs (5 Female, 2 Male)", tagName = "voices_pill"
        ) { startActivity(Intent(this, VoicePackActivity::class.java)) }

        val agentsTriple = SunsetUiHelper.stylishActionPill(
            this, "bolt", "Agents", "Open NOVA 17 Live Agents Control Hub", tagName = "agents_pill"
        ) { startActivity(Intent(this, AgentsActivity::class.java)) }

        val contactsTriple = SunsetUiHelper.stylishActionPill(
            this, "person", "Contacts", "Open NOVA Private Contacts to add or edit numbers", tagName = "contacts_pill"
        ) { startActivity(Intent(this, ProfileActivity::class.java)) }

        val dlTriple = SunsetUiHelper.stylishActionPill(
            this, "download", "Downloads", "Open Downloads Manager", tagName = "downloads_pill"
        ) { startActivity(Intent(this, DownloadsActivity::class.java)) }

        homeSecondaryPills.clear()
        homeSecondaryPills.addAll(listOf(
            stylePillTriple.first to stylePillTriple.second,
            camTriple.first to camTriple.second,
            voicesTriple.first to voicesTriple.second,
            agentsTriple.first to agentsTriple.second,
            contactsTriple.first to contactsTriple.second,
            dlTriple.first to dlTriple.second
        ))

        for (p in listOf(
            heyNovaPill, stylePillTriple.first, camTriple.first, muteNovaTriple.first, muteMicTriple.first,
            voicesTriple.first, agentsTriple.first, contactsTriple.first, dlTriple.first
        )) {
            ctrlRow.addView(p, lp(-2, dp(48)).apply { rightMargin = dp(8) })
        }
        page.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(ctrlRow)
        }, lp(-1, -2))

        // Liquid Glass Telemetry Cards Row
        val cardsRow = LinearLayout(this).apply { setPadding(dp(14), 0, dp(14), dp(4)) }
        homeCards.clear()
        val wPair = buildSunsetInfoCard("cloud", "Mausam", "--") { weatherTap() }
        cardWeatherSub = wPair.second; cardWeatherTv = wPair.third
        val tPair = buildSunsetInfoCard("clock", "Time", "--") { }
        cardTimeTv = tPair.third
        val aPair = buildSunsetInfoCard("moon", "Azan", "--") { SunsetDialogs.azanDialog(this) }
        cardAzanSub = aPair.second; cardAzanTv = aPair.third
        val mPair = buildSunsetInfoCard("music", "Music", "Play") { musicTap() }.also {
            it.first.setOnLongClickListener { musicDialog(); true }
        }
        cardMusicSub = mPair.second; cardMusicTv = mPair.third
        val rPair = buildSunsetInfoCard("bell", "Reminders", "--") {
            startActivity(Intent(this, RemindersActivity::class.java))
        }
        cardRemTv = rPair.third
        for (card in listOf(wPair.first, tPair.first, aPair.first, mPair.first, rPair.first)) {
            cardsRow.addView(card, lp(dp(110), dp(80)).apply { rightMargin = dp(10) })
        }
        page.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(cardsRow)
        }, lp(-1, -2))

        return page
    }

    private fun buildSunsetInfoCard(iconName: String, label: String, value: String, onClick: () -> Unit): Triple<LinearLayout, TextView, TextView> {
        val acc = SunsetColors.accent(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = SunsetUiHelper.glassCard(this@MainActivity, 20)
            contentDescription = label
            setOnClickListener { onClick() }
        }
        val hdr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val iv = IconView(this).apply {
            icon = iconName
            tint = acc
        }
        val lbl = TextView(this).apply {
            text = label
            textSize = 11f
            setTextColor(acc)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(4), 0, 0, 0)
        }
        hdr.addView(iv, lp(dp(13), dp(13)))
        hdr.addView(lbl)
        val valTv = TextView(this).apply {
            text = value
            textSize = 14.5f
            setTextColor(SunsetColors.TEXT_PRIMARY)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(0, dp(5), 0, 0)
        }
        box.addView(hdr)
        box.addView(valTv)
        homeCards.add(Triple(box, iv, lbl))
        return Triple(box, lbl, valTv)
    }

    // ==================== TAB 1: CHAT ====================
    private fun buildChatPage(): LinearLayout {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(98) + navBarH())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(10))
        }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(this).apply {
            text = "Chat with NOVA"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_PRIMARY)
        })
        titleCol.addView(TextView(this).apply {
            text = "Text, Code Studio, Offline Commands & Voice Notes"
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        })
        speakReplyChip = TextView(this).apply {
            text = "🔊 Speak: OFF"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.CORAL)
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = SunsetUiHelper.outlinePill(this@MainActivity, 20, SunsetColors.CORAL)
            contentDescription = "Toggle spoken replies in chat"
            setOnClickListener {
                speakReplies = !speakReplies
                text = if (speakReplies) "🔊 Speak: ON" else "🔊 Speak: OFF"
            }
        }
        val clearBtn = TextView(this).apply {
            text = "Clear"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_SECONDARY)
            gravity = Gravity.CENTER
            minimumHeight = dp(48)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = SunsetUiHelper.glassCard(this@MainActivity, 20)
            contentDescription = "Clear chat messages"
            setOnClickListener {
                textTurns.clear()
                chatList.removeAllViews()
                addTextBubble("nova", "Salam ${Personas.userName(this@MainActivity)}! Ask anything, build code, or say 'Nova, show source code'.")
            }
        }
        header.addView(titleCol, lp(0, -2, 1f))
        header.addView(speakReplyChip, lp(-2, dp(48)).apply { rightMargin = dp(6) })
        header.addView(clearBtn, lp(-2, dp(48)))
        page.addView(header)

        chatList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(12))
        }
        chatScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            background = SunsetUiHelper.glassCard(this@MainActivity, 22)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            addView(chatList)
        }
        page.addView(chatScroll, lp(-1, 0, 1f).apply { bottomMargin = dp(10) })

        addTextBubble("nova", "Salam ${Personas.userName(this)}! Main NOVA hoon. Likhen ya mic button tap karein.")

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chatInput = EditText(this).apply {
            hint = I18n.t(this@MainActivity, "type_hint")
            setHintTextColor(SunsetColors.TEXT_MUTED)
            setTextColor(SunsetColors.TEXT_PRIMARY)
            textSize = 14.5f
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEND
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = SunsetUiHelper.glassInput(this@MainActivity, 24)
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEND) { sendTyped(); true } else false }
        }
        val sendBtn = Button(this).apply {
            text = "Send"
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            isAllCaps = false
            minimumHeight = dp(48)
            background = SunsetUiHelper.gradientPill(this@MainActivity, 24)
            contentDescription = "Send chat message"
            setOnClickListener { sendTyped() }
        }
        inputRow.addView(chatInput, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
        inputRow.addView(sendBtn, lp(-2, dp(48)))
        page.addView(inputRow, lp(-1, -2))
        return page
    }

    // ==================== TAB 3: UPDATES ====================
    private fun buildUpdatesPage(): LinearLayout {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(100) + navBarH())
        }
        page.addView(TextView(this).apply {
            text = "Updates & Tools"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_PRIMARY)
        })
        page.addView(TextView(this).apply {
            text = "Downloads, Browser, Backups & Live Neural Log"
            textSize = 13f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            setPadding(0, dp(2), 0, dp(12))
        })

        // Quick Shortcut Grid Row
        val shortcuts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun quickTile(title: String, sub: String, act: () -> Unit): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = SunsetUiHelper.glassCard(this@MainActivity, 18)
            contentDescription = title
            setOnClickListener { act() }
            addView(TextView(this@MainActivity).apply {
                text = title; textSize = 14.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(SunsetColors.TEXT_PRIMARY)
            })
            addView(TextView(this@MainActivity).apply {
                text = sub; textSize = 11.5f; setTextColor(SunsetColors.CORAL); setPadding(0, dp(3), 0, 0)
            })
        }
        shortcuts.addView(quickTile("⬇ Downloads", "/NOVA-FILES/download") {
            startActivity(Intent(this, DownloadsActivity::class.java))
        }, lp(0, -2, 1f).apply { rightMargin = dp(8) })
        shortcuts.addView(quickTile("🌐 NOVA Browser", "View Source & HLS") {
            NovaBrowser.openUi(this)
        }, lp(0, -2, 1f).apply { leftMargin = dp(8) })
        page.addView(shortcuts, lp(-1, -2).apply { bottomMargin = dp(10) })

        val shortcuts2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        shortcuts2.addView(quickTile("📦 Code Backups", "Zip Projects & Exports") {
            startActivity(Intent(this, BackupsActivity::class.java))
        }, lp(0, -2, 1f).apply { rightMargin = dp(8) })
        shortcuts2.addView(quickTile("🧰 98 Command Hub", "Security, Song & Quran") {
            startActivity(Intent(this, NovaHubActivity::class.java))
        }, lp(0, -2, 1f).apply { leftMargin = dp(8) })
        page.addView(shortcuts2, lp(-1, -2).apply { bottomMargin = dp(14) })

        page.addView(TextView(this).apply {
            text = "LIVE ACTIVITY FEED"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            setPadding(dp(4), 0, 0, dp(8))
        })

        updatesFeedList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(this).apply {
            background = SunsetUiHelper.glassCard(this@MainActivity, 20)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            addView(updatesFeedList)
        }
        page.addView(sv, lp(-1, 0, 1f))
        renderUpdatesFeed(WallBus.feedSnapshot())
        return page
    }

    private fun renderUpdatesFeed(entries: List<WallBus.FeedEvt>) {
        updatesFeedList.removeAllViews()
        if (entries.isEmpty()) {
            updatesFeedList.addView(TextView(this).apply {
                text = "No recent events yet. Voice actions, tool executions, and browser downloads appear here in real time."
                textSize = 13f
                setTextColor(SunsetColors.TEXT_SECONDARY)
            })
            return
        }
        for (e in entries.reversed()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            row.addView(TextView(this).apply {
                text = e.tag
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(SunsetColors.CORAL)
            })
            row.addView(TextView(this).apply {
                text = e.text
                textSize = 13f
                setTextColor(SunsetColors.TEXT_PRIMARY)
            })
            updatesFeedList.addView(row)
            updatesFeedList.addView(View(this).apply { setBackgroundColor(SunsetColors.DIVIDER) }, lp(-1, dp(1)))
        }
    }

    private fun switchTab(idx: Int) {
        currentTab = idx
        navBar.selectedTab = idx
        pageHome.visibility = if (idx == 0) View.VISIBLE else View.GONE
        pageChat.visibility = if (idx == 1) View.VISIBLE else View.GONE
        pageSettingsContainer.visibility = if (idx == 2) View.VISIBLE else View.GONE
        pageUpdates.visibility = if (idx == 3) View.VISIBLE else View.GONE
        if (idx == 3) navBar.hasUpdatesDot = false
        if (idx == 2) rebuildSettingsPage()
    }

    private fun openThemeWidgetsDialog() {
        SunsetDialogs.themeDialog(
            this, Themes.current(this).accent, prefs,
            onApplyTheme = { orbView.invalidate(); refreshAllUi() },
            onPickWall = { pickWallpaper() },
            onPickVideo = { pickCustomBgVideo() },
            onSetStatic = { flag -> setStaticWallpaper(flag) },
            onSetLive = { setLiveWallpaper() }
        )
    }

    private fun openStyleStudio() {
        LiquidStyleStudio.show(
            this,
            onPickBgPhoto = { pickCustomBgPhoto() },
            onPickBgVideo = { pickCustomBgVideo() },
            onOpenWallpapers = { openThemeWidgetsDialog() },
            onSetLiveWallpaper = { setLiveWallpaper() },
            onOpenAntiTheft = { startActivity(Intent(this, AntiTheftActivity::class.java)) },
            onStyleChanged = { refreshAllUi() }
        )
    }

    private fun rebuildSettingsPage() {
        pageSettingsContainer.removeAllViews()
        val sv = SunsetSettingsUi.build(this, object : SunsetSettingsUi.Callbacks {
            override fun onCallAssistant() { toggle() }
            override fun onOpenTheme() { openStyleStudio() }
            override fun onOpenCodeStudio() { SunsetDialogs.codeStudioDialog(this@MainActivity, h) { s -> statusTv.text = s } }
            override fun onOpenMemories() { SunsetDialogs.memoriesDialog(this@MainActivity, h) { s -> statusTv.text = s } }
            override fun onOpenOverlayOptions() { toggleBubble() }
            override fun onOpenPrivacyShield() { settingsDialog() }
            override fun onOpenLegacySettings() { settingsDialog() }
            override fun onRefreshAll() { refreshAllUi() }
        })
        pageSettingsContainer.addView(sv, FrameLayout.LayoutParams(-1, -1))
    }

    private fun computeUiSig(): String {
        val wpTheme = prefs.getString("theme", "") ?: ""
        val orbMode = prefs.getString("orb_color", "") ?: ""
        val appTheme = prefs.getString("app_bg_theme", "") ?: ""
        return "${SunsetColors.bgVersion(this)}|${SunsetColors.bgMode(this)}|$appTheme|$wpTheme|$orbMode|${SunsetColors.accent(this)}|" +
            "${Personas.userName(this)}|${Personas.current(this).id}|${Personas.effectiveVoice(this)}|${VoiceEngine.selectedId(this)}"
    }

    private fun refreshAllUi() {
        lastUiSig = computeUiSig()
        greetingTv.text = "Ready for ${Personas.userName(this)}"
        rootFrame.background = SunsetUiHelper.pageBg(this)
        drawerPanel.background = SunsetUiHelper.curvedSidebarBg(this)
        navBar.refreshTheme()
        val acc = SunsetColors.accent(this)
        for (btn in homeCircleBtns) {
            btn.background = SunsetUiHelper.circleIconBg(this)
        }
        for ((pill, iv) in homeSecondaryPills) {
            pill.background = SunsetUiHelper.outlinePill(this, 24)
            iv.tint = acc
        }
        for ((box, iv, lbl) in homeCards) {
            box.background = SunsetUiHelper.glassCard(this, 20)
            iv.tint = acc
            lbl.setTextColor(acc)
        }
        refreshMute()
        syncVideoBackground()
        orbView.invalidate()
        buildDrawer()
        rebuildSettingsPage()
    }

    private fun releaseBgVideoPlayer() {
        try { bgVideoPlayer?.stop() } catch (_: Throwable) {}
        try { bgVideoPlayer?.reset() } catch (_: Throwable) {}
        try { bgVideoPlayer?.release() } catch (_: Throwable) {}
        bgVideoPlayer = null
        bgVideoPathLoaded = null
    }

    private fun syncVideoBackground() {
        val tv = bgVideoView ?: return
        val dim = bgVideoDimView ?: return
        if (!VideoWallHelper.isAppVideoActive(this)) {
            tv.visibility = View.GONE
            dim.visibility = View.GONE
            releaseBgVideoPlayer()
            return
        }
        val dimAlpha = (SunsetColors.bgDimPercent(this) * 2.55f).toInt().coerceIn(30, 210)
        dim.setBackgroundColor(Color.argb(dimAlpha, 4, 8, 18))
        dim.visibility = View.VISIBLE
        tv.visibility = View.VISIBLE
        if (!tv.isAvailable) return
        val st = tv.surfaceTexture ?: return
        val wantMuted = VideoWallHelper.isAppVideoMuted(this)
        val uri = VideoWallHelper.activeVideoUri(this)
        val key = VideoWallHelper.activeVideoKey(this)
        if (bgVideoPlayer != null && bgVideoPathLoaded == key) {
            if (bgVideoMutedLoaded != wantMuted) {
                bgVideoMutedLoaded = wantMuted
                val v = if (wantMuted) 0f else 1f
                try { bgVideoPlayer?.setVolume(v, v) } catch (_: Throwable) {}
            }
            if (bgVideoPlayer?.isPlaying == false) {
                try { bgVideoPlayer?.start() } catch (_: Throwable) {}
            }
            return
        }
        releaseBgVideoPlayer()
        try {
            val mp = MediaPlayer().apply {
                setDataSource(applicationContext, uri)
                setSurface(android.view.Surface(st))
                isLooping = true
                bgVideoMutedLoaded = wantMuted
                val v = if (wantMuted) 0f else 1f
                setVolume(v, v)
                setOnPreparedListener { p ->
                    VideoWallHelper.applyCenterCropMatrix(tv, p.videoWidth, p.videoHeight)
                    try { p.start() } catch (_: Throwable) {}
                }
                setOnCompletionListener { p ->
                    // Backup loop guarantee for OEMs where isLooping occasionally pauses
                    try { p.seekTo(0); p.start() } catch (_: Throwable) {}
                }
                setOnVideoSizeChangedListener { _, vw, vh ->
                    VideoWallHelper.applyCenterCropMatrix(tv, vw, vh)
                }
                setOnErrorListener { _, _, _ ->
                    releaseBgVideoPlayer()
                    h.postDelayed({ if (!isFinishing && !isDestroyed) syncVideoBackground() }, 600L)
                    true
                }
                prepareAsync()
            }
            bgVideoPlayer = mp
            bgVideoPathLoaded = key
        } catch (_: Throwable) {
            releaseBgVideoPlayer()
            h.postDelayed({ if (!isFinishing && !isDestroyed) syncVideoBackground() }, 800L)
        }
    }

    // ==================== CURVED GLASSMORPHIC SIDEBAR ====================
    private data class DrawerNavItem(val key: String, val icon: String, val label: String, val act: () -> Unit)
    private data class DrawerGroup(val id: String, val icon: String, val title: String, val items: List<DrawerNavItem>)

    private fun buildDrawer() {
        (drawerList.parent as? android.view.ViewGroup)?.removeView(drawerList)
        drawerPanel.removeAllViews(); drawerList.removeAllViews()
        val uName = Personas.userName(this)

        // Top Bar: Liquid Water Icon + Brand NOVA + PRO badge + User ID + Circular Avatar + Collapse button
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(4), dp(12))
        }
        val brandEmblem = FrameLayout(this).apply {
            background = SunsetUiHelper.gradientPill(this@MainActivity, 12)
            clipToOutline = true
            val iconBmp = try {
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = 4
                    inScaled = false
                }
                BitmapFactory.decodeResource(resources, R.drawable.nova_liquid_icon_1797213091190, opts)
            } catch (_: Throwable) { null }
            if (iconBmp != null) {
                addView(ImageView(this@MainActivity).apply {
                    setImageBitmap(iconBmp)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = "NOVA liquid glass emblem"
                }, FrameLayout.LayoutParams(-1, -1))
            } else {
                addView(IconView(this@MainActivity).apply { icon = "sparkle"; tint = Color.WHITE }, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
            }
        }
        val titleStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "NOVA"
            textSize = 18.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
            setTextColor(SunsetColors.TEXT_PRIMARY)
        })
        titleRow.addView(SunsetUiHelper.badge(this, "PRO", Color.parseColor("#33FFFFFF"), Color.WHITE).apply {
            textSize = 9.5f
            setPadding(dp(7), dp(2), dp(7), dp(2))
        }, lp(-2, -2).apply { leftMargin = dp(6) })
        titleStack.addView(titleRow)
        titleStack.addView(TextView(this).apply {
            text = "$uName • X32 Team"
            textSize = 11f
            setTextColor(SunsetColors.TEXT_MUTED)
        })

        val avatar = FrameLayout(this).apply {
            contentDescription = "Owner profile"
            background = Glass3dDrawable(resources.displayMetrics.density, 18f, primary = true, oval = true)
            setOnClickListener { closeDrawer(); startActivity(Intent(this@MainActivity, ProfileActivity::class.java)) }
            addView(TextView(this@MainActivity).apply {
                text = (uName.firstOrNull()?.uppercaseChar() ?: 'I').toString()
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-1, -1))
        }
        val collapseBtn = FrameLayout(this).apply {
            minimumWidth = dp(48); minimumHeight = dp(48)
            contentDescription = "Collapse navigation sidebar"
            tag = "drawer_close_btn"
            background = SunsetUiHelper.drawerItemPill(this@MainActivity)
            setOnClickListener { closeDrawer() }
            addView(IconView(this@MainActivity).apply { icon = "close"; tint = SunsetColors.TEXT_SECONDARY }, FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER))
        }

        head.addView(brandEmblem, lp(dp(34), dp(34)))
        head.addView(titleStack, lp(0, -2, 1f))
        head.addView(avatar, lp(dp(32), dp(32)).apply { rightMargin = dp(2) })
        head.addView(collapseBtn, lp(dp(48), dp(48)))
        drawerPanel.addView(head, lp(-1, -2))

        drawerPanel.addView(View(this).apply { setBackgroundColor(SunsetColors.DIVIDER) }, lp(-1, 1).apply {
            bottomMargin = dp(10)
        })

        drawerPanel.addView(TextView(this).apply {
            text = "MENU"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.14f
            setTextColor(SunsetColors.TEXT_MUTED)
            setPadding(dp(10), 0, dp(10), dp(6))
        })

        val groups = listOf(
            DrawerGroup("voice_ai", "mic", "Voice & AI", listOf(
                DrawerNavItem("hey_nova", "sparkle", "Hey NOVA Hands-Free") { closeDrawer(); startActivity(Intent(this, VoiceBiometricsActivity::class.java)) },
                DrawerNavItem("voices", "music", "Offline Voices (5♀ + 2♂)") { closeDrawer(); startActivity(Intent(this, VoicePackActivity::class.java)) },
                DrawerNavItem("agents", "bolt", "17 Live Agents & API Keys") { closeDrawer(); startActivity(Intent(this, AgentsActivity::class.java)) },
                DrawerNavItem("persona", "person", "AI Persona & Speech") { closeDrawer(); startActivity(Intent(this, PersonaActivity::class.java)) }
            )),
            DrawerGroup("browser_media", "cloud", "Browser & Media", listOf(
                DrawerNavItem("browser", "cloud", "NOVA Browser (Game Safe)") { closeDrawer(); NovaBrowser.openUi(this) },
                DrawerNavItem("wa_web", "chat", "WhatsApp Web (In-App)") { closeDrawer(); NovaBrowser.openWhatsAppWebUi(this) },
                DrawerNavItem("downloads", "download", "Downloads Manager") { closeDrawer(); startActivity(Intent(this, DownloadsActivity::class.java)) },
                DrawerNavItem("video", "music", "Video Player & Song ID") { closeDrawer(); SunsetDialogs.videoUrlDialog(this) },
                DrawerNavItem("song_ai", "music", "Song Search & Analysis") { closeDrawer(); NovaHubToolsUi.showSongAnalyzer(this, SunsetColors.CORAL) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) } }
            )),
            DrawerGroup("tools_sec", "grid", "Tools & Security", listOf(
                DrawerNavItem("antitheft", "shield", "Anti-Theft & Power Guard") { closeDrawer(); startActivity(Intent(this, AntiTheftActivity::class.java)) },
                DrawerNavItem("hub", "grid", I18n.t(this, "hub_btn") + " (98 Tools)") { closeDrawer(); startActivity(Intent(this, NovaHubActivity::class.java)) },
                DrawerNavItem("code_studio", "bolt", "NOVA Code Studio") { closeDrawer(); SunsetDialogs.codeStudioDialog(this, h) { statusTv.text = it } },
                DrawerNavItem("backups", "folder", "Code Backups (Zip)") { closeDrawer(); startActivity(Intent(this, BackupsActivity::class.java)) },
                DrawerNavItem("termux", "tune", "Terminal (Termux)") { closeDrawer(); SunsetDialogs.terminalDialog(this, SunsetColors.CORAL) },
                DrawerNavItem("vault", "lock", "Decode / Encrypt Vault") { closeDrawer(); SunsetDialogs.vaultMenu(this, { statusTv.text = it }) { mode -> fileMode = mode; startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_FILE) } }
            )),
            DrawerGroup("life_custom", "palette", "Personal & Studio", listOf(
                DrawerNavItem("reminders", "bell", "Reminders & Namaz Alarms") { closeDrawer(); startActivity(Intent(this, RemindersActivity::class.java)) },
                DrawerNavItem("memory", "grid", "Neural Memory Bank") { closeDrawer(); SunsetDialogs.memoriesDialog(this, h) { statusTv.text = it } },
                DrawerNavItem("chat_hist", "chat", "Chat History") { closeDrawer(); SunsetDialogs.chatHistoryDialog(this, h) { statusTv.text = it } },
                DrawerNavItem("islamic", "moon", I18n.t(this, "qibla") + " & Shan-e-Nuzool") { closeDrawer(); NovaHubToolsUi.showIslamicHub(this, SunsetColors.CORAL) },
                DrawerNavItem("bg_style", "palette", "Background Photo & Colors") { closeDrawer(); openStyleStudio() },
                DrawerNavItem("widgets", "palette", "Wallpaper Widgets (32)") { closeDrawer(); openThemeWidgetsDialog() },
                DrawerNavItem("anim", "sun", "Animation Studio & Macros") { closeDrawer(); SunsetDialogs.animStudio(this, Themes.current(this).accent, prefs) { statusTv.text = it } },
                DrawerNavItem("contacts", "person", "NOVA Contacts & Profile") { closeDrawer(); startActivity(Intent(this, ProfileActivity::class.java)) },
                DrawerNavItem("failed", "close", "Failed Tasks & Macros") { closeDrawer(); SunsetDialogs.failedTasksDialog(this) { statusTv.text = it } }
            ))
        )

        for (grp in groups) {
            val isOpen = expandedGroups.contains(grp.id)
            val hdr = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                contentDescription = "${grp.title} menu section"
                setPadding(dp(12), dp(8), dp(10), dp(8))
                background = SunsetUiHelper.drawerItemPill(this@MainActivity)
                setOnClickListener {
                    if (expandedGroups.contains(grp.id)) expandedGroups.remove(grp.id) else expandedGroups.add(grp.id)
                    buildDrawer()
                }
            }
            hdr.addView(IconView(this).apply { icon = grp.icon; tint = SunsetColors.TEXT_SECONDARY }, lp(dp(18), dp(18)))
            hdr.addView(TextView(this).apply {
                text = grp.title
                textSize = 14f
                typeface = if (isOpen) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(SunsetColors.TEXT_PRIMARY)
                setPadding(dp(12), 0, 0, 0)
            }, lp(0, -2, 1f))
            hdr.addView(IconView(this).apply {
                icon = "chevron"
                tint = SunsetColors.TEXT_MUTED
                rotation = if (isOpen) 90f else 0f
            }, lp(dp(15), dp(15)))
            drawerList.addView(hdr, lp(-1, -2).apply { bottomMargin = dp(2) })

            if (isOpen) {
                for (item in grp.items) {
                    val isSel = selectedDrawerKey == item.key
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(48)
                        contentDescription = item.label
                        tag = "drawer_item_${item.key}"
                        setPadding(dp(16), dp(8), dp(12), dp(8))
                        background = if (isSel) SunsetUiHelper.drawerActivePill(this@MainActivity) else SunsetUiHelper.drawerItemPill(this@MainActivity)
                        setOnClickListener {
                            selectedDrawerKey = item.key
                            item.act()
                        }
                    }
                    row.addView(View(this).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(if (isSel) SunsetColors.CYAN else SunsetColors.DIVIDER)
                        }
                    }, lp(dp(6), dp(6)).apply { rightMargin = dp(10) })
                    row.addView(IconView(this).apply {
                        icon = item.icon
                        tint = if (isSel) Color.WHITE else SunsetColors.TEXT_SECONDARY
                    }, lp(dp(17), dp(17)))
                    row.addView(TextView(this).apply {
                        text = item.label
                        textSize = 13.5f
                        typeface = if (isSel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                        setTextColor(if (isSel) Color.WHITE else SunsetColors.TEXT_SECONDARY)
                        maxLines = 1
                        setPadding(dp(10), 0, 0, 0)
                    }, lp(0, -2, 1f))
                    drawerList.addView(row, lp(-1, -2).apply {
                        leftMargin = dp(10)
                        bottomMargin = dp(3)
                    })
                }
            }
        }

        // Embedded Glass "BULLETIN / NOTICE" Card matching curved sidebar aesthetic
        val wakeEnabled = WakeService.isHeyNovaEnabled(this)
        val matchRequired = WakeService.isVoiceMatchRequired(this)
        val lockOk = WakeService.isLockScreenAllowed(this)
        val noticeCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(74)
            contentDescription = "Voice Match and Call Guard Notice"
            setPadding(dp(14), dp(12), dp(12), dp(12))
            background = SunsetUiHelper.glassCard(this@MainActivity, 18, Color.parseColor("#B0161F38"), Color.parseColor("#55FFFFFF"))
            setOnClickListener {
                selectedDrawerKey = "hey_nova"
                closeDrawer()
                startActivity(Intent(this@MainActivity, VoiceBiometricsActivity::class.java))
            }
        }
        val noticeTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        noticeTxt.addView(TextView(this).apply {
            text = "BULLETIN • LIVE"
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.12f
            setTextColor(SunsetColors.CYAN)
        })
        noticeTxt.addView(TextView(this).apply {
            text = "NOTICE"
            textSize = 16.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        noticeTxt.addView(TextView(this).apply {
            text = "Hey NOVA: ${if (wakeEnabled) "ON" else "OFF"} • Lock: ${if (lockOk) "ON" else "OFF"} • Open Mic"
            textSize = 10.5f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            maxLines = 2
        })
        noticeCard.addView(noticeTxt, lp(0, -2, 1f))
        noticeCard.addView(NoticePrismView(this), lp(dp(50), dp(54)).apply { leftMargin = dp(6) })
        drawerList.addView(noticeCard, lp(-1, -2).apply {
            topMargin = dp(10)
            bottomMargin = dp(8)
        })

        drawerPanel.addView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(drawerList)
        }, lp(-1, 0, 1f))

        // Bottom Pinned Curved Footer Actions (Settings & Close Menu)
        drawerPanel.addView(View(this).apply { setBackgroundColor(SunsetColors.DIVIDER) }, lp(-1, 1).apply {
            topMargin = dp(6); bottomMargin = dp(6)
        })
        fun footerRow(iconName: String, title: String, act: () -> Unit): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            contentDescription = title
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = SunsetUiHelper.drawerItemPill(this@MainActivity)
            setOnClickListener { act() }
            addView(IconView(this@MainActivity).apply { icon = iconName; tint = SunsetColors.TEXT_SECONDARY }, lp(dp(18), dp(18)))
            addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(SunsetColors.TEXT_PRIMARY)
                setPadding(dp(12), 0, 0, 0)
            })
        }
        drawerPanel.addView(footerRow("settings", "All System Settings") { closeDrawer(); settingsDialog() }, lp(-1, -2))
        drawerPanel.addView(footerRow("close", "Close Sidebar") { closeDrawer() }, lp(-1, -2))
    }

    private fun openDrawer() {
        buildDrawer()
        drawer.visibility = View.VISIBLE; drawerPanel.translationX = -dp(340).toFloat()
        ObjectAnimator.ofFloat(drawerPanel, "translationX", -dp(340).toFloat(), 0f).setDuration(240).start()
    }

    private fun closeDrawer() {
        if (drawer.visibility != View.VISIBLE) return
        ObjectAnimator.ofFloat(drawerPanel, "translationX", 0f, -dp(340).toFloat()).setDuration(190).start()
        h.postDelayed({ drawer.visibility = View.GONE }, 200)
    }

    @Deprecated("simple")
    override fun onBackPressed() {
        when {
            drawer.visibility == View.VISIBLE -> closeDrawer()
            currentTab != 0 -> switchTab(0)
            else -> super.onBackPressed()
        }
    }

    // ==================== CARDS / TELEMETRY ====================
    private fun updateCards(all: Boolean = false) {
        val now = System.currentTimeMillis()
        cardTimeTv.text = fmtTime(now)
        val mp = MusicPlayer.current
        cardMusicSub.text = if (mp != null) mp.title.take(12) else "Music"
        cardMusicTv.text = if (MusicPlayer.isPlaying()) "Pause" else "Play"
        if (all || tickN % 15 == 0) {
            val nx = Prayer.nextPrayer(now)
            cardAzanSub.text = nx?.first ?: "Azan"
            cardAzanTv.text = if (nx != null) fmtTime(nx.second) else "--"
            val ts = TaskStore.all(this).map { it.optLong("at") }.filter { it > now } +
                ReminderStore.all(this).filter { it.enabled && it.nextTriggerMs > now }.map { it.nextTriggerMs }
            cardRemTv.text = if (ts.isEmpty()) "None" else fmtTime(ts.minOrNull() ?: 0L)
        }
        val w = Weather.cached(this)
        if (w != null) {
            cardWeatherSub.text = w.second
            cardWeatherTv.text = w.first
        }
    }

    private fun weatherTap() {
        statusTv.text = "Fetching weather..."
        Weather.refresh(this, true) {
            updateCards(true)
            statusTv.text = Weather.cached(this)?.let { "Weather: ${it.first}, ${it.second}" } ?: "Weather unavailable"
        }
    }

    private fun musicTap() {
        when {
            MusicPlayer.isPlaying() -> statusTv.text = MusicPlayer.pause()
            MusicPlayer.current != null -> statusTv.text = MusicPlayer.resume()
            else -> {
                statusTv.text = "Searching songs..."
                Thread { val r = MusicPlayer.playQuery(this, "", "random"); h.post { statusTv.text = r } }.start()
            }
        }
        updateCards()
    }

    private fun musicDialog() {
        val items = listOf<Pair<String, () -> Unit>>(
            "🔍 Identify / Analyze Playing Song" to { NovaHubToolsUi.showSongAnalyzer(this, SunsetColors.CORAL) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) } },
            "▶ Shuffle Phone Songs" to { Thread { val r = MusicPlayer.playQuery(this, "", "random"); h.post { statusTv.text = r } }.start() },
            "⏯ Pause / Resume" to { statusTv.text = if (MusicPlayer.isPlaying()) MusicPlayer.pause() else MusicPlayer.resume() },
            "⏭ Next" to { statusTv.text = MusicPlayer.next() },
            "⏮ Previous" to { statusTv.text = MusicPlayer.prev() },
            "⏹ Stop" to { statusTv.text = MusicPlayer.stop() }
        )
        AlertDialog.Builder(this).setTitle("🎵 Music Controls").setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }.show()
    }

    // ==================== CHAT / AUDIO SHARE ====================
    private fun addTextBubble(role: String, text: String): TextView {
        val isUser = role == "user"
        val wrap = LinearLayout(this).apply {
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(dp(2), dp(4), dp(2), dp(4))
        }
        val tv = TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(if (isUser) Color.WHITE else SunsetColors.TEXT_PRIMARY)
            setTextIsSelectable(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = if (isUser) {
                SunsetUiHelper.gradientPill(this@MainActivity, 18)
            } else {
                SunsetUiHelper.glassCard(this@MainActivity, 18)
            }
        }
        tv.maxWidth = (resources.displayMetrics.widthPixels * 0.76f).toInt()
        wrap.addView(tv, lp(-2, -2))
        chatList.addView(wrap, lp(-1, -2))
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    private fun sendTyped() {
        val raw = chatInput.text.toString().trim()
        if (raw.isEmpty()) return
        val t = NovaRepo.expandText(this, raw)
        chatInput.setText("")
        if (active && currentTab == 0) {
            LiveService.sendText(t)
            return
        }
        switchTab(1)
        sendToTextChat(t)
    }

    private fun sendToTextChat(prompt: String) {
        addTextBubble("user", prompt)
        textTurns.add("user" to prompt)
        ChatLog.add("user", prompt)
        val replyView = addTextBubble("nova", "Thinking...")
        statusTv.text = "Generating reply..."

        Thread {
            val replyText = try {
                val low = prompt.lowercase()
                val quickLocal = OfflineBrain.tryHandle(applicationContext, prompt)
                if (quickLocal != null) {
                    quickLocal
                } else if (low.contains("show source code") || low.contains("view source") || low.contains("page source")) {
                    VoiceIntelligence.offlineReply(applicationContext, prompt)
                } else if (!Net.online(applicationContext)) {
                    VoiceIntelligence.offlineReply(applicationContext, prompt)
                } else if (!Keys.hasAnyAi(applicationContext)) {
                    "Sir, Gemini ya OpenAI API key add nahi hai — Setup mein key daal dein taake Chat live chale."
                } else when {
                    AiRouter.isHostingRequest(prompt) -> AiRouter.openHosting(applicationContext, prompt)
                    AiRouter.isCodeRequest(prompt) -> {
                        val res = AiRouter.routeCodeTask(applicationContext, prompt) { p -> h.post { statusTv.text = p } }
                        if (res.ok) "${res.message}\nBackup: ${res.backupDir}\nZip: ${res.zipPath}\n\n${res.code.take(1500)}" else res.message
                    }
                    else -> callTextAi(prompt)
                }
            } catch (e: Throwable) {
                "Error aaya Sir: ${Net.friendly(applicationContext, e.message ?: "unknown error")}"
            }
            textTurns.add("model" to replyText)
            ChatLog.add("nova", replyText)
            h.post {
                replyView.text = replyText
                statusTv.text = I18n.t(this@MainActivity, "ready")
                chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
            }
            if (speakReplies && !Vol.speakerMuted && replyText.isNotBlank()) {
                if (OfflineBrain.isFastLowData(applicationContext)) {
                    val clip = OfflineBrain.lookupCachedClip(applicationContext, replyText)
                    if (clip != null) VoiceEngine.playAudioFile(applicationContext, clip)
                    else VoiceEngine.speakOfflineBlocking(applicationContext, replyText.take(600))
                } else {
                    VoiceEngine.speakBlocking(applicationContext, replyText.take(600))
                }
            }
        }.start()
    }

    private fun callTextAi(prompt: String): String {
        val detectedLang = I18n.detectLanguage(prompt)
        val repairedPrompt = VoiceIntelligence.repairSttGarble(prompt)
        val normalized = I18n.normalizeUrduDialect(repairedPrompt)
        val persona = Personas.current(this)
        val user = Personas.userName(this)
        val contactsHint = NovaContacts.all(this).take(12).joinToString("; ") {
            "${it.name}${if (it.relation.isNotBlank()) "(${it.relation})" else ""}:${it.number}"
        }
        val sys = persona.prompt(user) +
            "\nReply concisely in the user's detected language ($detectedLang). Normalized: $normalized" +
            "\nAlways call $user 'Sir' in a loyal best-friend tone. Execute every requested phone/WhatsApp/group/channel/status/browser/system action immediately via tools." +
            "\nIf a button isn't found directly, autonomously call read_screen / click_text / tap_at yourself — never ask Sir where a button is." +
            (if (contactsHint.isNotBlank()) "\nNOVA contacts: $contactsHint" else "")

        val oaiFirst = AiCloud.shouldUseOpenAiFirst(applicationContext)
        fun runOpenAiChat(): OpenAiRest.LoopResult? {
            if (!Keys.hasOpenAiKey(applicationContext)) return null
            val hist = JSONArray()
            for ((role, txt) in textTurns.takeLast(12)) {
                val r = if (role == "user") "user" else "assistant"
                val t = txt.trim()
                if (t.isNotEmpty()) hist.put(JSONObject().put("role", r).put("content", t))
            }
            if (hist.length() == 0) hist.put(JSONObject().put("role", "user").put("content", repairedPrompt))
            return OpenAiRest.runToolLoop(
                ctx = applicationContext,
                systemPrompt = sys,
                historyMessages = hist,
                geminiDeclarations = OfflineBrain.fastToolDeclarations(),
                maxSteps = 4,
                maxTokens = 450
            ) { fnName, fnArgs ->
                Tools.execute(applicationContext, fnName, fnArgs)
            }
        }

        var lastOaiErr = ""
        if (oaiFirst) {
            val oai = runOpenAiChat()
            if (oai?.ok == true) return oai.text.ifBlank { "Ho gaya Sir." }
            lastOaiErr = oai?.error.orEmpty()
            if (!Keys.hasGeminiKey(applicationContext)) {
                return "OpenAI reply nahi aayi Sir: ${Net.friendly(applicationContext, lastOaiErr.ifBlank { "API error" })}"
            }
        }

        // Build strictly alternating user/model turns so Gemini never returns HTTP 400!
        val mergedTurns = ArrayList<Pair<String, String>>()
        for ((role, txt) in textTurns.takeLast(12)) {
            val r = if (role == "user") "user" else "model"
            val clean = if (r == "user" && txt == prompt) repairedPrompt else txt.trim()
            if (clean.isEmpty()) continue
            if (mergedTurns.isNotEmpty() && mergedTurns.last().first == r) {
                val prev = mergedTurns.removeAt(mergedTurns.lastIndex)
                mergedTurns.add(r to (prev.second + "\n" + clean))
            } else {
                mergedTurns.add(r to clean)
            }
        }
        while (mergedTurns.isNotEmpty() && mergedTurns.first().first != "user") {
            mergedTurns.removeAt(0)
        }
        if (mergedTurns.isEmpty() || mergedTurns.last().first != "user") {
            mergedTurns.add("user" to repairedPrompt)
        }

        val contents = JSONArray()
        for ((r, txt) in mergedTurns) {
            contents.put(JSONObject().put("role", r).put("parts", JSONArray().put(JSONObject().put("text", txt))))
        }
        val toolsArr = JSONArray().put(JSONObject().put("functionDeclarations", OfflineBrain.fastToolDeclarations()))

        val genCfg = JSONObject()
            .put("maxOutputTokens", 420)
            .put("temperature", 0.3)

        var lastGemErr = ""
        for (step in 0..2) {
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
                .put("contents", contents)
                .put("tools", toolsArr)
                .put("generationConfig", genCfg)
            val res = GeminiRest.post(applicationContext, body)
            if (!res.ok) {
                lastGemErr = res.text
                if (!oaiFirst) {
                    val oai = runOpenAiChat()
                    if (oai?.ok == true) return oai.text.ifBlank { "Ho gaya Sir." }
                    if (oai != null) lastOaiErr = oai.error
                }
                val detail = listOf(lastGemErr, lastOaiErr).filter { it.isNotBlank() }.joinToString(" | ").take(220)
                return "AI reply nahi aayi Sir (${Net.friendly(applicationContext, detail)})"
            }
            try {
                val content = JSONObject(res.text).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                val parts = content?.optJSONArray("parts") ?: JSONArray()
                val textSb = StringBuilder()
                val fnCalls = ArrayList<JSONObject>()
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    p.optString("text", "").takeIf { it.isNotEmpty() }?.let { textSb.append(it) }
                    p.optJSONObject("functionCall")?.let { fnCalls.add(it) }
                }
                if (fnCalls.isEmpty()) {
                    return textSb.toString().trim().ifBlank { "Ho gaya Sir." }
                }
                contents.put(content)
                val respParts = JSONArray()
                for (fc in fnCalls) {
                    val fnName = fc.optString("name")
                    val fnArgs = fc.optJSONObject("args") ?: JSONObject()
                    val toolOut = try {
                        Tools.execute(applicationContext, fnName, fnArgs)
                    } catch (e: Exception) {
                        "error: ${e.message}"
                    }
                    respParts.put(
                        JSONObject().put(
                            "functionResponse",
                            JSONObject().put("name", fnName).put("response", JSONObject().put("result", toolOut))
                        )
                    )
                }
                contents.put(JSONObject().put("role", "user").put("parts", respParts))
            } catch (_: Exception) {
                return res.text.take(1200)
            }
        }
        return "Ho gaya Sir."
    }

    private fun handleSharedAudio(uri: Uri, rawMime: String) {
        switchTab(1)
        statusTv.text = "Loading shared voice note..."
        Thread {
            try {
                val rawType = (contentResolver.getType(uri) ?: rawMime).ifBlank { "audio/ogg" }
                val resolvedMime = if (rawType.equals("application/ogg", ignoreCase = true)) "audio/ogg" else rawType
                val ext = when {
                    resolvedMime.contains("mp4") || resolvedMime.contains("m4a") -> "m4a"
                    resolvedMime.contains("mpeg") || resolvedMime.contains("mp3") -> "mp3"
                    resolvedMime.contains("wav") -> "wav"
                    else -> "ogg"
                }
                var displayName = "voice_note.$ext"
                try {
                    contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (c.moveToFirst() && idx >= 0) displayName = c.getString(idx) ?: displayName
                    }
                } catch (_: Exception) {}
                val localFile = File(cacheDir, "shared_audio_${System.currentTimeMillis()}.$ext")
                contentResolver.openInputStream(uri)?.use { inp -> localFile.outputStream().use { out -> inp.copyTo(out) } }
                h.post {
                    addAudioCard(displayName, localFile)
                    val replyView = addTextBubble("nova", "Transcribing shared voice note...")
                    Thread {
                        val b64 = Base64.encodeToString(localFile.readBytes(), Base64.NO_WRAP)
                        val body = JSONObject().put("contents", JSONArray().put(
                            JSONObject().put("role", "user").put("parts", JSONArray()
                                .put(JSONObject().put("text", "Transcribe this WhatsApp/shared voice message and reply helpfully in Urdu/Hinglish."))
                                .put(JSONObject().put("inlineData", JSONObject().put("mimeType", resolvedMime).put("data", b64))))
                        ))
                        val res = AiCloud.postGeminiCompatible(applicationContext, body)
                        val ans = if (res.ok) {
                            val parts = JSONObject(res.text).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                            buildString { if (parts != null) for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text", "") ?: "") }.ifBlank { res.text }
                        } else res.text
                        h.post { replyView.text = ans; statusTv.text = "Audio processed"; chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) } }
                    }.start()
                }
            } catch (e: Throwable) {
                h.post { statusTv.text = "Audio share failed: ${e.message}" }
            }
        }.start()
    }

    private fun addAudioCard(title: String, audioFile: File) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = SunsetUiHelper.glassCard(this@MainActivity, 14, SunsetColors.CORAL_BG, SunsetColors.CORAL)
        }
        val playBtn = Button(this).apply {
            text = "▶ Play"; setTextColor(Color.WHITE); isAllCaps = false; minimumHeight = dp(48)
            background = SunsetUiHelper.gradientPill(this@MainActivity, 12)
        }
        playBtn.setOnClickListener {
            val cur = activeAudioPlayer
            if (cur != null && cur.isPlaying) {
                try { cur.stop(); cur.release() } catch (_: Exception) {}
                activeAudioPlayer = null; playBtn.text = "▶ Play"; return@setOnClickListener
            }
            try {
                activeAudioPlayer?.release()
                activeAudioPlayer = MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    setDataSource(audioFile.absolutePath)
                    setOnCompletionListener { playBtn.text = "▶ Play"; try { release() } catch (_: Exception) {}; activeAudioPlayer = null }
                    prepare(); start()
                }
                playBtn.text = "⏹ Stop"
            } catch (e: Exception) { statusTv.text = "Audio error: ${e.message}" }
        }
        card.addView(playBtn, lp(-2, dp(48)))
        card.addView(TextView(this).apply {
            text = "🎙 $title (${maxOf(1L, audioFile.length() / 1024)} KB)"
            setTextColor(SunsetColors.TEXT_PRIMARY); textSize = 13f; setPadding(dp(10), 0, 0, 0)
        }, lp(0, -2, 1f))
        chatList.addView(card, lp(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(4) })
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ==================== LEGACY SETTINGS PANEL & OVERLAY CONTROLS ====================
    private fun settingsDialog() {
        fun flip(k: String, def: Boolean) { prefs.edit().putBoolean(k, !prefs.getBoolean(k, def)).apply() }
        val accent = Themes.current(this).accent
        val sections = listOf(
            SSection("NOVA CONTROL", listOf(
                SItem("bolt", "Always Listen Mode", { "Continuously listen to owner's voice (even when screen is off)" }, null, { startMode() }),
                SItem("close", "Off NOVA", { "Stop background voice session" }, null, { stopLive(); statusTv.text = "Stopped" }),
                SItem("vol_up", "Volume Boost", { "0-200% voice boost" }, null, { volumeDialog() })
            )),
            SSection("NOVA MODULES & TOOLS", FeatureUi.items(this, statusTv, h) { settingsDialog() }),
            SSection("SECURITY & SYSTEM", listOf(
                SItem("lock", "Screen Lock PIN / Password", { if (Unlocker.hasPin(this)) "PIN / Password saved ✅" else "No PIN / Password set" }, null, { pinDialog() }),
                SItem("moon", "Azan Alerts", { "Scheduled Namaz reminders" }, { prefs.getBoolean("azan", true) }, {
                    val v = !prefs.getBoolean("azan", true); prefs.edit().putBoolean("azan", v).apply()
                    if (v) Prayer.scheduleNext(this) else Prayer.cancelAll(this)
                }),
                SItem("bolt", "Auto-skip video ads", { "Skip player ad button" }, { prefs.getBoolean("adskip", true) }, { flip("adskip", true) }),
                SItem("mic", "Auto start on launch", { "Start listening automatically" }, { prefs.getBoolean("auto", false) }, { flip("auto", false) }),
                SItem("camera", "Send Gallery Photo to Live AI", { "Analyze image in Live session" }, null, { pickPhoto() }),
                SItem("folder", "All Files Storage Permission", { "Required for direct NOVA-FILES access" }, null, { storagePerm() }),
                SItem("tune", "System Setup", { "API key, Accessibility & Termux" }, null, { startActivity(Intent(this, SetupActivity::class.java)) })
            ))
        )
        SettingsPanel.show(this, accent, sections)
    }

    private fun toggleBubble() {
        val opts = arrayOf(
            "Floating Button: ${if (prefs.getBoolean("bubble", true)) "ON" else "OFF"}",
            "Companion Overlay Pet: ${if (prefs.getBoolean("robot", true)) "ON" else "OFF"}"
        )
        AlertDialog.Builder(this)
            .setTitle("Overlay Avatars")
            .setItems(opts) { _, which ->
                if (which == 0) {
                    val v = !prefs.getBoolean("bubble", true)
                    prefs.edit().putBoolean("bubble", v).apply()
                } else {
                    val v = !prefs.getBoolean("robot", true)
                    RobotPet.setEnabled(this, v)
                }
                if (!Settings.canDrawOverlays(this)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
                statusTv.text = "Overlay updated (restart NOVA Live to apply)"
            }
            .setNegativeButton("Close", null).show()
    }

    private fun volumeDialog() {
        val bar = SeekBar(this).apply {
            max = 200; progress = prefs.getInt("vol", 100)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) { applyVol(p); prefs.edit().putInt("vol", p).apply() }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        AlertDialog.Builder(this).setTitle("NOVA Volume (100+ = extra boost)")
            .setView(LinearLayout(this).apply { setPadding(dp(20), dp(16), dp(20), dp(8)); addView(bar, lp(-1, -2)) })
            .setPositiveButton("OK", null).show()
    }

    private fun pinDialog() {
        val et = EditText(this).apply {
            hint = if (Unlocker.hasPin(this@MainActivity)) "PIN / Password saved (empty to remove)" else "Device PIN or Password"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this).setTitle("Screen Lock PIN / Password")
            .setView(LinearLayout(this).apply { setPadding(dp(20), dp(10), dp(20), 0); addView(et, lp(-1, -2)) })
            .setPositiveButton("Save") { _, _ -> Unlocker.savePin(this, et.text.toString().trim()); statusTv.text = "PIN / Password updated" }
            .setNegativeButton("Cancel", null).show()
    }

    private fun storagePerm() {
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else statusTv.text = "Storage permission granted"
    }

    private fun applyVol(p: Int) {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val f = if (p <= 100) p / 100f else 1f
        for (st in intArrayOf(android.media.AudioManager.STREAM_VOICE_CALL, android.media.AudioManager.STREAM_MUSIC)) {
            try { am.setStreamVolume(st, Math.round(am.getStreamMaxVolume(st) * f), 0) } catch (_: Exception) {}
        }
        Vol.boost = if (p > 100) p / 100f else 1f
    }

    // ==================== WALLPAPER / CAMERA / FILE PICKERS ====================
    private fun pickCustomBgPhoto() {
        try {
            val intent = if (Build.VERSION.SDK_INT >= 33) {
                Intent(MediaStore.ACTION_PICK_IMAGES)
            } else {
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            }
            startActivityForResult(intent, REQ_BG_PHOTO)
        } catch (_: Throwable) {
            try {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), REQ_BG_PHOTO)
            } catch (_: Throwable) {
                statusTv.text = "Gallery could not be opened"
            }
        }
    }

    private fun pickCustomBgVideo() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "video/*"
            }
            startActivityForResult(intent, REQ_BG_VIDEO)
        } catch (_: Throwable) {
            try {
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("video/*"), REQ_BG_VIDEO)
            } catch (_: Throwable) {
                statusTv.text = "Video picker could not be opened"
            }
        }
    }

    private fun pickWallpaper() {
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), REQ_WALL) }
        catch (_: Exception) { statusTv.text = "Gallery not opened" }
    }

    private fun setLiveWallpaper() {
        try {
            startActivity(Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, android.content.ComponentName(this, NovaWallpaperService::class.java)))
        } catch (_: Exception) {
            try { startActivity(Intent(android.app.WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) } catch (_: Exception) {}
        }
    }

    private fun setStaticWallpaper(flag: Int) {
        statusTv.text = "Applying wallpaper..."
        try {
            val dm = resources.displayMetrics; val w = dm.widthPixels; val hh = dm.heightPixels
            val v = CharacterView(this).apply { wallpaperMode = true; setTheme(Themes.current(this@MainActivity)); applyPrefs(); forceNoClock = true }
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(hh, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, hh)
            val bmp = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
            Thread { val msg = WallpaperWidgets.applySystemWallpaper(applicationContext, bmp, flag == 3, flag == 2); h.post { statusTv.text = msg } }.start()
        } catch (e: Throwable) { statusTv.text = "Wallpaper error: ${e.message}" }
    }

    private fun camFile() = File(cacheDir, "cam.jpg")
    private fun takePhoto() {
        if (!active) { statusTv.text = "Start NOVA Mic first for Camera Vision"; return }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAM_PERM); return }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fp", camFile())
            startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION), REQ_CAM)
        } catch (e: Exception) { statusTv.text = "Camera error: ${e.message}" }
    }
    private fun pickPhoto() {
        if (!active) { statusTv.text = "Start NOVA Mic first"; return }
        try { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_PICK) } catch (_: Exception) {}
    }

    @Deprecated("simple")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK) return
        if (req == REQ_FILE) { val u = data?.data ?: return; SunsetDialogs.handlePickedFile(this, u, fileMode, h) { statusTv.text = it }; return }
        if (req == REQ_BG_PHOTO) {
            val u = data?.data ?: return
            statusTv.text = "Applying background photo..."
            Thread {
                val ok = LiquidStyleStudio.saveCustomBackgroundPhoto(applicationContext, u)
                runOnUiThread {
                    if (ok) {
                        refreshAllUi()
                        statusTv.text = "Background photo updated"
                    } else {
                        statusTv.text = "Failed to load selected photo"
                    }
                }
            }.start()
            return
        }
        if (req == REQ_BG_VIDEO) {
            val u = data?.data ?: return
            statusTv.text = "Saving background video..."
            Thread {
                val ok = VideoWallHelper.saveVideoFromUri(applicationContext, u)
                runOnUiThread {
                    if (ok) {
                        VideoWallHelper.setSystemVideoEnabled(applicationContext, true)
                        refreshAllUi()
                        statusTv.text = "Video live wallpaper ready (${VideoWallHelper.fileSizeLabel(this)})"
                        Toast.makeText(this, "Video saved! App + Live Wallpaper dono ke liye active.", Toast.LENGTH_LONG).show()
                    } else {
                        statusTv.text = "Failed to save video (max 160 MB)"
                    }
                }
            }.start()
            return
        }
        if (req == REQ_WALL) {
            val u = data?.data ?: return
            Thread {
                val t = Themes.addCustom(applicationContext, u)
                runOnUiThread { if (t != null) { Themes.set(this, t.id); statusTv.text = "Wallpaper added: ${t.name}" } }
            }.start(); return
        }
        val uri: Uri? = if (req == REQ_CAM) Uri.fromFile(camFile()) else data?.data
        if (uri != null) Thread {
            val jpg = Media.jpegFromUri(this, uri)
            runOnUiThread { statusTv.text = if (jpg != null) { LiveService.sendPhoto(jpg); "Photo sent to Live AI" } else "Failed to read photo" }
        }.start()
    }

    // ==================== LIFECYCLE / LIVE SESSION ====================
    private fun askStartupPerms() {
        val need = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.READ_MEDIA_AUDIO)
            if (checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.READ_MEDIA_VIDEO)
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.POST_NOTIFICATIONS)
        } else if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        if (need.isNotEmpty() && !prefs.getBoolean("asked_media", false)) { prefs.edit().putBoolean("asked_media", true).apply(); requestPermissions(need.toTypedArray(), REQ_MEDIA) }
    }

    override fun onResume() {
        super.onResume()
        WallBus.addFeedListener(feedListener)
        active = LiveService.isRunning()
        if (active) statusTv.text = LiveService.lastStatus
        LiveService.onStatus = { statusTv.text = it }
        LiveService.onSpeaking = { orbView.speaking = it }
        LiveService.onEnd = { active = false; orbView.speaking = false; paint() }
        refreshMute(); paint(); updateCards(true)
        syncVideoBackground()
        Thread { try { AntiTheftManager.checkNow(applicationContext) } catch (_: Throwable) {} }.start()
        val sigNow = computeUiSig()
        if (sigNow != lastUiSig) refreshAllUi()
        try { Weather.refresh(this) { if (!isDestroyed && !isFinishing) updateCards(true) } } catch (_: Throwable) {}
        tickRun?.let { h.removeCallbacks(it) }
        tickRun = object : Runnable {
            override fun run() {
                tickN++; updateCards()
                if (computeUiSig() != lastUiSig) refreshAllUi()
                if (tickN % 900 == 0) Weather.refresh(this@MainActivity) { updateCards(true) }
                h.postDelayed(this, 1000)
            }
        }
        h.post(tickRun!!)
        if (!active && !autoTried && prefs.getBoolean("auto", false) &&
            Keys.hasAnyAi(this) && SetupActivity.accessibilityOn(this) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) { autoTried = true; start() }
    }

    override fun onPause() {
        WallBus.removeFeedListener(feedListener)
        tickRun?.let { h.removeCallbacks(it) }
        LiveService.onStatus = null; LiveService.onSpeaking = null; LiveService.onEnd = null
        try { bgVideoPlayer?.pause() } catch (_: Throwable) {}
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) try { ClipStore.readNow(this)?.let { ClipStore.add(this, it) } } catch (_: Exception) {}
    }

    private fun refreshMute() {
        val acc = SunsetColors.accent(this)
        muteNovaPill.text = if (Vol.speakerMuted) "Voice OFF" else "Voice ON"
        muteNovaPill.setTextColor(if (Vol.speakerMuted) SunsetColors.CORAL else SunsetColors.TEXT_PRIMARY)
        muteNovaIcon.icon = if (Vol.speakerMuted) "vol_off" else "vol_up"
        muteNovaIcon.tint = if (Vol.speakerMuted) SunsetColors.CORAL else acc

        muteMicPill.text = if (Vol.micMuted) "Mic MUTED" else "Mic ON"
        muteMicPill.setTextColor(if (Vol.micMuted) SunsetColors.CORAL else SunsetColors.TEXT_PRIMARY)
        muteMicIcon.icon = if (Vol.micMuted) "mic_off" else "mic"
        muteMicIcon.tint = if (Vol.micMuted) SunsetColors.CORAL else acc

        val heyOn = WakeService.isHeyNovaEnabled(this)
        heyNovaPillLabel.text = if (heyOn) "Hey NOVA ON" else "Hey NOVA"
        heyNovaPill.background = if (heyOn) SunsetUiHelper.gradientPill(this, 24) else SunsetUiHelper.outlinePill(this, 24)
        heyNovaPillIcon.tint = if (heyOn) Color.WHITE else acc
    }

    private fun paint() {
        orbView.active = active
        navBar.micActive = active
    }

    private fun toggle() { if (active) { stopLive(); statusTv.text = "Stopped" } else start() }

    private fun start() {
        if (!Net.online(this)) { statusTv.text = "No internet connection"; return }
        if (!Keys.hasAnyAi(this)) {
            statusTv.text = "Add Gemini ya OpenAI API key in Setup first"
            startActivity(Intent(this, SetupActivity::class.java)); return
        }
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (need.isNotEmpty()) { requestPermissions(need.toTypedArray(), 1); return }
        if (!SetupActivity.accessibilityOn(this)) {
            statusTv.text = "Enable NOVA Accessibility in Setup first"
            startActivity(Intent(this, SetupActivity::class.java)); return
        }
        active = true
        statusTv.text = "Connecting..."
        startForegroundService(Intent(this, LiveService::class.java))
        paint()
    }

    private fun startMode() {
        prefs.edit().putBoolean("college", false).apply()
        if (LiveService.isRunning()) { stopLive(); h.postDelayed({ start() }, 700) } else start()
    }

    private fun stopLive() {
        try { LiveService.liveClient?.stop() } catch (_: Exception) {}
        try { LiveService.instance?.stopSelf() } catch (_: Exception) {}
        stopService(Intent(this, LiveService::class.java))
        active = false; orbView.speaking = false; paint()
    }

    override fun onDestroy() {
        releaseBgVideoPlayer()
        try { activeAudioPlayer?.release() } catch (_: Exception) {}
        activeAudioPlayer = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent); setIntent(intent); handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        if (intent == null) return
        val action = intent.action; val mime = intent.type ?: ""
        if (action == Intent.ACTION_SEND && (mime.startsWith("audio/") || mime.equals("application/ogg", ignoreCase = true))) {
            val streamUri: Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            if (streamUri != null) { handleSharedAudio(streamUri, mime); return }
        }
        val req = ChromeBridge.parseIncomingIntent(intent) ?: return
        val prompt = ChromeBridge.buildAssistantPrompt(req)
        switchTab(1)
        if (action == Intent.ACTION_SEND && mime == "text/plain" && prompt.isNotBlank()) {
            sendToTextChat(prompt); statusTv.text = "Shared text sent to Chat"; return
        }
        if (prompt.isNotBlank()) { chatInput.setText(prompt); chatInput.setSelection(prompt.length) }
        chatInput.post {
            chatInput.requestFocus()
            try { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(chatInput, InputMethodManager.SHOW_IMPLICIT) } catch (_: Exception) {}
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        WakeService.syncWithPrefs(this)
        if (code == REQ_MEDIA) return
        if (code == REQ_CAM_PERM) { if (res.firstOrNull() == PackageManager.PERMISSION_GRANTED) takePhoto(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else statusTv.text = "Microphone permission required"
    }
}
