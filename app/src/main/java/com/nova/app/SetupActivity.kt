package com.nova.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.app.AlarmManager
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.widget.*

class SetupActivity : Activity() {
    companion object {
        fun accessibilityOn(ctx: Context): Boolean {
            val en = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return en.contains("${ctx.packageName}/${NovaAccessibilityService::class.java.name}")
        }
    }

    private lateinit var box: LinearLayout
    private var agentKeysInfo: TextView? = null
    private var termuxStatusTv: TextView? = null
    private val rows = mutableListOf<Triple<TextView, () -> Boolean, String>>()

    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()
    private fun granted(p: String) = try { checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED } catch (_: Throwable) { false }
    private fun filesOk(): Boolean {
        val media = if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.READ_MEDIA_IMAGES) else granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        val all = Build.VERSION.SDK_INT < 30 || try { Environment.isExternalStorageManager() } catch (_: Throwable) { false }
        return media && all
    }
    private fun alarmOk() = Build.VERSION.SDK_INT < 31 || try { getSystemService(AlarmManager::class.java).canScheduleExactAlarms() } catch (_: Throwable) { false }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val sv = ScrollView(this); sv.background = SunsetUiHelper.pageBg()
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(24), dp(16), dp(32)) }
        sv.addView(box); setContentView(sv)
        val prefs = getSharedPreferences("nova", MODE_PRIVATE)

        head("1) API Keys (Gemini + OpenAI) & Operator Name")
        val key = edit("Gemini API key (optional if OpenAI set)", password = true)
        key.hint = if (Keys.activeShared(this).isEmpty()) "Gemini API key (AIza...)" else "Gemini saved - enter new key to replace"
        val oaiKey = edit("OpenAI API key (sk-..., optional if Gemini set)", password = true)
        oaiKey.hint = if (OpenAiRest.hasKey(this)) "OpenAI saved (${OpenAiRest.model(this)}) - enter to replace" else "OpenAI API key (sk-...)"
        val name = edit("Operator Name (ISHAQ)"); name.setText(Personas.userName(this))
        val infoTv = TextView(this).apply { setTextColor(SunsetColors.TEXT_SECONDARY); textSize = 12.5f }
        agentKeysInfo = infoTv
        fun updateAgentKeySummary() = refreshAgentKeySummary()
        updateAgentKeySummary()
        btn("💾 Save Keys & Name") {
            val e = prefs.edit().putString("u", name.text.toString().trim())
            e.apply()
            val k = key.text.toString().trim()
            val ok = oaiKey.text.toString().trim()
            if (k.isNotEmpty()) Keys.savePrimary(this, k)
            if (ok.isNotEmpty()) {
                if (Keys.isGeminiKey(ok) && !Keys.isOpenAiKey(ok)) Keys.savePrimary(this, ok)
                else OpenAiRest.saveKey(this, ok)
            }
            Backup.saveProfile(this)
            updateAgentKeySummary()
            key.hint = if (Keys.activeShared(this).isEmpty()) "Gemini API key (AIza...)" else "Gemini saved - enter new key to replace"
            oaiKey.hint = if (OpenAiRest.hasKey(this)) "OpenAI saved (${OpenAiRest.model(this)}) - enter to replace" else "OpenAI API key (sk-...)"
            Toast.makeText(this, "Saved! Jo bhi key add ki wo sab agents aur voice mein lag gayi.", Toast.LENGTH_LONG).show()
            key.setText(""); oaiKey.setText("")
        }
        box.addView(infoTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(2) })
        btn("🤖 OpenAI Model & AI Priority (Gemini + OpenAI)") {
            showAiConfigDialog { updateAgentKeySummary() }
        }
        btn("🔑 17 Agent API Keys Add Karein (Har Agent Ki Apni Key)") {
            startActivity(Intent(this, AgentKeysActivity::class.java))
        }

        btn("🌐 Internet / Gemini & OpenAI server test") {
            Thread {
                val msg = buildString {
                    try {
                        val r = Net.client().newCall(okhttp3.Request.Builder().url("https://generativelanguage.googleapis.com/").build()).execute()
                        val code = r.code; r.close()
                        append("✅ Google Gemini server: HTTP $code\n")
                    } catch (e: Exception) {
                        append("❌ Gemini: ${Net.friendly(this@SetupActivity, e.message ?: "error")}\n")
                    }
                    try {
                        val r = Net.client().newCall(okhttp3.Request.Builder().url(OpenAiRest.MODELS_URL).build()).execute()
                        val code = r.code; r.close()
                        append("✅ OpenAI server: HTTP $code (${OpenAiRest.model(this@SetupActivity)})")
                    } catch (e: Exception) {
                        append("❌ OpenAI: ${Net.friendly(this@SetupActivity, e.message ?: "error")}")
                    }
                }
                runOnUiThread { AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show() }
            }.start()
        }
        val ev = edit("Gemini Model (optional, khali chhodo)"); ev.setText(prefs.getString("model", "") ?: "")
        btn("Model save") { prefs.edit().putString("model", ev.text.toString().trim()).apply(); Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show() }

        head("2) Permissions (Termux optional hai)")
        row("Mic, Notifications, Contacts, Call & Auto-Answer",
            { granted(Manifest.permission.RECORD_AUDIO) && granted(Manifest.permission.READ_CONTACTS) && granted(Manifest.permission.CALL_PHONE) &&
                granted(Manifest.permission.READ_PHONE_STATE) && granted(Manifest.permission.ANSWER_PHONE_CALLS) && granted(Manifest.permission.READ_CALENDAR) &&
                (Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)) }, "Allow karo") {
            requestPermissions(arrayOf(
                Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS,
                Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_CALENDAR
            ), 2)
        }
        row("WhatsApp Incoming Call Auto-Answer (Notification Access)", { CallAssistant.isNotificationListenerEnabled(this) }, "Notification Access kholo") {
            try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (_: Exception) {}
            Toast.makeText(this, "NOVA WhatsApp Call Listener ON karein", Toast.LENGTH_LONG).show()
        }
        row("Files / Gallery access (photo, video, Download folder bhejne ke liye)", { filesOk() }, "Allow karo") {
            val need = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
                else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            requestPermissions(need, 3)
            if (Build.VERSION.SDK_INT >= 30 && !filesOk()) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
            }
        }
        row("Exact alarm (reminder theek waqt par)", { alarmOk() }, "Allow karo") {
            if (Build.VERSION.SDK_INT >= 31) {
                try { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
            }
        }
        val tTv = TextView(this).apply {
            setTextColor(SunsetColors.TEXT_PRIMARY)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, dp(10), 0, 2)
        }
        box.addView(tTv)
        termuxStatusTv = tTv
        btn("Allow Termux (Optional)") {
            TermuxBridge.setSkipped(this, false)
            if (!TermuxBridge.installed(this)) {
                TermuxBridge.setSkipped(this, true)
                refresh()
                Toast.makeText(this, "Termux install nahi hai — auto-skipped! NOVA bina Termux ke chalega.", Toast.LENGTH_LONG).show()
            } else {
                try {
                    requestPermissions(arrayOf(TermuxBridge.PERM_RUN_COMMAND), 4)
                } catch (_: Throwable) {
                    TermuxBridge.setSkipped(this, true)
                    refresh()
                    Toast.makeText(this, "Termux permission skip kar di — NOVA normal baat karega.", Toast.LENGTH_LONG).show()
                }
            }
        }
        btn("Skip Termux (Bina Termux Baat Karein)") {
            TermuxBridge.setSkipped(this, true)
            refresh()
            Toast.makeText(this, "Termux skip kar diya — ab NOVA bina Termux ke baat aur kaam karega.", Toast.LENGTH_LONG).show()
        }
        row("Accessibility (screen touch, click, type)", { accessibilityOn(this) }, "Accessibility kholo") {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
            Toast.makeText(this, "Installed apps > NOVA Control > ON", Toast.LENGTH_LONG).show()
        }
        row("Display over other apps (YouTube/apps kholne ke liye)", { Settings.canDrawOverlays(this) }, "Overlay ON karo") {
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
        }
        row("Battery unrestricted (background mein chalne ke liye)",
            { try { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) } catch (_: Throwable) { false } }, "Allow karo") {
            try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
        }

        text(if (Backup.usable()) "✅ Backup folder /sdcard/NOVA chalu hai - reinstall par bhi memory wapas aayegi" else "❌ Files access dein warna reinstall par memory ud jayegi (upar 'Files / Gallery access')")
        head("3) Description, dost ke numbers, yaaddaasht, reminders")
        btn("📒 Profile / Description / Memory") { startActivity(Intent(this, ProfileActivity::class.java)) }
        head("💾 Backup / Export / Import")
        text("Yaaddaasht (pasand, dost, notes), description, reminders aur settings ek file mein. Naye app mein Import karo to NOVA ko sab wapas yaad aa jayega. API key file mein nahi jati.")
        btn("📤 Backup banao (file save karo)") { exportBackup() }
        btn("📥 Import (backup file se wapas lao)") { importBackup() }
        head("4) Termux ek baar setup (Optional — Skip kar sakte hain)")
        text("Sirf tab zaroori hai jab aap Termux commands chalana chahein (warna Skip karein — NOVA voice aur sab features bina Termux ke chalte hain):\nmkdir -p ~/.termux && echo \"allow-external-apps=true\" >> ~/.termux/termux.properties\nphir Termux band karke dobara kholo, aur upar Termux permission Allow karo.")
        head("5) Agar Accessibility grey/band ho")
        text("Android 13+ par sideload app ke liye: App info kholo > upar 3 dots > \"Allow restricted settings\", phir Accessibility mein NOVA Control ON karo.")
        btn("App info kholo") { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
    }

    private fun exportBackup() {
        val name = "NOVA-backup-" + java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date()) + ".json"
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), 701)
    }
    private fun importBackup() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 702)
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data ?: return
        if (res != RESULT_OK) return
        try {
            if (req == 701) {
                contentResolver.openOutputStream(uri)?.use { it.write(Backup.export(this).toByteArray()) }
                Toast.makeText(this, "✅ Backup save ho gaya", Toast.LENGTH_LONG).show()
            } else if (req == 702) {
                val t = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                Toast.makeText(this, "✅ " + Backup.importFrom(this, t), Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) { Toast.makeText(this, "❌ " + (e.message ?: "error"), Toast.LENGTH_LONG).show() }
    }

    override fun onResume() { super.onResume(); refresh() }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(c, p, r)
        if (c == 4) {
            val ok = r.firstOrNull() == PackageManager.PERMISSION_GRANTED
            TermuxBridge.setSkipped(this, !ok)
        }
        refresh()
    }

    private fun showAiConfigDialog(onDone: () -> Unit) {
        val boxDlg = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
        }
        val models = arrayOf("gpt-4o-mini (Default Fast)", "gpt-4o", "gpt-4.1-mini", "gpt-4.1", "o4-mini (Reasoning)")
        val modelIds = OpenAiRest.AVAILABLE_MODELS.toTypedArray()
        val curModelIdx = modelIds.indexOf(OpenAiRest.model(this)).coerceAtLeast(0)
        val modelSpin = Spinner(this).apply {
            adapter = ArrayAdapter(this@SetupActivity, android.R.layout.simple_spinner_dropdown_item, models)
            setSelection(curModelIdx)
        }
        val provs = arrayOf("auto", "openai", "gemini")
        val provSpin = Spinner(this).apply {
            adapter = ArrayAdapter(this@SetupActivity, android.R.layout.simple_spinner_dropdown_item, arrayOf("Auto (Gemini + OpenAI)", "OpenAI First", "Gemini First"))
            setSelection(provs.indexOf(Keys.aiProviderPref(this@SetupActivity)).coerceAtLeast(0))
        }
        boxDlg.addView(TextView(this).apply { text = "OpenAI Model"; textSize = 12f; typeface = android.graphics.Typeface.DEFAULT_BOLD })
        boxDlg.addView(modelSpin)
        boxDlg.addView(TextView(this).apply { text = "AI Priority (when both keys saved)"; textSize = 12f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setPadding(0, dp(10), 0, 0) })
        boxDlg.addView(provSpin)

        AlertDialog.Builder(this)
            .setTitle("OpenAI & AI Priority")
            .setView(boxDlg)
            .setPositiveButton("Save") { _, _ ->
                OpenAiRest.setModel(this, modelIds[modelSpin.selectedItemPosition])
                Keys.setAiProviderPref(this, provs[provSpin.selectedItemPosition])
                onDone()
                Toast.makeText(this, "AI Settings saved", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Clear Keys") { _, _ ->
                Keys.savePrimary(this, "")
                Keys.saveSecond(this, "")
                OpenAiRest.saveKey(this, "")
                OpenAiRest.saveSecondKey(this, "")
                onDone()
                Toast.makeText(this, "Gemini & OpenAI keys cleared", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshAgentKeySummary() {
        val custom = Keys.customAgentCount(this)
        val auto = NovaAgents.ALL.size - custom
        val gemOk = Keys.hasGeminiKey(this)
        val oaiOk = Keys.hasOpenAiKey(this)
        val pref = Keys.aiProviderPref(this)
        val gemStatus = if (gemOk) "✅" else "Optional"
        val oaiStatus = if (oaiOk) "✅ ${OpenAiRest.model(this)}" else "Optional"
        agentKeysInfo?.text = "Gemini: $gemStatus • OpenAI: $oaiStatus • Priority: $pref\n17 Agents: $custom Own Key • $auto Auto (Dono mein se koi bhi key chalegi)"
    }

    private fun refresh() {
        rows.forEach { (tv, ok, label) -> tv.text = (if (ok()) "✅ " else "❌ ") + label }
        termuxStatusTv?.text = when {
            TermuxBridge.hasPermission(this) -> "✅ Termux permission Granted (Optional)"
            TermuxBridge.isSkipped(this) -> "⏭ Termux Skipped (Optional — NOVA bina Termux ke baat karega)"
            !TermuxBridge.installed(this) -> "⏭ Termux Optional (Installed nahi — bina Termux chalega)"
            else -> "⏭ Termux permission Optional (Allow ya Skip karein)"
        }
        refreshAgentKeySummary()
    }

    private fun head(t: String) = box.addView(TextView(this).apply { text = t; textSize = 17f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(SunsetColors.CORAL); setPadding(0, dp(20), 0, dp(6)) })
    private fun text(t: String) = box.addView(TextView(this).apply { text = t; setTextColor(SunsetColors.TEXT_SECONDARY) })
    private fun btn(t: String, a: () -> Unit) = box.addView(Button(this).apply {
        text = t; setTextColor(Color.WHITE); isAllCaps = false; minimumHeight = dp(48)
        background = SunsetUiHelper.gradientPill(this@SetupActivity, 22)
        setOnClickListener { a() }
    }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(6); bottomMargin = dp(6) })
    private fun edit(h: String, password: Boolean = false): EditText {
        val e = EditText(this).apply {
            hint = h; setHintTextColor(SunsetColors.TEXT_MUTED); setTextColor(SunsetColors.TEXT_PRIMARY); setSingleLine()
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = SunsetUiHelper.glassCard(this@SetupActivity, 12)
            if (password) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(e, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(6) }); return e
    }
    private fun row(label: String, ok: () -> Boolean, btnText: String, action: () -> Unit) {
        val tv = TextView(this).apply { setTextColor(SunsetColors.TEXT_PRIMARY); typeface = android.graphics.Typeface.DEFAULT_BOLD; setPadding(0, dp(10), 0, 2) }
        box.addView(tv); rows.add(Triple(tv, ok, label)); btn(btnText, action)
    }
}
