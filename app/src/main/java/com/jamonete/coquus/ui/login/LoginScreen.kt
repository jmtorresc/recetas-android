package com.jamonete.coquus.ui.login

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.BuildConfig
import com.jamonete.coquus.R
import com.jamonete.coquus.data.ApiException
import com.jamonete.coquus.ui.account.open

/** Bienvenida. [expired]: se llega aquí porque el servidor ha cerrado la sesión. */
@Composable
fun LoginScreen(graph: AppGraph, expired: Boolean) {
    val login = viewModel { LoginViewModel(graph, createSavedStateHandle()) }
    val state by login.state.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { login.finish(it.data) }
    LaunchedEffect(login) {
        login.browser.collect {
            try {
                launcher.launch(it)
            } catch (_: ActivityNotFoundException) {
                login.noBrowser()
            }
        }
    }
    LoginContent(state, expired, onSignIn = login::start)
}

@Composable
fun LoginContent(state: LoginViewModel.State, expired: Boolean, onSignIn: () -> Unit) {
    val working = state == LoginViewModel.State.Working
    val notice = when (state) {
        LoginViewModel.State.Idle -> if (expired) stringResource(R.string.session_expired) else null

        LoginViewModel.State.Working -> stringResource(R.string.sign_in_waiting)

        LoginViewModel.State.NoBrowser -> stringResource(R.string.no_browser)

        is LoginViewModel.State.Failed ->
            stringResource(if (state.error is ApiException.Network) R.string.error_offline_text else R.string.sign_in_failed)
    }
    val failed = state is LoginViewModel.State.Failed || state == LoginViewModel.State.NoBrowser
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
    ) {
        // El icono de la aplicación: su dibujo deja alrededor el margen que recorta el sistema
        Box(Modifier.size(120.dp).clip(CircleShape).background(colorResource(R.color.ic_launcher_background)), Alignment.Center) {
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(180.dp))
        }
        Text(
            stringResource(R.string.welcome_title),
            Modifier.padding(top = 8.dp).widthIn(max = 420.dp),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center
        )
        Text(
            stringResource(R.string.welcome_text),
            Modifier.widthIn(max = 420.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Button(onSignIn, Modifier.padding(top = 8.dp).widthIn(min = 200.dp), enabled = !working) {
            if (working) {
                CircularProgressIndicator(
                    Modifier.size(ButtonDefaults.IconSize),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 2.dp
                )
            } else {
                Text(stringResource(R.string.sign_in))
            }
        }
        // Se pueden leer antes de entrar
        val context = LocalContext.current
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((text, path) in listOf(R.string.terms to "/condiciones", R.string.privacy to "/privacidad")) {
                TextButton({ context.open(Intent(Intent.ACTION_VIEW, (BuildConfig.SERVER + path).toUri())) }) {
                    Text(stringResource(text))
                }
            }
        }
        Text(
            notice.orEmpty(),
            Modifier.widthIn(max = 420.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
