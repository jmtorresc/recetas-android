package com.jamonete.coquus.ui.recipes

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.R
import com.jamonete.coquus.core.Progress
import com.jamonete.coquus.core.RecipeDetail
import com.jamonete.coquus.core.RecipeSummary
import com.jamonete.coquus.core.Step
import com.jamonete.coquus.core.StepTimer
import com.jamonete.coquus.core.times
import com.jamonete.coquus.ui.common.FitText
import com.jamonete.coquus.ui.common.FullMessage
import com.jamonete.coquus.ui.common.WindowWidth
import kotlinx.coroutines.launch

/**
 * El modo cocina: un paso cada vez, en grande y, si no se dice otra cosa en los ajustes, sin que se apague la pantalla. [step] es por cuál se
 * empieza, desde 1; 0, por el primero sin hacer. [onShow] abre otra receta por el paso de su temporizador, y
 * [onFinish] es haber llegado al final.
 */
@Composable
fun CookScreen(
    graph: AppGraph,
    id: String,
    step: Int,
    onShow: (StepTimer) -> Unit,
    onFinish: (RecipeSummary) -> Unit,
    onClose: () -> Unit
) {
    val viewModel = viewModel { RecipeViewModel(graph.recipes, graph.sync, graph.kitchen, graph.uploads, id) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val timers by graph.kitchen.timers.collectAsStateWithLifecycle(emptyList())
    val keepScreenOn by graph.settings.keepScreenOn.collectAsStateWithLifecycle(true)
    val recipe = state.recipe
    val detail = recipe?.detail
    if (detail != null && detail.steps.isNotEmpty()) {
        val actions = graph.kitchen.run {
            CookActions(viewModel::update, ::start, ::extend, ::stop, ::resume, onShow, { onFinish(recipe.summary) }, onClose)
        }
        return CookContent(recipe.summary, detail, state.progress, timers, step, actions, keepScreenOn)
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        CookHeader(recipe?.summary?.title.orEmpty(), onClose)
        val fill = Modifier.fillMaxSize()
        if (detail != null) {
            FullMessage(R.drawable.ic_cook, stringResource(R.string.no_steps), fill)
        } else {
            MissingRecipe(state, { viewModel.retry() }, fill)
        }
    }
}

class CookActions(
    val update: ((Progress) -> Progress) -> Unit,
    val start: (StepTimer) -> Unit,
    val extend: (StepTimer) -> Unit,
    val stop: (StepTimer) -> Unit,
    val notify: () -> Unit,
    val show: (StepTimer) -> Unit,
    val finish: () -> Unit,
    val close: () -> Unit
)

/**
 * En una tableta los ingredientes están siempre a la vista: a un lado, o arriba si está de pie y es estrecha
 * (cualquiera que no llegue a [WindowWidth.Expanded]), donde a un lado no caben sin partir cada línea. En un móvil salen en una hoja.
 * Se avanza deslizando, con los botones o con las flechas del teclado, y el paso que se deja atrás queda
 * hecho.
 */
@Composable
fun CookContent(
    recipe: RecipeSummary,
    detail: RecipeDetail,
    progress: Progress,
    timers: List<StepTimer>,
    first: Int,
    actions: CookActions,
    keepScreenOn: Boolean = true
) {
    val steps = detail.steps
    val pager = rememberPagerState(
        // Si están todos hechos, desde el principio
        if (first > 0) (first - 1).coerceAtMost(steps.lastIndex) else steps.indexOfFirst { it.id !in progress.done }.coerceAtLeast(0)
    ) { steps.size }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }

    val finishStep by rememberUpdatedState<(Int) -> Unit> { index ->
        steps.getOrNull(index)?.let { step -> actions.update { it.copy(done = it.done + step.id) } }
    }
    LaunchedEffect(pager) {
        var last = pager.settledPage
        snapshotFlow { pager.settledPage }.collect {
            // Ir a un temporizador salta varios, y esos no están hechos
            if (it == last + 1) finishStep(last)
            last = it
        }
    }

    fun go(delta: Int) {
        // Desde el destino y no desde el actual: con dos pulsaciones seguidas se avanzan dos pasos
        val next = pager.targetPage + delta
        when {
            next in steps.indices -> scope.launch { pager.animateScrollToPage(next) }

            next == steps.size -> {
                finishStep(steps.lastIndex)
                actions.finish()
            }
        }
    }

    val step = steps[pager.targetPage]
    val times = remember(step, timers) {
        // Los que ya están en marcha no se proponen otra vez
        step.times().filter { seconds -> timers.none { it.stepId == step.id && it.seconds == seconds } }
    }
    val timerActions = TimerActions(
        start = { seconds ->
            val endsAt = System.currentTimeMillis() + seconds * 1000L
            actions.start(StepTimer(recipe.id, recipe.title, step.id, steps.indexOf(step) + 1, seconds, endsAt))
        },
        actions.extend,
        actions.stop,
        show = { timer ->
            if (timer.recipeId != recipe.id) actions.show(timer) else scope.launch { pager.animateScrollToPage(timer.step - 1) }
        },
        actions.notify
    )

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .then(if (keepScreenOn) Modifier.keepScreenOn() else Modifier)
            .focusRequester(focus)
            .onKeyEvent {
                val delta = when (it.key) {
                    Key.DirectionRight, Key.PageDown -> 1
                    Key.DirectionLeft, Key.PageUp -> -1
                    else -> return@onKeyEvent false
                }
                // Con la flecha no se sale sin querer al llegar al último
                if (it.type == KeyEventType.KeyDown && pager.targetPage + delta in steps.indices) go(delta)
                true
            }
            .focusable()
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        val width = maxWidth
        val beside = width >= WindowWidth.Expanded && detail.ingredients.isNotEmpty()
        val above = !beside && width >= WindowWidth.Medium && maxHeight >= TALL && detail.ingredients.isNotEmpty()
        val half = maxHeight * .5f
        val inSheet = !beside && !above && detail.ingredients.isNotEmpty()
        val ingredients: @Composable (TextStyle) -> Unit = { style ->
            // Con otras raciones que las escritas, que se vea que las cantidades son otras
            if (progress.factor != 1.0) Hint(amountText(recipe.servings, progress.factor), Modifier.padding(horizontal = 12.dp))
            IngredientLines(detail.ingredients, progress, { id -> actions.update { it.toggle(id) } }, style)
        }
        Column {
            CookHeader(recipe.title, actions.close) {
                if (inSheet) IngredientsButton { ingredients(MaterialTheme.typography.bodyLarge) }
            }
            StepProgress(steps.size, pager.targetPage)
            if (above) {
                IngredientsPanel(Modifier.fillMaxWidth().heightIn(max = half).padding(end = 16.dp), bottom = 0.dp) {
                    ingredients(MaterialTheme.typography.bodyLarge)
                }
            }
            Row(Modifier.weight(1f)) {
                if (beside) {
                    val style = MaterialTheme.typography.bodyLarge
                    val large = width >= WindowWidth.Large
                    IngredientsPanel(Modifier.width((width * .32f).coerceIn(220.dp, 380.dp))) {
                        ingredients(if (large) style.copy(fontSize = 20.sp, lineHeight = 28.sp) else style)
                    }
                }
                Column(Modifier.weight(1f)) {
                    HorizontalPager(pager, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                        StepPage(steps[it], it + 1, steps.size, width)
                    }
                    TimerBar(timers, recipe.id, times, timerActions)
                    StepButtons(pager.targetPage, steps.size, tall = width >= WindowWidth.Medium, ::go)
                }
            }
        }
    }
}

