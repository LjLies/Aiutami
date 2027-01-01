// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import io.github.ljlies.aiutami.medical.CardScanner
import io.github.ljlies.aiutami.medical.Scans
import io.github.ljlies.aiutami.ui.AiutamiTheme
import io.github.ljlies.aiutami.ui.AppRoot

class MainActivity : AppCompatActivity() {
    private val model: AppViewModel by viewModels()
    private val scans: Scans by viewModels()
    private lateinit var scanner: CardScanner

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        scanner = CardScanner(this, scans)
        setContent { AiutamiTheme { AppRoot(model, scans) } }
        open(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    /** Once only, and not again if the screen is turned */
    private fun open(intent: Intent) {
        if (scanner.open(intent)) setIntent(Intent.makeMainActivity(componentName))
    }

    override fun onResume() {
        super.onResume()
        scanner.resume()
    }

    override fun onPause() {
        scanner.pause()
        super.onPause()
    }

    /** Out of sight, the health cards lock again, but not if the phone is only being turned */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) scans.unlocked = null
    }

    override fun onDestroy() {
        super.onDestroy()
        scanner.close()
    }
}
