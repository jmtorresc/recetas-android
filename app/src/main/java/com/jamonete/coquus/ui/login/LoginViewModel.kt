package com.jamonete.coquus.ui.login

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jamonete.coquus.AppGraph
import com.jamonete.coquus.data.ApiException
import com.jamonete.coquus.data.Auth
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** El camino de ida y vuelta al navegador. */
class LoginViewModel(private val graph: AppGraph, private val saved: SavedStateHandle) : ViewModel() {
    sealed interface State {
        data object Idle : State

        data object Working : State

        data object NoBrowser : State

        /** [error]: null si es el servidor el que no ha dejado entrar. */
        data class Failed(val error: ApiException?) : State
    }

    private val _state = MutableStateFlow(if (PENDING in saved) State.Working else State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val _browser = Channel<Intent>(Channel.CONFLATED)

    /** La página de entrada, para abrirla. */
    val browser = _browser.receiveAsFlow()

    fun start() = attempt {
        val pending = graph.auth.prepare(graph.api.config(), graph.language(), graph.settings.askWho())
        saved[PENDING] = pending.save()
        _browser.send(graph.auth.intent(pending))
    }

    fun noBrowser() {
        saved.remove<String>(PENDING)
        _state.value = State.NoBrowser
    }

    /** De vuelta del navegador. */
    fun finish(data: Intent?) {
        val pending = saved.remove<String>(PENDING)?.let(Auth.Pending::restore)
        when (val outcome = graph.auth.outcome(data)) {
            is Auth.Outcome.Code -> if (pending == null) {
                _state.value = State.Failed(null)
            } else {
                attempt {
                    graph.signIn(graph.auth.exchange(pending, outcome.value))
                    _state.value = State.Idle
                }
            }

            Auth.Outcome.Cancelled -> _state.value = State.Idle

            is Auth.Outcome.Failed -> _state.value = State.Failed(null)
        }
    }

    private fun attempt(work: suspend () -> Unit) {
        _state.value = State.Working
        viewModelScope.launch {
            try {
                work()
            } catch (e: ApiException) {
                _state.value = State.Failed(e)
            } catch (_: ActivityNotFoundException) {
                noBrowser()
            }
        }
    }

    private companion object {
        const val PENDING = "pending"
    }
}
