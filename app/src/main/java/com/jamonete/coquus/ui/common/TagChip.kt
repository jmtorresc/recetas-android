package com.jamonete.coquus.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.jamonete.coquus.R

/** Una etiqueta que lleva a sus recetas. */
@Composable
fun TagChip(name: String, onClick: () -> Unit) = AssistChip(
    onClick,
    label = { Text(name) },
    leadingIcon = { Icon(painterResource(R.drawable.ic_tag), null, Modifier.size(AssistChipDefaults.IconSize)) }
)
