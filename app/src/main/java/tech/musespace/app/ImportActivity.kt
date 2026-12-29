/*
 * MuseSpace
 * Copyright 2026 Rahmatul Usra (Xsrazy)
 *
 * Created by Rahmatul Usra.
 *
 * Website: https://xsrazy.com
 * GitHub:  https://github.com/xsrazy
 * Email:   email@xsrazy.com
 *
 * Licensed under the Apache License, Version 2.0.
 */
package tech.musespace.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject
import java.io.File

/**
 * The merge import page (v1.5.17). The Settings screen reads
 * the picked backup file and hands its contents over in a
 * cache temp file (a backup with photos can be larger than an
 * intent extra allows); this page parses the ordinary backup
 * format (the same one BackupJson writes: an accounts array
 * of slot / name / meta entries plus the optional v2 photos
 * map) and asks how to import it:
 *
 *  - Merge (the default): accounts from the file are added,
 *    accounts already on the phone (matched by name, ignoring
 *    case) are skipped and never overwritten; new accounts
 *    take the first free slots and carry no session, so they
 *    sign in again like any fresh account.
 *  - Replace all: the pre-v1.5.17 behaviour, the whole list
 *    is wiped and swapped for the file's contents, sessions
 *    included in the wipe.
 *
 * After a merge the page shows the outcome (added / skipped)
 * before closing, so the result is visible, not a guess.
 */
class ImportActivity : AppCompatActivity() {

