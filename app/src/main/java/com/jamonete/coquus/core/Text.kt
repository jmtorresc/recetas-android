package com.jamonete.coquus.core

import java.text.Normalizer

private val MARKS = Regex("\\p{M}")

/** Un texto para comparar o buscar: en minúsculas y sin tildes. */
fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase().trim()
