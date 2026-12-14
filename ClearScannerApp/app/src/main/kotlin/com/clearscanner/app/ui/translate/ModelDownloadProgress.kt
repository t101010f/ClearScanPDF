package com.clearscanner.app.ui.translate

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearscanner.app.translate.ModelDownloadState
import com.clearscanner.app.ui.theme.OnScannerSecondary
import java.util.Locale

private fun megabytes(bytes: Long): String = String.format(Locale.US, "%.1f", bytes / 1048576.0)

/** Progress bar plus "12.4 من 30.0 ميجابايت (41%)", or why the download is waiting. */
@Composable
fun ModelDownloadProgress(state: ModelDownloadState.Downloading, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        val fraction = state.fraction
        if (fraction != null) {
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        val amount = when {
            fraction != null -> "${megabytes(state.bytes)} من ${megabytes(state.total)} ميجابايت (${(fraction * 100).toInt()}%)"
            state.bytes > 0 -> "${megabytes(state.bytes)} ميجابايت"
            else -> null
        }
        if (amount != null) Text(amount, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        state.hint?.let { Text(it, color = OnScannerSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp)) }
    }
}
