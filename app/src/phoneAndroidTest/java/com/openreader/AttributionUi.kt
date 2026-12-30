package com.openreader

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

class AttributionUi {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun narrowResult() {
        if (InstrumentationRegistry.getArguments().getString("phase") != "badge") return
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        androidx.compose.foundation.layout.Box(Modifier.width(212.dp)) {
                            AttributedResult("Перевод · Sample · 訳文")
                        }
                    }
                }
            }
            val image = ui.onNodeWithTag("googleBadge").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val result = ui.onNodeWithTag("translationResult").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            check(image.width / image.height in 10.5f..11.5f)
            check(image.bottom <= result.top && result.top - image.bottom < 25f)
        }
    }
}
