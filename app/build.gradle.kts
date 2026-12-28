import java.io.File
import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

// نسخه‌گذاری پیش از انتشار نهایی: 0.0.N که N با هر بیلد (assemble/bundle/install) یکی بالا می‌رود.
// شمارنده در version.properties نگه داشته می‌شود. versionCode از 58 ادامه پیدا می‌کند
// تا نسخهٔ جدید روی نسخه‌های قبلی (1.x با کد ۵۸) بدون حذف برنامه نصب شود.
val versionPropsFile = rootProject.file("version.properties")
val versionProps = Properties().apply {
    if (versionPropsFile.exists()) versionPropsFile.inputStream().use { load(it) }
}
var buildNumber = (versionProps.getProperty("BUILD_NUMBER") ?: "0").toInt()
val isBuild = gradle.startParameter.taskNames.any { t ->
    val n = t.substringAfterLast(':').lowercase()
    n.startsWith("assemble") || n.startsWith("bundle") || n.startsWith("install")
}
if (isBuild) {
    buildNumber += 1
    versionProps.setProperty("BUILD_NUMBER", buildNumber.toString())
    versionPropsFile.outputStream().use { versionProps.store(it, "Vibe Player build counter (0.0.N)") }
}
val appVersionName = "0.0.${buildNumber.coerceAtLeast(1)}"

// کلید رلهٔ ارسال آنلاین لاگ داخل مخزن نیست: از local.properties (vibe.log.key)
// یا متغیر محیطی VIBE_LOG_KEY خوانده می‌شود؛ خالی = ارسال آنلاین غیرفعال.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val vibeLogKey: String = (localProps.getProperty("vibe.log.key") ?: System.getenv("VIBE_LOG_KEY") ?: "").trim()
val appVersionCode = 58 + buildNumber.coerceAtLeast(1)
android {
    namespace = "com.morteza.player"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "com.morteza.player"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "VIBE_LOG_KEY", "\"$vibeLogKey\"")
    }
    buildFeatures { buildConfig = true }
    // کلید امضا در workspace نگه داشته می‌شود تا با ری‌استارت محیط عوض نشود
    // (۱٫۱۰٫۱: کلید قبلی با ری‌استارت محیط از دست رفت و کلید تازه ساخته شد)
    // اگر کلید ثابت پروژه نبود (کلون تازه از گیت‌هاب)، کلید دیباگ پیش‌فرض اندروید استفاده می‌شود
    val fixedKeystore = listOf(
        "/home/hatch/workspace/android-toolchain/debug.keystore",
        "/workspace/android-toolchain/vibe-debug.keystore",
    ).firstOrNull { File(it).exists() }
    signingConfigs {
        getByName("debug") {
            if (fixedKeystore != null) {
                storeFile = file(fixedKeystore)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}
dependencies {
    val media3 = "1.7.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    // موزیک‌پلیر آزمایشی: نشست رسانه و پخش پس‌زمینه (۱٫۱۰٫۰)
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-effect:$media3")
    // استریم HLS و DASH از طریق URL
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    // کدک‌های FFmpeg داخل اپ: AC3/E-AC3/DTS/TrueHD/FLAC/Opus/Vorbis + دیکد نرم‌افزاری ویدیو
    implementation("io.github.anilbeesetti:nextlib-media3ext:1.7.1-0.9.0")
    implementation("androidx.core:core-ktx:1.13.1")
    // لیست ویدیوها با بازیافت کارت‌ها (نسخهٔ ۱٫۸٫۹)
    implementation("androidx.recyclerview:recyclerview:1.3.0")
    testImplementation("junit:junit:4.13.2")
}
