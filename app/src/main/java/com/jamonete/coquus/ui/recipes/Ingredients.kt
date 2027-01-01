package com.jamonete.coquus.ui.recipes

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.jamonete.coquus.R
import com.jamonete.coquus.core.IngredientLine
import com.jamonete.coquus.core.Progress
import com.jamonete.coquus.core.formatQuantity
import com.jamonete.coquus.core.nextFactor
import com.jamonete.coquus.core.people
import com.jamonete.coquus.core.scaleLine

/** Los ingredientes para la cantidad elegida, que se marcan según se van echando. */
@Composable
fun IngredientLines(
    lines: List<IngredientLine>,
    progress: Progress,
    onToggle: (id: String) -> Unit,
    style: TextStyle = MaterialTheme.typography.bodyLarge
) {
    val locale = LocalConfiguration.current.locales[0]
    val scaled = lines.map { scaleLine(it, progress.factor, locale) }
    val times = formatQuantity(progress.factor, locale)
    Column {
        lines.forEachIndexed { index, line ->
            // El nombre de cada grupo, delante del primero
            if (line.section != null && line.section != lines.getOrNull(index - 1)?.section) {
                Text(
                    line.section,
                    Modifier.padding(start = 12.dp, top = if (index == 0) 4.dp else 16.dp, bottom = 4.dp),
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.titleSmall
                )
            }
            val (text, multiply) = scaled[index]
            Line(text, times.takeIf { multiply }, line.id in progress.done, { onToggle(line.id) }, style)
        }
        if (scaled.any { it.multiply }) Hint(stringResource(R.string.multiply_hint, times), Modifier.padding(12.dp))
    }
}

/** [times]: por cuánto hay que multiplicarla, si no se ha podido recalcular. */
@Composable
private fun Line(text: String, times: String?, done: Boolean, onToggle: () -> Unit, style: TextStyle) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(done, role = Role.Checkbox, onValueChange = { onToggle() })
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(done, onCheckedChange = null)
        Text(
            text,
            Modifier.weight(1f),
            style = style,
            color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (done) TextDecoration.LineThrough else null
        )
        times?.let {
            val description = stringResource(R.string.multiplied_by, it)
            Text(
                stringResource(R.string.times, it),
                Modifier.semantics { contentDescription = description },
                style = style,
                color = MaterialTheme.colorScheme.secondary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Para cuántos se cocina. Si la receta no lo dice, por cuánto se multiplican las cantidades. [onStep] pide
 * más o menos, y no un número: con dos pulsaciones seguidas, el que se ve aún no es el último.
 */
@Composable
fun ServingsStepper(servings: Int?, factor: Double, onStep: (up: Boolean) -> Unit, modifier: Modifier = Modifier) {
    val known = people(servings, factor) != null
    Surface(modifier, CircleShape, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepperButton(
                R.drawable.ic_minus,
                stringResource(if (known) R.string.fewer_servings else R.string.less_amount),
                enabled = nextFactor(servings, factor, up = false) != null,
                onClick = { onStep(false) }
            )
            Text(
                amountText(servings, factor),
                Modifier.weight(1f, fill = false).widthIn(min = 56.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center
            )
            StepperButton(
                R.drawable.ic_plus,
                stringResource(if (known) R.string.more_servings else R.string.more_amount),
                enabled = nextFactor(servings, factor, up = true) != null,
                onClick = { onStep(true) }
            )
        }
    }
}

@Composable
private fun StepperButton(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, enabled = enabled) { Icon(painterResource(icon), label) }

/** «8 raciones» o, si no se sabe para cuántas es la receta, «× 2». */
@Composable
fun amountText(servings: Int?, factor: Double): String = people(servings, factor)?.let { pluralStringResource(R.plurals.servings, it, it) }
    ?: stringResource(R.string.times, formatQuantity(factor, LocalConfiguration.current.locales[0]))

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
