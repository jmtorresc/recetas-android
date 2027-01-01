package com.jamonete.coquus.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.jamonete.coquus.R

class Option(@param:StringRes val text: Int, @param:DrawableRes val icon: Int, val enabled: Boolean = true, val action: () -> Unit)

/** El botón de los tres puntos con lo que se puede hacer. [description]: de qué son las opciones. */
@Composable
fun OptionsMenu(description: String, options: List<Option>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton({ open = true }) { Icon(painterResource(R.drawable.ic_more), description) }
        DropdownMenu(open, { open = false }) {
            options.forEach {
                DropdownMenuItem(
                    text = { Text(stringResource(it.text)) },
                    onClick = {
                        open = false
                        it.action()
                    },
                    leadingIcon = { Icon(painterResource(it.icon), null) },
                    enabled = it.enabled
                )
            }
        }
    }
}
