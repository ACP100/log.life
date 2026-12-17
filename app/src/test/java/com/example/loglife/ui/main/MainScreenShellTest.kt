package com.example.loglife.ui.main

import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.SemanticsMatcher
import com.example.loglife.navigation.Destination
import com.example.loglife.navigation.EventsDestination
import com.example.loglife.navigation.HomeDestination
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainScreenShellTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val hasZoomActions = SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)

    private fun render(current: Destination, onZoom: (Boolean) -> Boolean = { false }) {
        composeTestRule.setContent {
            MainScreenShell(currentDestination = current, onZoom = onZoom, content = { Text("Content") })
        }
    }

    @Test
    fun `no bar, just the content`() {
        render(HomeDestination)

        composeTestRule.onNodeWithText("Content").assertExists()
        composeTestRule.onNodeWithText("History").assertDoesNotExist()
    }

    @Test
    fun `screen readers get zoom out and in as actions`() {
        val zooms = mutableListOf<Boolean>()
        render(HomeDestination, onZoom = { zooms += it; true })

        val actions = composeTestRule.onNode(hasZoomActions).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        composeTestRule.runOnIdle {
            actions.first { it.label == "Zoom out in time" }.action()
            actions.first { it.label == "Zoom in in time" }.action()
        }

        assertThat(zooms).containsExactly(true, false).inOrder()
    }

    @Test
    fun `deeper screens don't zoom`() {
        render(EventsDestination)

        composeTestRule.onNode(hasZoomActions).assertDoesNotExist()
    }
}
