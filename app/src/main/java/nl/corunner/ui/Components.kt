package nl.corunner.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.ButtonColors
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text

/** Scrollende lijst die met de kroon meebeweegt; basis van alle menu's. */
@Composable
fun ListScreen(first: Int = 1, content: ScalingLazyListScope.() -> Unit) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = first)
    ScreenScaffold(listState) { padding ->
        ScalingLazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = padding, content = content)
    }
}

fun ScalingLazyListScope.header(text: String) = item { ListHeader { Text(text) } }

@Composable
fun WideButton(
    label: String,
    secondary: String? = null,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    onClick: () -> Unit,
) = Button(
    onClick = onClick,
    modifier = Modifier.fillMaxWidth(),
    secondaryLabel = secondary?.let { { Text(it) } },
    colors = colors,
    label = { Text(label) },
)

@Composable
fun Toggle(label: String, checked: Boolean, secondary: String? = null, onChange: (Boolean) -> Unit) = SwitchButton(
    checked = checked,
    onCheckedChange = onChange,
    modifier = Modifier.fillMaxWidth(),
    secondaryLabel = secondary?.let { { Text(it) } },
    label = { Text(label) },
)

@Composable
fun CenteredLabel(text: String) = Text(text, Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