@Composable
private fun CookHeader(title: String, onClose: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClose) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close_cook)) }
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        action()
        Spacer(Modifier.width(8.dp))
    }
}

/** Por dónde se va. TalkBack ya lo dice en cada paso. */
@Composable
private fun StepProgress(total: Int, current: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(total) {
            val color = MaterialTheme.colorScheme.primary
            Box(Modifier.weight(1f).height(5.dp).background(if (it <= current) color else color.copy(alpha = .2f), CircleShape))
        }
    }
}

@Composable
private fun StepPage(step: Step, number: Int, total: Int, width: Dp) {
    val size = when {
        width < WindowWidth.Medium -> 26.sp
        width < WindowWidth.Large -> 32.sp
        else -> 42.sp
    } * if (step.text.length > LONG_STEP) .75f else 1f
    BoxWithConstraints {
        val height = maxHeight
        // Centrado si cabe y, si no, se desplaza
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = height)
                .padding(horizontal = if (width < WindowWidth.Medium) 24.dp else 48.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(Modifier.widthIn(max = 880.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    stringResource(R.string.step_of, number, total),
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(step.text, fontSize = size, lineHeight = size * 1.4f)
            }
        }
    }
}

@Composable
private fun StepButtons(current: Int, total: Int, tall: Boolean, go: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val size = Modifier.weight(1f).heightIn(min = if (tall) 72.dp else 56.dp)
        FilledTonalButton({ go(-1) }, size, enabled = current > 0) {
            ButtonLabel(R.drawable.ic_previous, stringResource(R.string.previous), iconFirst = true)
        }
        Button({ go(1) }, size) {
            val last = current == total - 1
            ButtonLabel(if (last) R.drawable.ic_check else R.drawable.ic_next, stringResource(if (last) R.string.finish else R.string.next))
        }
    }
}

@Composable
private fun RowScope.ButtonLabel(@DrawableRes icon: Int, text: String, iconFirst: Boolean = false) {
    if (iconFirst) Icon(painterResource(icon), null, Modifier.size(24.dp))
    Box(Modifier.weight(1f, fill = false).padding(horizontal = 8.dp)) { FitText(text) }
    if (!iconFirst) Icon(painterResource(icon), null, Modifier.size(24.dp))
}

@Composable
private fun IngredientsPanel(modifier: Modifier, bottom: Dp = 16.dp, content: @Composable () -> Unit) {
    Surface(
        modifier.padding(start = 16.dp, top = 16.dp, bottom = bottom),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 20.dp)) {
            Text(
                stringResource(R.string.ingredients),
                Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IngredientsButton(content: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    FilledTonalButton({ open = true }) {
        Icon(painterResource(R.drawable.ic_checklist), null, Modifier.size(18.dp))
        Text(stringResource(R.string.ingredients), Modifier.padding(start = 8.dp))
    }
    if (open) {
        ModalBottomSheet({ open = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 32.dp)) { content() }
        }
    }
}

/** Con menos alto que este, los ingredientes no caben encima del paso. */
private val TALL = 700.dp

/** Con más letras que estas, un paso va en letra algo más pequeña. */
private const val LONG_STEP = 220
