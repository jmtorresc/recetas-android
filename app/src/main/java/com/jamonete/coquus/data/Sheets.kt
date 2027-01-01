package com.jamonete.coquus.data

import android.content.Context
import java.io.File

/** Dónde se deja la ficha en PDF de una receta mientras otra aplicación la recoge (res/xml/file_paths.xml). */
fun Context.sheetsFolder() = File(cacheDir, "sheets")
