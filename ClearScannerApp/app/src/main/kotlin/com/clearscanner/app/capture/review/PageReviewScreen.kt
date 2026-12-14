package com.clearscanner.app.capture.review

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.clearscanner.app.capture.CaptureBottomBar
import com.clearscanner.app.capture.CaptureSessionState
import com.clearscanner.app.capture.CaptureTopBar
import com.clearscanner.app.capture.ToolIcon
import com.clearscanner.app.ui.theme.OnScannerSecondary
import com.clearscanner.app.ui.theme.ScannerBackground
import com.clearscanner.app.ui.theme.ScannerDivider
import com.clearscanner.app.ui.theme.ScannerSurface
import java.io.File

@Composable
fun PageReviewScreen(
    state: CaptureSessionState,
    onAddFromCamera: () -> Unit,
    onAddFromGallery: () -> Unit,
    onMove: (id: String, earlier: Boolean) -> Unit,
    onDelete: (id: String) -> Unit,
    onRedo: (id: String) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(ScannerBackground)) {
        CaptureTopBar(title = "الصفحات (${state.pages.size})", onBack = onBack)

        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (state.pages.isEmpty()) {
                Text("أضف صفحة من الكاميرا أو المعرض", color = OnScannerSecondary)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(state.pages, key = { _, page -> page.id }) { index, page ->
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ScannerSurface)
                                .border(1.dp, ScannerDivider, RoundedCornerShape(6.dp))
                        ) {
                            Box {
                                AsyncImage(
                                    model = File(page.finalPath),
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(0.72f).background(Color.White)
                                )
                                Text(
                                    text = "%02d".format(index + 1),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .background(Color(0xCC000000))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                IconButton(onClick = { onMove(page.id, true) }, enabled = index > 0) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = "تقديم")
                                }
                                IconButton(onClick = { onRedo(page.id) }) {
                                    Icon(Icons.Outlined.Crop, contentDescription = "إعادة القص")
                                }
                                IconButton(onClick = { onDelete(page.id) }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "حذف")
                                }
                                IconButton(onClick = { onMove(page.id, false) }, enabled = index < state.pages.lastIndex) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "تأخير")
                                }
                            }
                        }
                    }
                }
            }
            if (state.busy) CircularProgressIndicator()
        }

        CaptureBottomBar(onConfirm = onSave, confirmEnabled = state.pages.isNotEmpty() && !state.busy) {
            ToolIcon(Icons.Outlined.CameraAlt, "التقاط صفحة أخرى", onAddFromCamera)
            ToolIcon(Icons.Outlined.AddPhotoAlternate, "إضافة من المعرض", onAddFromGallery)
            Text("حفظ PDF  ←", color = OnScannerSecondary, modifier = Modifier.padding(start = 8.dp))
        }
    }
}
