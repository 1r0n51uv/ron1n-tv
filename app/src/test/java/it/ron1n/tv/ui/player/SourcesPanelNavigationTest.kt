package it.ron1n.tv.ui.player

import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.semantics.SemanticsProperties
import it.ron1n.tv.core.streams.PlayRequest
import it.ron1n.tv.core.streams.Source
import it.ron1n.tv.core.streams.StreamFactsParser
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Il pannello fonti col telecomando: il fuoco entra da solo sulla prima fonte, Giù/Su scorrono le fonti,
 * Su porta ai filtri, Destra/Sinistra tra i filtri, OK sceglie. È il caso che sulla TV restava bloccato.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "w960dp-h540dp-xhdpi")
class SourcesPanelNavigationTest {
    @get:Rule val rule = createComposeRule()

    private fun source(origin: String, label: String) =
        Source("https://example.invalid/$label.mp4", origin, label, "$label · descrizione", StreamFactsParser.parse("$label 1080p ita"))

    private val ui = PlayUi(
        finding = false,
        sources = listOf(source("IPTV", "Uno"), source("IPTV", "Due"), source("IlCorsaroViola", "Tre")),
        current = -1,
    )
    private val target = PlayTarget(PlayRequest(type = "movie", id = "tt0", name = "Prova", year = 2026), title = "Prova", subtitle = null, chooseSource = true)

    @Test
    fun il_fuoco_entra_e_si_muove_nel_pannello() {
        var picked = -1
        rule.setContent { SourcesScreen(target, ui, positionMs = 0, onPick = { picked = it }) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        // Fuoco sulla prima fonte, senza toccare niente.
        assertFocusedContains("Uno")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        assertFocusedContains("Due")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        assertFocusedContains("Tre")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionUp); pressKey(Key.DirectionUp) }
        rule.waitForIdle()
        assertFocusedContains("Tutto")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        assertFocusedContains("IPTV")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        assertFocusedContains("IlCorsaroViola")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.DirectionLeft) }
        rule.waitForIdle()
        assertFocusedContains("Tutto")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        assertFocusedContains("Due")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(1, picked)
    }

    /** Come nel player: un contenitore che si prende il fuoco dopo il pannello (era il blocco sulla TV). */
    @Test
    fun il_fuoco_rientra_se_il_player_lo_ruba() {
        var picked = -1
        rule.setContent {
            val root = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
            androidx.compose.foundation.layout.Box(
                androidx.compose.ui.Modifier.focusRequester(root).focusable(),
            ) { SourcesScreen(target, ui, positionMs = 0, onPick = { picked = it }) }
            androidx.compose.runtime.LaunchedEffect(Unit) { root.requestFocus() }
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        assertFocusedContains("Uno")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()
        assertFocusedContains("Due")
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitForIdle()
        assertEquals(1, picked)
    }

    private fun assertFocusedContains(text: String) {
        val matcher = androidx.compose.ui.test.hasText(text, substring = true) and
            (androidx.compose.ui.test.isFocused() or androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isFocused()))
        val found = rule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes()
        if (found.isEmpty()) {
            val focused = rule.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
            throw AssertionError("atteso a fuoco: $text; a fuoco: ${focused.map { it.boundsInRoot }}")
        }
    }
}
