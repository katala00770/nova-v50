package com.nova.app

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.FileProvider
import java.io.File

/**
 * Autonomous WhatsApp Screen Scanner & Navigator:
 * - Scans the live Accessibility tree itself (resource IDs, text, contentDescription, bounds)
 *   so the user NEVER has to tell NOVA where a button is.
 * - Supports normal Contacts, **Groups**, **Channels** (Updates tab), and **Status** (photo/video/text).
 */
object WhatsAppScanner {
    enum class TargetKind { AUTO, CONTACT, GROUP, CHANNEL }

    fun detectKind(name: String, rawHint: String = ""): TargetKind {
        val h = "$rawHint $name".lowercase()
        return when {
            "channel" in h || "چینل" in h -> TargetKind.CHANNEL
            "group" in h || "گروپ" in h -> TargetKind.GROUP
            else -> TargetKind.AUTO
        }
    }

    fun cleanTargetName(raw: String): String {
        return raw.replace(Regex("(?i)\\b(whatsapp|wa|business|channel|group|chat|ka|ke|ki|mein|me|par|pe|pr|ko)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifEmpty { raw.trim() }
    }

    private fun clickClickableParent(n: AccessibilityNodeInfo?): Boolean {
        var cur: AccessibilityNodeInfo? = n
        while (cur != null) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
        }
        return false
    }

    private fun tapNodeBounds(acc: NovaAccessibilityService, n: AccessibilityNodeInfo): Boolean {
        val r = Rect()
        n.getBoundsInScreen(r)
        if (r.width() <= 0 || r.height() <= 0) return false
        return acc.tap(r.centerX().toFloat(), r.centerY().toFloat())
    }

    private fun findByResourceIds(root: AccessibilityNodeInfo, suffixes: List<String>): AccessibilityNodeInfo? {
        var match: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || match != null) return
            if (n.isVisibleToUser) {
                val id = n.viewIdResourceName?.lowercase().orEmpty()
                if (id.isNotEmpty() && suffixes.any { id.endsWith(it) }) {
                    match = n
                    return
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return match
    }

    private fun findByLabels(
        root: AccessibilityNodeInfo,
        labels: List<String>,
        minTopPx: Int = 0,
        maxBottomPx: Int = Int.MAX_VALUE,
        exactFirst: Boolean = true
    ): AccessibilityNodeInfo? {
        var exactMatch: AccessibilityNodeInfo? = null
        var containsMatch: AccessibilityNodeInfo? = null
        val r = Rect()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || exactMatch != null) return
            if (n.isVisibleToUser) {
                n.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0 && r.top >= minTopPx && r.bottom <= maxBottomPx) {
                    val t = n.text?.toString()?.trim()?.lowercase().orEmpty()
                    val d = n.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                    for (raw in labels) {
                        val l = raw.lowercase()
                        if (exactFirst && (t == l || d == l)) {
                            exactMatch = n
                            return
                        }
                        if (containsMatch == null && ((t.isNotEmpty() && t.length <= 42 && t.contains(l)) || (d.isNotEmpty() && d.length <= 42 && d.contains(l)))) {
                            containsMatch = n
                        }
                    }
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return exactMatch ?: containsMatch
    }

    private fun scrollMainList(acc: NovaAccessibilityService, forward: Boolean = true): Boolean {
        val root = acc.rootInActiveWindow ?: return false
        var listNode: AccessibilityNodeInfo? = null
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || listNode != null) return
            if (n.isVisibleToUser && n.isScrollable) {
                val r = Rect()
                n.getBoundsInScreen(r)
                if (r.height() > acc.resources.displayMetrics.heightPixels * 0.35f) {
                    listNode = n
                    return
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return listNode?.performAction(action) == true
    }

    fun clickTab(acc: NovaAccessibilityService, tabNames: List<String>): Boolean {
        val root = acc.rootInActiveWindow ?: return false
        val h = acc.resources.displayMetrics.heightPixels
        // Scan bottom navigation bar first (modern WhatsApp 2024–2026)
        val bottomHit = findByLabels(root, tabNames, minTopPx = (h * 0.78f).toInt())
        if (bottomHit != null && (clickClickableParent(bottomHit) || tapNodeBounds(acc, bottomHit))) return true
        // Scan top tab bar (older WhatsApp)
        val topHit = findByLabels(root, tabNames, minTopPx = 0, maxBottomPx = (h * 0.25f).toInt())
        if (topHit != null && (clickClickableParent(topHit) || tapNodeBounds(acc, topHit))) return true
        return false
    }

    fun clickSearch(ctx: Context, acc: NovaAccessibilityService): Boolean {
        val root = acc.rootInActiveWindow ?: return false
        val idHit = findByResourceIds(root, listOf("menuitem_search", "search_button", "search_src_text", "search_bar"))
        if (idHit != null && (clickClickableParent(idHit) || tapNodeBounds(acc, idHit))) return true
        val h = ctx.resources.displayMetrics.heightPixels
        val labelHit = findByLabels(root, listOf("Search", "Search…", "Search WhatsApp", "Find channels", "Explore"), maxBottomPx = (h * 0.30f).toInt())
        if (labelHit != null && (clickClickableParent(labelHit) || tapNodeBounds(acc, labelHit))) return true
        // Fallback to top-right search bar icon geometry
        val dm = ctx.resources.displayMetrics
        return acc.tap(dm.widthPixels - 58f * dm.density, 58f * dm.density)
    }

    fun clickSendOrPost(acc: NovaAccessibilityService): Boolean {
        val root = acc.rootInActiveWindow ?: return false
        val h = acc.resources.displayMetrics.heightPixels
        val w = acc.resources.displayMetrics.widthPixels

        // 1) Exact known WhatsApp send resource IDs
        val idHit = findByResourceIds(root, listOf("send", "send_btn", "send_container", "conversation_entry_action_button", "status_send_button", "done"))
        if (idHit != null && (clickClickableParent(idHit) || tapNodeBounds(acc, idHit))) return true

        // 2) Label scan
        val labelHit = findByLabels(root, listOf("Send", "Send voice message", "Post", "Share", "Done", "Update", "Publish"))
        if (labelHit != null && (clickClickableParent(labelHit) || tapNodeBounds(acc, labelHit))) return true

        // 3) Bottom-right floating action button scan (WhatsApp media/status preview send arrow)
        var bestFab: AccessibilityNodeInfo? = null
        var bestScore = -1
        val r = Rect()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            if (n.isVisibleToUser && n.isClickable) {
                n.getBoundsInScreen(r)
                if (r.centerX() > w * 0.72f && r.centerY() > h * 0.55f && r.width() in 36..260 && r.height() in 36..260) {
                    val desc = n.contentDescription?.toString()?.lowercase().orEmpty()
                    val score = r.centerY() + if ("send" in desc || "post" in desc || "next" in desc || "done" in desc) 5000 else 0
                    if (score > bestScore) {
                        bestScore = score
                        bestFab = n
                    }
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        val fab = bestFab ?: return false
        return fab.performAction(AccessibilityNodeInfo.ACTION_CLICK) || tapNodeBounds(acc, fab)
    }

    /**
     * Scans the screen for a matching row (contact, group, or channel), scrolling down once if needed.
     * Avoids clicking Group Info / Contact Info avatars.
     */
    fun clickMatchingRow(acc: NovaAccessibilityService, query: String): Boolean {
        val clean = query.trim()
        if (clean.isEmpty()) return false
        for (attempt in 0..2) {
            if (acc.clickRowByText(clean)) return true
            // Try partial token match for multi-word channel/group names
            val longestToken = clean.split(Regex("\\s+")).maxByOrNull { it.length }.orEmpty()
            if (longestToken.length >= 4 && !longestToken.equals(clean, true)) {
                if (acc.clickRowByText(longestToken)) return true
            }
            if (attempt < 2) {
                if (!scrollMainList(acc, forward = true)) break
                Thread.sleep(600)
            }
        }
        return false
    }

    /**
     * Opens a WhatsApp Contact, Group, or Channel autonomously by scanning tabs & search results.
     */
    fun openTarget(
        ctx: Context,
        acc: NovaAccessibilityService,
        rawName: String,
        kind: TargetKind,
        pkg: String
    ): String {
        val li = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return "FAIL: WhatsApp install nahi hai"
        ctx.startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(1600)

        val clean = cleanTargetName(rawName)
        if (clean.isEmpty()) return "FAIL: Target naam khaali hai"

        // If explicitly a channel, check Updates/Channels tab first!
        if (kind == TargetKind.CHANNEL) {
            clickTab(acc, listOf("Updates", "Channels", "Channel"))
            Thread.sleep(900)
            if (clickMatchingRow(acc, clean)) {
                Thread.sleep(1000)
                if (!acc.looksLikeInfoScreen()) return "OK"
                acc.back()
            }
            clickSearch(ctx, acc)
            Thread.sleep(600)
            acc.typeText(clean)
            Thread.sleep(1300)
            if (clickMatchingRow(acc, clean)) {
                Thread.sleep(1000)
                return "OK"
            }
        }

        // Try Chats tab + Search (works for contacts, groups, AND followed channels in WhatsApp!)
        clickTab(acc, listOf("Chats"))
        Thread.sleep(700)
        if (clickMatchingRow(acc, clean)) {
            Thread.sleep(1000)
            if (!acc.looksLikeInfoScreen()) return "OK"
            acc.back(); Thread.sleep(500)
        }

        clickSearch(ctx, acc)
        Thread.sleep(600)
        acc.typeText(clean)
        Thread.sleep(1400)
        if (clickMatchingRow(acc, clean)) {
            Thread.sleep(1100)
            if (acc.looksLikeInfoScreen()) {
                acc.back(); Thread.sleep(700)
                acc.typeText(clean); Thread.sleep(1000)
                clickMatchingRow(acc, clean); Thread.sleep(1000)
                if (acc.looksLikeInfoScreen()) acc.back()
            }
            return "OK"
        }

        // Final fallback for AUTO kind: maybe it's a Channel under Updates tab!
        if (kind != TargetKind.CHANNEL) {
            acc.back(); Thread.sleep(500)
            clickTab(acc, listOf("Updates", "Channels", "Status"))
            Thread.sleep(900)
            if (clickMatchingRow(acc, clean)) {
                Thread.sleep(1000)
                return "OK"
            }
            clickSearch(ctx, acc)
            Thread.sleep(600)
            acc.typeText(clean)
            Thread.sleep(1200)
            if (clickMatchingRow(acc, clean)) {
                Thread.sleep(1000)
                return "OK"
            }
        }

        return "FAIL: '$clean' WhatsApp Chats, Groups ya Channels mein nahi mila"
    }

    /**
     * Shares a generated voice/audio file into a Contact, Group, or Channel with auto-scanning picker.
     */
    fun sendFileSmart(
        ctx: Context,
        acc: NovaAccessibilityService,
        targetName: String,
        kind: TargetKind,
        file: File,
        mime: String,
        pkg: String,
        jidNum: String = ""
    ): String {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fp", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            if (jidNum.isNotEmpty() && kind != TargetKind.GROUP && kind != TargetKind.CHANNEL) {
                putExtra("jid", "$jidNum@s.whatsapp.net")
            }
            setPackage(pkg)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
        Thread.sleep(2000)

        // Direct chat preview Send check (when jid jumped directly to the chat)
        if (jidNum.isNotEmpty() && kind != TargetKind.GROUP && kind != TargetKind.CHANNEL) {
            if (clickSendOrPost(acc)) {
                Thread.sleep(800)
                if (!acc.voiceReady()) clickSendOrPost(acc)
                return "OK"
            }
        }

        val clean = cleanTargetName(targetName)
        var picked = clickMatchingRow(acc, clean)
        if (!picked) {
            clickSearch(ctx, acc)
            Thread.sleep(600)
            acc.typeText(clean)
            Thread.sleep(1100)
            picked = clickMatchingRow(acc, clean)
        }
        if (!picked) {
            return "FAIL: WhatsApp share list mein '$clean' nahi mila"
        }
        Thread.sleep(900)
        // First click may be Next/FAB arrow on multi-recipient picker, second click sends inside preview
        val sent1 = clickSendOrPost(acc)
        Thread.sleep(1000)
        val sent2 = if (!acc.voiceReady()) clickSendOrPost(acc) else false
        if (!sent1 && !sent2) {
            return "FAIL: '$clean' select ho gaya lekin Send button auto-scan mein nahi daba"
        }
        return "OK"
    }

    /**
     * Posts a WhatsApp Status autonomously (supports photo, video, AND text status!).
     */
    fun postStatusSmart(
        ctx: Context,
        acc: NovaAccessibilityService,
        kind: String,
        query: String,
        textStatus: String,
        pkg: String
    ): String {
        val k = kind.lowercase().trim()
        // ---- CASE A: TEXT STATUS ----
        if (k == "text" || (textStatus.isNotBlank() && query.isBlank() && k != "photo" && k != "video")) {
            val li = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return "FAIL: WhatsApp install nahi hai"
            ctx.startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Thread.sleep(1600)
            clickTab(acc, listOf("Updates", "Status"))
            Thread.sleep(1000)

            val root = acc.rootInActiveWindow
            val composeBtn = root?.let {
                findByResourceIds(it, listOf("fab_text", "text_status", "status_text_fab", "compose_text_status"))
                    ?: findByLabels(it, listOf("Text status", "Type a status", "Compose text status", "New text status", "Pencil"))
            }
            val openedText = if (composeBtn != null) {
                clickClickableParent(composeBtn) || tapNodeBounds(acc, composeBtn)
            } else {
                // Fallback: pencil FAB sits directly above the main camera FAB on the Updates tab
                val dm = ctx.resources.displayMetrics
                acc.tap(dm.widthPixels - 38f * dm.density, dm.heightPixels - 178f * dm.density)
            }
            if (!openedText) return "FAIL: Text status button nahi mila"
            Thread.sleep(900)
            if (!acc.typeText(textStatus)) return "FAIL: Status text box nahi mila"
            Thread.sleep(600)
            if (clickSendOrPost(acc)) {
                Memory.log("action", "WhatsApp text status posted: ${textStatus.take(60)}")
                return "OK: WhatsApp text status laga diya Sir: \"$textStatus\""
            }
            return "FAIL: Status likh diya lekin Send button auto-tap nahi ho paya"
        }

        // ---- CASE B: PHOTO / VIDEO STATUS ----
        val item = Media.find(ctx, if (k == "video") "video" else "photo", query, 1).firstOrNull()
            ?: return "FAIL: Gallery mein $k nahi mila"

        ctx.startActivity(Intent(Intent.ACTION_SEND).apply {
            type = item.mime
            putExtra(Intent.EXTRA_STREAM, item.uri)
            setPackage(pkg)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        Thread.sleep(2200)

        var pickedMyStatus = false
        for (attempt in 0..4) {
            val root = acc.rootInActiveWindow
            val target = root?.let {
                findByLabels(it, listOf("My status", "My Status", "Add to status", "Status"))
            }
            if (target != null && (clickClickableParent(target) || tapNodeBounds(acc, target))) {
                pickedMyStatus = true
                break
            }
            if (attempt == 1) {
                scrollMainList(acc, forward = false)
            } else {
                scrollMainList(acc, forward = true)
            }
            Thread.sleep(650)
        }

        if (!pickedMyStatus) {
            // Fallback: tap the very first status row via Updates tab manually if share sheet failed
            val li = ctx.packageManager.getLaunchIntentForPackage(pkg)
            if (li != null) {
                ctx.startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Thread.sleep(1400)
                clickTab(acc, listOf("Updates", "Status"))
                Thread.sleep(900)
                val addHit = acc.rootInActiveWindow?.let {
                    findByLabels(it, listOf("My status", "Add status", "Camera", "Add to my status"))
                }
                if (addHit != null) {
                    clickClickableParent(addHit) || tapNodeBounds(acc, addHit)
                    pickedMyStatus = true
                }
            }
        }

        if (!pickedMyStatus) {
            return "FAIL: WhatsApp share list scan ki par 'My status' option nahi mila"
        }

        Thread.sleep(1100)
        val step1 = clickSendOrPost(acc)
        Thread.sleep(1300)
        val step2 = clickSendOrPost(acc)
        Memory.log("action", "WhatsApp status posted: ${item.name} (send1=$step1, send2=$step2)")
        return if (step1 || step2) {
            "OK: WhatsApp status laga diya Sir ('${item.name}')"
        } else {
            "WARNING: '${item.name}' status screen par khul gaya lekin Send button confirm nahi hua"
        }
    }

    /** Returns true if the current WhatsApp screen looks like a read-only Channel (no compose box/mic). */
    fun isReadOnlyChannel(acc: NovaAccessibilityService): Boolean {
        val txt = acc.dumpText(1200).lowercase()
        return ("only admins" in txt || "can't send messages" in txt || "follow channel" in txt || "unmute" in txt && "channel" in txt) && !acc.voiceReady()
    }
}
