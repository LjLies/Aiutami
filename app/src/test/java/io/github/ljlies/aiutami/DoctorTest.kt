// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.app.Application
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.ljlies.aiutami.medical.CardStore
import io.github.ljlies.aiutami.medical.HealthCard
import io.github.ljlies.aiutami.medical.Scans
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import javax.crypto.spec.SecretKeySpec

/**
 * Typing the doctor's details. Without Compose's test rule, which waits for ever when a dialog has a text
 * field: this looks at what's on the screen by itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class DoctorTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val anna = HealthCard("ROSSI", "ANNA", "RSSNNA80A41F205X", LocalDate.of(1980, 1, 1), "F", "", null)
    private val ugo = HealthCard("VERDI", "UGO", "VRDGUO50A01F205X", LocalDate.of(1950, 1, 1), "M", "", null, doctor = "Bianchi", doctorPhone = "02 1234")
    private val roots = mutableListOf<ViewRootForTest>()
    private val key = CardStore.key

    @Before
    fun setUp() {
        CardStore.key = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        ViewRootForTest.onViewCreatedCallback = { roots += it }
    }

    @After
    fun tearDown() {
        CardStore.key = key
        ViewRootForTest.onViewCreatedCallback = null
    }

    private fun nodes() = roots.filter { it.view.isAttachedToWindow }.flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
    private fun SemanticsNode.says(text: String) = config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
    private fun button(text: String) = nodes().find { it.says(text) && it.config.getOrNull(SemanticsActions.OnClick) != null }
    private fun field(text: String) = nodes().find { it.config.getOrNull(SemanticsProperties.EditableText)?.text == text }

    private fun <T : Any> wait(what: String, find: () -> T?): T {
        repeat(300) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32))
            find()?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("Never: $what")
    }
    private fun tap(text: String) = wait(text) { button(text) }.config[SemanticsActions.OnClick].action!!()

    /** Of the second card, to tell it from the first */
    @Test
    fun turnedWhileTyping() {
        CardStore(app).save(listOf(anna, ugo))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { ViewModelProvider(it)[Scans::class.java].wanted.value = true }
            tap("Change the doctor")
            wait("the dialog") { field("Bianchi") }.config[SemanticsActions.SetText].action!!(AnnotatedString("Neri "))
            wait("typed") { field("Neri ") }
            scenario.recreate()
            wait("still there") { field("Neri ") }
            // While locked it isn't shown, but it isn't lost
            scenario.onActivity { ViewModelProvider(it)[Scans::class.java].unlocked = null }
            wait("hidden") { if (field("Neri ") == null) true else null }
            tap("Unlock")
            wait("back") { field("Neri ") }
            tap("Save")
            wait("saved") { if (CardStore(app).load() == listOf(anna, ugo.copy(doctor = "Neri"))) true else null }
        }
    }
}
