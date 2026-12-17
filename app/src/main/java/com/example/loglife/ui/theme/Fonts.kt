package com.example.loglife.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.example.loglife.R

// Bundled variable fonts (OFL), so text never swaps from the system font on first launch.
@OptIn(ExperimentalTextApi::class)
private fun weights(res: Int, vararg weights: FontWeight) = FontFamily(
    weights.map { Font(res, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight))) }
)

val FigtreeFamily = weights(R.font.figtree, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

val JetBrainsMonoFamily = weights(R.font.jetbrains_mono, FontWeight.Normal, FontWeight.Medium)
