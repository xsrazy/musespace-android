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

import android.app.Application
import android.webkit.WebView

/**
 * Every account session runs in its own process (":acc_01" .. ":acc_1000").
 * A WebView profile (cookies, local storage, cache) lives in a per-process
 * data directory, so before any WebView exists in a session process we
 * point that process at the directory named after its slot. The main
 * process (the dashboard) keeps the default directory and never builds
 * a WebView at all.
 */
class MuseApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // The Settings theme choice (Terang/Gelap/Ikuti perangkat)
        // drives AppCompatDelegate for the whole app.
        try {
            SettingsPrefs.ensureBlueLightMigration(this)
            SettingsPrefs.applyStoredTheme(this)
        } catch (_: Throwable) {
            // Theme repair must never block app open.
        }
        val process = currentProcessName()
        if (process == packageName) {
            // Build 87, proses utama saja: sembuhkan pin lama
            // ber-bukti, satu siklus antrean sesudah install/
            // update, dan dispatch pending (termasuk pending
            // offline) saat app dibuka. Slot 995-1000 ikut
            // karena MAX_ACCOUNTS=1000 satu angka dengan
            // manifest, jadi suffix WebView mereka terpasang
            // di cabang proses slot di bawah, bukan jatuh ke
            // profil default bersama.
            try {
                Thread {
                    try {
                        RefreshCoordinator.recover(this)
                    } catch (_: Throwable) {
                        // Recovery tidak boleh crash app.
                    }
                }.start()
            } catch (_: Throwable) {
                // Best effort.
            }
        }
        if (process != packageName) {
            // Process names look like "tech.musespace.app:acc_03"
            // (or ":acc_101" and up for dynamically added slots).
            // Only a real slot id may name a WebView profile, so a
            // stray process can never share or hijack a profile.
            val suffix = process.substringAfterLast(':', "")
            if (AccountRegistry.slotById(suffix) != null) {
                WebView.setDataDirectorySuffix(suffix)
            }
        }
    }

    private fun currentProcessName(): String {
        // Application.getProcessName() exists since API 28, our minSdk.
        return Application.getProcessName() ?: packageName
    }
}
