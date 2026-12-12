package com.arena.offlinemessenger.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.arena.offlinemessenger.ui.components.AppTopBar
import com.arena.offlinemessenger.ui.components.SectionCard

@Composable
fun GuideScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = { AppTopBar(title = "راهنمای اتصال بدون اینترنت", onBack = onBack) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionCard(title = "۱) اتصال با وای‌فای مشترک (پیشنهادی)") {
                Text("۱. هر دو گوشی را به یک مودم/روتر وای‌فای وصل کنید. اینترنت لازم نیست؛ فقط بودن در یک شبکه کافی است.")
                Spacer(Modifier.height(6.dp))
                Text("۲. در هر دو گوشی پیام‌رسان را باز کنید و سرویس را فعال نگه دارید.")
                Spacer(Modifier.height(6.dp))
                Text("۳. در صفحه «دستگاه‌های اطراف»، دکمه «وای‌فای» را بزنید.")
                Spacer(Modifier.height(6.dp))
                Text("۴. نام دستگاه مقابل را انتخاب کنید و «اتصال» را بزنید.")
            }

            SectionCard(title = "۲) اتصال با هات‌اسپات") {
                Text("۱. گوشی اول هات‌اسپات را روشن کند (از تنظیمات سیستم اندروید). برنامه بدون اجازه شما هات‌اسپات را روشن نمی‌کند.")
                Spacer(Modifier.height(6.dp))
                Text("۲. گوشی دوم به هات‌اسپات وصل شود.")
                Spacer(Modifier.height(6.dp))
                Text("۳. در هر دو گوشی وارد «دستگاه‌های اطراف» شوید و جست‌وجوی وای‌فای را بزنید.")
                Spacer(Modifier.height(6.dp))
                Text("۴. اگر دستگاه پیدا نشد: از «اتصال دستی» استفاده کنید. معمولاً IP گوشی هات‌اسپات 192.168.43.1 است. پورت را از صفحه «مدیریت اتصال‌ها» بردارید.")
            }

            SectionCard(title = "۳) اتصال با Wi-Fi Direct") {
                Text("۱. وای‌فای گوشی روشن باشد (نیازی به اتصال به مودم نیست).")
                Spacer(Modifier.height(6.dp))
                Text("۲. در صفحه «دستگاه‌های اطراف» دکمه «Wi-Fi Direct» را بزنید.")
                Spacer(Modifier.height(6.dp))
                Text("۳. دستگاه مقابل را انتخاب کنید. ممکن است سیستم اندروید پنجره تأیید نشان دهد.")
                Spacer(Modifier.height(6.dp))
                Text("۴. پس از تشکیل گروه، پیام‌رسان به‌صورت خودکار ارتباط TCP را برقرار می‌کند.")
                Spacer(Modifier.height(8.dp))
                Text(
                    "نکته: Wi-Fi Direct روی همه گوشی‌ها یکسان نیست و ممکن است با وای‌فای معمولی تداخل داشته باشد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SectionCard(title = "۴) اتصال با بلوتوث") {
                Text("۱. بلوتوث هر دو گوشی روشن باشد.")
                Spacer(Modifier.height(6.dp))
                Text("۲. در صورت نیاز، دستگاه‌ها را یک‌بار از تنظیمات بلوتوث سیستم جفت کنید.")
                Spacer(Modifier.height(6.dp))
                Text("۳. در صفحه «دستگاه‌های اطراف» دکمه «بلوتوث» را بزنید.")
                Spacer(Modifier.height(6.dp))
                Text("۴. دستگاه موردنظر را انتخاب و اتصال را بزنید.")
                Spacer(Modifier.height(8.dp))
                Text(
                    "نکته: بلوتوث برای پیام‌های متنی مناسب است؛ برای فایل بزرگ‌تر وای‌فای محلی بهتر است.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SectionCard(title = "مشکلات رایج") {
                Text("• دستگاه پیدا نمی‌شود: مطمئن شوید هر دو برنامه باز هستند، مجوزهای لازم داده شده‌اند، و Location/Wi-Fi روشن است.")
                Spacer(Modifier.height(6.dp))
                Text("• اتصال برقرار نمی‌شود: یک‌بار سرویس را از صفحه «مدیریت اتصال‌ها» توقف/شروع کنید.")
                Spacer(Modifier.height(6.dp))
                Text("• در هات‌اسپات NSD کار نکرد: از اتصال دستی با IP و پورت استفاده کنید.")
                Spacer(Modifier.height(6.dp))
                Text("• پیام در صف ماند: بعد از وصل شدن دوباره، برنامه به‌صورت خودکار پیام‌های در انتظار را ارسال می‌کند.")
            }

            SectionCard(title = "امنیت") {
                Text("قبل از ارسال پیام خصوصی، اتصال دستگاه جدید باید تأیید شود. اثر انگشت کلید را در صفحه امنیت با طرف مقابل مقایسه کنید. پیام‌ها به‌صورت سرتاسری روی لینک محلی رمزنگاری می‌شوند.")
            }

            Spacer(Modifier.height(40.dp))
        }
    }
}
