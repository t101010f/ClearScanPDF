package com.clearscanner.app.ui.help

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.clearscanner.app.ui.theme.OnScannerSecondary

private val helpTopics = listOf(
    "مسح مستند جديد" to "اضغط زر الكاميرا في الأسفل، وجّه الكاميرا نحو الورقة، وسيتم اكتشاف الحواف وتصحيح المنظور تلقائياً.",
    "تحويل الصور إلى PDF" to "بعد المسح يُنشأ المستند تلقائياً؛ استخدم \"مشاركة\" من شاشة العرض لتصدير أو إرسال ملف PDF.",
    "استيراد مستند موجود" to "من القائمة الرئيسية اختر ⋮ ثم \"استيراد PDF\" أو \"استيراد الصور\" لإضافة ملفات من جهازك.",
    "النسخ الاحتياطي" to "من القائمة الجانبية اختر \"النسخ الاحتياطي / الاستعادة\" لحفظ جميع مستنداتك في ملف واحد على جهازك.",
    "استعادة مستند من المهملات" to "المستندات المحذوفة تبقى في \"المهملات\" لمدة 30 يوماً قبل حذفها نهائياً؛ يمكنك استعادتها من هناك."
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("تعليمات") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            helpTopics.forEach { (title, body) ->
                Text(text = title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = body,
                    color = OnScannerSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
                )
            }
        }
    }
}
