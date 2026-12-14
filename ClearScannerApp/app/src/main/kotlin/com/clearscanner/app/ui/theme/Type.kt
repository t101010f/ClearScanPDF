@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.clearscanner.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.clearscanner.app.R

private val cairoRegular = Font(
    resId = R.font.cairo,
    weight = FontWeight.Normal,
    variationSettings = FontVariation.Settings(FontVariation.weight(400))
)

private val cairoBold = Font(
    resId = R.font.cairo,
    weight = FontWeight.Bold,
    variationSettings = FontVariation.Settings(FontVariation.weight(700))
)

val CairoFamily = FontFamily(cairoRegular, cairoBold)

val WordmarkFamily = FontFamily(
    Font(
        resId = R.font.dancing_script,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))
    )
)

val ClearScannerTypography = Typography(
    titleLarge = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleMedium = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp),
    bodyLarge = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp),
    bodyMedium = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp),
    bodySmall = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp),
    labelLarge = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp),
    labelMedium = TextStyle(fontFamily = CairoFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp)
)

val WordmarkTextStyle = TextStyle(fontFamily = WordmarkFamily, fontWeight = FontWeight.Bold, fontSize = 32.sp)