    private lateinit var palette: Palette
    private var scale = 1f
    private val s: Strings get() = Strings.of(this)
    private var root: JSONObject? = null
    private var merge = true
    private var didImport = false
    private lateinit var contentBox: LinearLayout
    private lateinit var actionButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        palette = Palette.of(this)
        // Dark status bar icons in light mode (v1.5.26), same
        // rule as the dashboard: the import page background is
        // light, so the time and system icons stay readable.
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = !palette.night
        scale = SettingsPrefs.textScale(this)
        val scaffold = PageUi.scaffold(this, palette, s.importTitle) {
            finish()
        }
        contentBox = scaffold.content
        actionButton = TextView(this).apply {
            textSize = 15.5f * scale
            typeface = Fonts.extraBold(this@ImportActivity)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = Ui.rounded(palette.accent, 16f, this@ImportActivity)
            setPadding(dp(20), dp(15), dp(20), dp(15))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(dp(20), 0, dp(20), dp(18)) }
            onTap { onAction() }
        }
        scaffold.root.addView(actionButton)
        setContentView(scaffold.root)

        val path = intent.getStringExtra(EXTRA_PATH)
        val parsed = path?.let {
            try {
                val candidate = JSONObject(File(it).readText())
                // A backup always carries the accounts array;
                // anything else is not an importable file. An
                // "accounts" that is not an array at all (a
                // string, an object, a number) is rejected here
                // too (v1.5.26): the old check only failed on a
                // missing or empty array, so a file with a
                // non-array accounts value opened the import
                // page with 0 accounts instead of failing.
                if (candidate.has("accounts") &&
                    candidate.optJSONArray("accounts") != null
                ) {
                    candidate
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
        if (parsed == null || parsed.optJSONArray("accounts")?.length() == 0) {
            Toast.makeText(this, s.toastImportFailed, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        root = parsed
        buildChoice()
    }

    override fun finish() {
        if (didImport) setResult(Activity.RESULT_OK, Intent())
        super.finish()
        overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right)
    }

    private fun fileNames(): List<String> {
        val accounts = root?.optJSONArray("accounts") ?: return emptyList()
        return (0 until accounts.length()).map { i ->
            accounts.optJSONObject(i)?.optString("name", s.accountFallback)
                ?: s.accountFallback
        }
    }

    /** The choice layout: file summary, the two option rows
     *  in one card, and the live result preview under it. */
    private fun buildChoice() {
        val names = fileNames()
        contentBox.removeAllViews()
        actionButton.text = s.importButtonLabel
        contentBox.addView(TextView(this).apply {
            text = s.importSummary(names.size)
            textSize = 14.5f * scale
            typeface = Fonts.regular(this@ImportActivity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.6f)
            setPadding(dp(4), dp(2), dp(4), dp(16))
            with(PageUi) { natural() }
        })
        val card = PageUi.card(this, palette).apply {
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        card.addView(
            optionRow(
                title = s.mergeOptionTitle,
                desc = s.mergeOptionDesc,
                selected = merge,
            ) { if (!merge) { merge = true; buildChoice() } },
        )
        card.addView(PageUi.divider(this, palette))
        card.addView(
            optionRow(
                title = s.replaceOptionTitle,
                desc = s.replaceOptionDesc,
                selected = !merge,
            ) { if (merge) { merge = false; buildChoice() } },
        )
        contentBox.addView(card)
        contentBox.addView(TextView(this).apply {
            text = previewText()
            textSize = 13.5f * scale
            typeface = Fonts.semiBold(this@ImportActivity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.55f)
            setPadding(dp(4), dp(6), 0, 0)
            with(PageUi) { natural() }
        })
    }

    private fun optionRow(
        title: String,
        desc: String,
        selected: Boolean,
        onPick: () -> Unit,
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(15), 0, dp(15))
            onTap { onPick() }
        }
        val radio = View(this).apply {
            background = if (selected) {
                Ui.ring(palette.accent, 7, this@ImportActivity)
            } else {
                Ui.ring(palette.ringGray, 2, this@ImportActivity)
            }
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
                .apply { setMargins(0, dp(1), 0, 0) }
        }
        row.addView(radio)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f,
            )
        }
        texts.addView(TextView(this).apply {
            text = title
            textSize = 15.5f * scale
            typeface = Fonts.bold(this@ImportActivity)
            setTextColor(palette.text)
            with(PageUi) { natural() }
        })
        texts.addView(TextView(this).apply {
            text = desc
            textSize = 13.5f * scale
            typeface = Fonts.regular(this@ImportActivity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.55f)
            setPadding(0, dp(4), 0, 0)
            with(PageUi) { natural() }
        })
        row.addView(texts)
        return row
    }

    private fun norm(name: String): String = name.trim().lowercase()

    /** How a merge would land: names already on the phone (or
     *  repeated inside the file itself) are the skipped ones. */
    private fun mergeCounts(): Pair<Int, Int> {
        val seen = AccountStore.load(this)
            .map { norm(it.second) }
            .toHashSet()
        var added = 0
        var skipped = 0
        fileNames().forEach { name ->
            if (norm(name) in seen) {
                skipped++
            } else {
                seen.add(norm(name))
                added++
            }
        }
        return added to skipped
    }

    private fun previewText(): String {
        val total = fileNames().size
        return if (merge) {
            val (added, skipped) = mergeCounts()
            s.mergePreview(added, skipped)
        } else {
            s.replacePreview(total, AccountStore.load(this).size)
        }
    }

    private fun onAction() {
        if (didImport) {
            finish()
            return
        }
        if (merge) runMerge() else runReplace()
    }

    /** Writes one imported account's meta and dashboard photo
     *  (the photo is looked up by the FILE's slot id and lands
     *  on the slot the account actually got). */
    private fun applyEntry(slotId: String, entry: JSONObject, photos: JSONObject?) {
        val metaJson = entry.optJSONObject("meta")
        if (metaJson != null) {
            // Build 60: this page only writes meta onto a slot
            // the file just created (merge) or recreated after
            // wiping its session (replace), so confirmation
            // proof from the file must not land with it.
            // Build 87: file tidak memasang pin/vonis/bukti.
            // Token/reset file boleh mendarat tapi tanpa waktu
            // baca server HP ini (strip sampai antrean membaca).
            val meta = AccountMeta.fromJson(metaJson).copy(
                photoAsset = null,
                state = "auto",
                sessionConfirmed = false,
                sessionEnded = false,
                sessionEndedAt = 0L,
                sessionVerifiedAt = 0L,
                usageConfirmed = false,
                usageReadAt = 0L,
                lastCheckAt = 0L,
                tokensLeft = null, tokensLeftRaw = null,
                weeklyReset = null, usage = null,
                usageUsedPct = null, usageLeftPct = null,
                planName = null,
            )
            AccountMetaStore.put(this, slotId, meta)
        }
        val fileSlot = entry.optString("slot", "")
        val encoded = photos?.optString(fileSlot, "") ?: ""
        if (encoded.isNotEmpty()) {
            try {
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                val target = AccountPhotos.file(this, slotId)
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
            } catch (_: Exception) {
                // A broken photo entry leaves the slot
                // photoless, like a v1 import.
            }
        }
    }

    private fun validateImport(replace: Boolean): Boolean {
        val accounts = root?.optJSONArray("accounts") ?: return false
        if (accounts.length() == 0) return false
        val photos = root?.optJSONObject("photos")
        if (root?.has("photos") == true && photos == null) return false
        val names = HashSet<String>()
        var fresh = 0
        val existing = AccountStore.load(this).map { norm(it.second) }.toSet()
        for (i in 0 until accounts.length()) {
            val entry = accounts.optJSONObject(i) ?: return false
            val name = entry.optString("name", "").trim()
            if (name.isBlank()) return false
            if (entry.has("meta") && entry.optJSONObject("meta") == null) return false
            val encoded = photos?.optString(entry.optString("slot", ""), "") ?: ""
            if (encoded.isNotEmpty()) {
                try { Base64.decode(encoded, Base64.DEFAULT) }
                catch (_: Exception) { return false }
            }
            if (norm(name) !in names) {
                names.add(norm(name))
                if (replace || norm(name) !in existing) fresh++
            }
        }
        val capacity = if (replace) {
            AccountRegistry.MAX_ACCOUNTS
        } else {
            AccountRegistry.MAX_ACCOUNTS - AccountStore.load(this).size
        }
        return fresh <= capacity
    }

    private fun runMerge() {
        if (!validateImport(replace = false)) {
            Toast.makeText(this, s.toastImportFailed, Toast.LENGTH_LONG).show()
            return
        }
        val snapshot = ImportSnapshot.capture(this)
        val accounts = root?.optJSONArray("accounts") ?: return
        val photos = root?.optJSONObject("photos")
        val importSlots = ArrayList<String>()
        var added = 0
        var skipped = 0
        var failed = 0
        // Build 87: mutasi di dalam importTransaction (snapshot
        // tampil diambil sebelum mutasi, generasi naik hanya
        // bila ada yang mendarat, kerja refresh lama batal).
        val landed = RefreshCoordinator.importTransaction(this) {
            val byName = AccountStore.load(this)
                .associateBy { norm(it.second) }.toMutableMap()
            val seen = byName.keys.toHashSet()
            val seenInFile = HashSet<String>()
            for (i in 0 until accounts.length()) {
                val entry = accounts.optJSONObject(i) ?: continue
                val name = entry.optString("name", s.accountFallback)
                if (!seenInFile.add(norm(name))) {
                    failed++
                    continue
                }
                if (norm(name) in seen) {
                    byName[norm(name)]?.first?.let { slotId ->
                        importSlots.add(slotId)
                        // Build 98: import mengalahkan data
                        // perangkat, bukti lama direset
                        // Unknown (ldjx7), refresh membaca
                        // ulang beneran sesudahnya.
                        AccountMetaStore.update(this, slotId) {
                            it.copy(state = "auto",
                                sessionEnded = false,
                                sessionEndedAt = 0L,
                                sessionVerifiedAt = 0L,
                                sessionConfirmed = false,
                                usageConfirmed = false,
                                usageReadAt = 0L,
                                lastCheckAt = 0L,
                                tokensLeft = null,
                                tokensLeftRaw = null,
                                weeklyReset = null,
                                usage = null,
                                usageUsedPct = null,
                                usageLeftPct = null,
                                planName = null)
                        }
                    }
                    skipped++
                    continue
                }
                val slotId = AccountStore.add(this, name)
                if (slotId == null) {
                    failed++
                    continue
                }
                seen.add(norm(name))
                byName[norm(name)] = slotId to name
                importSlots.add(slotId)
                applyEntry(slotId, entry, photos)
                added++
            }
            if (added + skipped == 0) {
                snapshot.restore(this)
                false
            } else {
                true
            }
        }
        if (!landed) {
            Toast.makeText(this, s.toastImportFailed, Toast.LENGTH_LONG).show()
            return
        }
        UnreadScheduler.scheduleAll(this)
        didImport = true
        // Parsial tetap refresh yang mendarat; gagal tercatat
        // terpisah di hitungan, tidak membatalkan yang berhasil.
        RefreshCoordinator.requestRefresh(
            this, RefreshLogic.Trigger.IMPORT,
            targetSlots = importSlots.distinct(),
            importSucceeded = failed == 0,
        )
        contentBox.removeAllViews()
        contentBox.addView(TextView(this).apply {
            text = s.mergeDone(added, skipped)
            textSize = 17f * scale
            typeface = Fonts.extraBold(this@ImportActivity)
            setTextColor(palette.text)
            setLineSpacing(0f, 1.45f)
            setPadding(dp(4), dp(6), 0, 0)
            with(PageUi) { natural() }
        })
        contentBox.addView(TextView(this).apply {
            text = s.mergePreview(added, skipped)
            textSize = 14f * scale
            typeface = Fonts.regular(this@ImportActivity)
            setTextColor(palette.textSecondary)
            setLineSpacing(0f, 1.55f)
            setPadding(dp(4), dp(8), 0, 0)
            with(PageUi) { natural() }
        })
        actionButton.text = s.doneLabel
    }

    private fun runReplace() {
        if (!validateImport(replace = true)) {
            Toast.makeText(this, s.toastImportFailed, Toast.LENGTH_LONG).show()
            return
        }
        val snapshot = ImportSnapshot.capture(this)
        val accounts = root?.optJSONArray("accounts") ?: return
        val photos = root?.optJSONObject("photos")
        var imported = 0
        val importSlots = ArrayList<String>()
        val landed = RefreshCoordinator.importTransaction(this) {
            AccountStore.load(this).forEach { (slotId, _) ->
                AccountStore.remove(this, slotId)
                AccountMetaStore.remove(this, slotId)
            }
            AccountMetaStore.clearAll(this)
            UnreadStore.clearAll(this)
            UsageDiagStore.clearAll(this)
            UnreadScheduler.cancelAll(this)
            val seenInFile = HashSet<String>()
            for (i in 0 until accounts.length()) {
                val entry = accounts.optJSONObject(i) ?: continue
                val name = entry.optString("name", s.accountFallback)
                if (!seenInFile.add(norm(name))) continue
                val slot = entry.optString("slot", "")
                val slotId: String? = when {
                    slot.isNotEmpty() &&
                        AccountStore.addAtSlot(this, slot, name) -> slot
                    else -> AccountStore.add(this, name)
                }
                if (slotId != null) {
                    importSlots.add(slotId)
                    applyEntry(slotId, entry, photos)
                    imported++
                }
            }
            if (imported == 0) {
                snapshot.restore(this)
                false
            } else {
                true
            }
        }
        if (!landed) {
            Toast.makeText(this, s.toastImportFailed, Toast.LENGTH_LONG).show()
            return
        }
        UnreadScheduler.scheduleAll(this)
        didImport = true
        RefreshCoordinator.requestRefresh(
            this, RefreshLogic.Trigger.IMPORT,
            targetSlots = importSlots.distinct(),
            importSucceeded = imported == accounts.length(),
        )
        Toast.makeText(this, s.toastImportDone(imported), Toast.LENGTH_LONG).show()
        finish()
    }

    private fun dp(value: Int): Int = Ui.dp(this, value)

    companion object {
        const val EXTRA_PATH = "path"
    }
}
