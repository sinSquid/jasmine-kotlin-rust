package app.jasmine.nativeclient

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun JasmineDialogPanel(
    modifier: Modifier = Modifier,
    frosted: Boolean = false,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    if (frosted) {
        JasmineGlass(modifier, shape, dialog = true, content = content)
    } else {
        Surface(modifier = modifier, shape = shape, content = content)
    }
}

@Composable
internal fun JasmineDialogTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
internal fun JasmineDialog(
    title: String,
    onDismissRequest: () -> Unit,
    scrollable: Boolean = false,
    frosted: Boolean = false,
    toast: JasmineToastState? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            JasmineDialogPanel(
                Modifier.widthIn(max = 480.dp).fillMaxWidth(0.93f).heightIn(max = maxHeight * 0.88f),
                frosted = frosted,
            ) {
                if (toast != null) JasmineToastHost(toast, abovePanel = true)
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    JasmineDialogTitle(title)
                    if (content != null) {
                        val body = Modifier.weight(1f, fill = false).fillMaxWidth()
                        Column(
                            if (scrollable) body.verticalScroll(rememberScrollState()) else body,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium) { content() }
                        }
                    }
                    if (actions != null) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                            content = actions,
                        )
                    }
                }
            }
        }
    }
}
