package com.vivlume.media

import org.junit.Assert.*
import org.junit.Test

class PlayerTest {
    @Test fun timeFormat() {
        assertEquals("0:00", TimeFmt.format(0))
        assertEquals("1:05", TimeFmt.format(65_000))
        assertEquals("1:01:01", TimeFmt.format(3_661_000))
        assertEquals("-0:10", TimeFmt.formatSigned(-10_000))
        assertEquals("+1:30", TimeFmt.formatSigned(90_000))
    }

    @Test fun parse3dCube() {
        // 2x2x2 identity LUT; red fastest
        val text = """
            TITLE "identity"
            LUT_3D_SIZE 2
            0 0 0
            1 0 0
            0 1 0
            1 1 0
            0 0 1
            1 0 1
            0 1 1
            1 1 1
        """.trimIndent()
        val lut = LutParser.parse(text)
        assertEquals(2, lut.size)
        assertEquals(0xFF000000.toInt(), lut.cube[0][0][0])
        assertEquals(0xFFFF0000.toInt(), lut.cube[1][0][0])
        assertEquals(0xFF00FF00.toInt(), lut.cube[0][1][0])
        assertEquals(0xFF0000FF.toInt(), lut.cube[0][0][1])
        assertEquals(0xFFFFFFFF.toInt(), lut.cube[1][1][1])
    }

    @Test fun parse1dCubeExpands() {
        val text = "LUT_1D_SIZE 2\n0 0 0\n1 1 1\n"
        val lut = LutParser.parse(text)
        assertEquals(32, lut.size)
        assertEquals(0xFF000000.toInt(), lut.cube[0][0][0])
        assertEquals(0xFFFFFFFF.toInt(), lut.cube[31][31][31])
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsGarbage() { LutParser.parse("hello world") }

    // ---------- نسخهٔ ۱٫۲ ----------
    @Test fun colorMatrixIdentityAtZero() {
        val m = MutableColorMatrix.colorMatrix(0f, 0f, 0f)
        for (i in 0..3) for (j in 0..3) {
            assertEquals(if (i == j) 1f else 0f, m[j * 4 + i], 0.001f)
        }
    }

    @Test fun colorMatrixSaturationMinus100IsGray() {
        val m = MutableColorMatrix.colorMatrix(0f, 0f, -100f)
        // هر سه سطر خروجی برابر ضرایب روشنایی‌اند
        for (col in 0..2) {
            assertEquals(m[col * 4 + 0], m[col * 4 + 1], 0.001f)
            assertEquals(m[col * 4 + 1], m[col * 4 + 2], 0.001f)
        }
        assertEquals(0.2126f, m[0], 0.001f)
    }

    @Test fun colorMatrixBrightnessScales() {
        val m = MutableColorMatrix.colorMatrix(100f, 0f, 0f)
        assertEquals(2f, m[0], 0.001f)
        assertEquals(0f, m[12], 0.001f)
    }

    @Test fun aspectScaleModes() {
        // صفحه ۱۹۲۰×۱۰۸۰، ویدیوی ۴:۳ در حالت برازش ۱۴۴۰×۱۰۸۰
        val (dw, dh) = AspectMath.fitSize(1920, 1080, 640, 480)
        assertEquals(1440, dw); assertEquals(1080, dh)
        assertEquals(1f to 1f, AspectMath.scale(AspectMath.MODE_FIT, 1920, 1080, dw, dh))
        val fill = AspectMath.scale(AspectMath.MODE_FILL, 1920, 1080, dw, dh)
        assertEquals(1920f / 1440f, fill.first, 0.001f)
        assertEquals(fill.first, fill.second, 0.001f)
        val stretch = AspectMath.scale(AspectMath.MODE_STRETCH, 1920, 1080, dw, dh)
        assertEquals(1920f / 1440f, stretch.first, 0.001f)
        assertEquals(1f, stretch.second, 0.001f)
        // اجباری ۱۶:۹ روی همان ویدیو: خروجی باید دقیقاً ۱۹۲۰×۱۰۸۰ شود
        val forced = AspectMath.scale(AspectMath.MODE_16_9, 1920, 1080, dw, dh)
        assertEquals(1920f, dw * forced.first, 0.5f)
        assertEquals(1080f, dh * forced.second, 0.5f)
        // اجباری ۴:۳ برای ویدیوی ۱۶:۹
        val (dw2, dh2) = AspectMath.fitSize(1920, 1080, 1920, 1080)
        val forced43 = AspectMath.scale(AspectMath.MODE_4_3, 1920, 1080, dw2, dh2)
        assertEquals(1440f, dw2 * forced43.first, 0.5f)
        assertEquals(1080f, dh2 * forced43.second, 0.5f)
    }

    @Test fun aspectOriginalMode() {
        // ویدیوی ۹۶۰×۷۲۰ روی صفحهٔ ۲۴۰۰×۱۰۸۰: برازش ۱۴۴۰×۱۰۸۰،
        // اندازهٔ اصلی باید دقیقاً به ۹۶۰×۷۲۰ برگردد
        val (dw, dh) = AspectMath.fitSize(2400, 1080, 960, 720)
        assertEquals(1440, dw); assertEquals(1080, dh)
        val s = AspectMath.scale(AspectMath.MODE_ORIGINAL, 2400, 1080, dw, dh, 960, 720)
        assertEquals(960f, dw * s.first, 0.5f)
        assertEquals(720f, dh * s.second, 0.5f)
        // بدون اندازهٔ بومی، مقیاس خنثی است
        assertEquals(1f to 1f, AspectMath.scale(AspectMath.MODE_ORIGINAL, 2400, 1080, dw, dh))
    }

    @Test fun aspectModesPortraitAndLandscape() {
        // همهٔ حالت‌ها در هر دو جهت صفحه و برای ویدیوهای مختلف باید
        // مقیاس معتبر و (جز برازش) متفاوت از حالت برازش بدهند
        val screens = listOf(2400 to 1080, 1080 to 2400) // افقی و عمودی
        val videos = listOf(1920 to 1080, 960 to 720, 720 to 1280, 1280 to 544)
        for ((vw, vh) in screens) for ((vidW, vidH) in videos) {
            val (dw, dh) = AspectMath.fitSize(vw, vh, vidW, vidH)
            assertTrue(dw in 1..vw && dh in 1..vh)
            val fit = AspectMath.scale(AspectMath.MODE_FIT, vw, vh, dw, dh, vidW, vidH)
            assertEquals(1f to 1f, fit)
            val fill = AspectMath.scale(AspectMath.MODE_FILL, vw, vh, dw, dh, vidW, vidH)
            // پر کردن: هر دو بُعد خروجی حداقل به اندازهٔ صفحه و نسبت حفظ‌شده
            assertTrue(dw * fill.first >= vw - 0.5f && dh * fill.second >= vh - 0.5f)
            assertEquals(fill.first, fill.second, 0.001f)
            val zoom = AspectMath.scale(AspectMath.MODE_ZOOM, vw, vh, dw, dh, vidW, vidH)
            assertTrue(zoom.first > fill.first)
            val stretch = AspectMath.scale(AspectMath.MODE_STRETCH, vw, vh, dw, dh, vidW, vidH)
            assertEquals(vw.toFloat(), dw * stretch.first, 0.5f)
            assertEquals(vh.toFloat(), dh * stretch.second, 0.5f)
            for ((mode, target) in listOf(
                AspectMath.MODE_16_9 to 16f / 9f, AspectMath.MODE_4_3 to 4f / 3f)) {
                val s = AspectMath.scale(mode, vw, vh, dw, dh, vidW, vidH)
                val outW = dw * s.first; val outH = dh * s.second
                assertEquals(target, outW / outH, 0.01f)
                assertTrue(outW <= vw + 0.5f && outH <= vh + 0.5f)
            }
            val orig = AspectMath.scale(AspectMath.MODE_ORIGINAL, vw, vh, dw, dh, vidW, vidH)
            assertEquals(vidW.toFloat(), dw * orig.first, 0.5f)
            assertEquals(vidH.toFloat(), dh * orig.second, 0.5f)
        }
    }

    @Test fun aspectInvalidInputsAreNeutral() {
        assertEquals(1f to 1f, AspectMath.scale(AspectMath.MODE_FILL, 0, 1080, 100, 100))
        assertEquals(1f to 1f, AspectMath.scale(AspectMath.MODE_ZOOM, 1920, 1080, 0, 100))
        assertEquals(1920 to 1080, AspectMath.fitSize(1920, 1080, 0, 0))
    }

    private data class FakeVideo(val title: String, val size: Long, val date: Long)

    @Test fun videoSortModes() {
        val items = listOf(
            FakeVideo("b.mp4", 300, 30), FakeVideo("A.mp4", 100, 10), FakeVideo("c.mp4", 200, 20))
        fun sorted(mode: Int) = VideoSort.sort(items, mode, { it.title }, { it.size }, { it.date })
            .map { it.title }
        assertEquals(listOf("A.mp4", "b.mp4", "c.mp4"), sorted(VideoSort.NAME_ASC))
        assertEquals(listOf("c.mp4", "b.mp4", "A.mp4"), sorted(VideoSort.NAME_DESC))
        assertEquals(listOf("b.mp4", "c.mp4", "A.mp4"), sorted(VideoSort.SIZE_DESC))
        assertEquals(listOf("A.mp4", "c.mp4", "b.mp4"), sorted(VideoSort.SIZE_ASC))
        assertEquals(listOf("b.mp4", "c.mp4", "A.mp4"), sorted(VideoSort.DATE_DESC))
        assertEquals(listOf("A.mp4", "c.mp4", "b.mp4"), sorted(VideoSort.DATE_ASC))
    }

    @Test fun delayFormatting() {
        assertEquals("0 ms", TimeFmt.formatDelayMs(0))
        assertEquals("+500 ms", TimeFmt.formatDelayMs(500))
        assertEquals("-200 ms", TimeFmt.formatDelayMs(-200))
        assertEquals("+1.5 s", TimeFmt.formatDelayMs(1500))
        assertEquals("-2.0 s", TimeFmt.formatDelayMs(-2000))
    }

    @Test fun palettesAreDistinct() {
        assertTrue(Palettes.all.size >= 6)
        assertEquals(Palettes.all.size, Palettes.all.map { it.id }.toSet().size)
        assertEquals("morteza", Palettes.byId("ناموجود").id)
    }

    @Test fun colorMatrixNeutralIsNoOp() {
        // نسخهٔ ۱٫۳: تنظیم خنثی نباید خط لولهٔ GL بسازد (رفع خطای پخش ۱٫۲)
        val m = MutableColorMatrix()
        assertTrue(m.isNeutral())
        assertTrue(m.isNoOp(1920, 1080))
        m.contrast = 10f
        assertTrue(!m.isNeutral())
        assertTrue(!m.isNoOp(1920, 1080))
        val lut = MutableLut()
        assertTrue(lut.isNoOp(1920, 1080))
    }

    @Test fun blendIntensityZeroIsIdentity() {
        val text = "LUT_3D_SIZE 2\n" + "1 1 1\n".repeat(8)
        val lut = LutParser.parse(text)
        val blended = LutParser.blendWithIdentity(lut, 0f)
        assertEquals(0xFF000000.toInt(), blended[0][0][0])
        assertEquals(0xFFFFFFFF.toInt(), blended[1][1][1])
    }

    // ---------- نسخهٔ ۱٫۴: ترکیب زنجیرهٔ افکت ----------
    @Test fun effectChainNeutralIsEmpty() {
        val c = EffectChain.compose(0f, 0f, 0f, lutActive = false)
        assertTrue(c.isEmpty)
        assertTrue(!c.includeMatrix && !c.includeLut)
    }

    @Test fun effectChainAdjustmentsOnlyHasNoLut() {
        // باگ لاگ مرتضی: تغییر کنتراست بدون LUT نباید افکت LUT داشته باشد
        val c = EffectChain.compose(0f, 30f, 0f, lutActive = false)
        assertTrue(c.includeMatrix)
        assertTrue(!c.includeLut)
        assertTrue(!c.isEmpty)
    }

    @Test fun effectChainLutOnlyHasNoMatrix() {
        val c = EffectChain.compose(0f, 0f, 0f, lutActive = true)
        assertTrue(!c.includeMatrix)
        assertTrue(c.includeLut)
    }

    @Test fun effectChainBothActive() {
        val c = EffectChain.compose(10f, -20f, 15f, lutActive = true)
        assertTrue(c.includeMatrix && c.includeLut)
    }

    @Test fun effectChainResetReturnsToEmpty() {
        // بازنشانی: تنظیمات صفر و LUT خاموش ← زنجیره خالی
        val before = EffectChain.compose(40f, 40f, 40f, lutActive = true)
        assertTrue(!before.isEmpty)
        val after = EffectChain.compose(0f, 0f, 0f, lutActive = false)
        assertTrue(after.isEmpty)
        // خاموش‌کردن LUT با تنظیم فعال ← فقط ماتریس
        val lutOff = EffectChain.compose(40f, 0f, 0f, lutActive = false)
        assertTrue(lutOff.includeMatrix && !lutOff.includeLut)
    }

    // ---------- نسخهٔ ۱٫۷٫۱: آماده‌سازی خط لولهٔ افکت قبل از prepare ----------
    @Test fun effectPipelineNeutralStartPrimesEmptyBeforePrepare() {
        // باگ استریم مرتضی: شروع خنثی نباید صدای setVideoEffects قبل
        // از prepare را حذف کند؛ وگرنه فعال‌سازی وسط پخش بی‌اثر است
        val empty = EffectChain.compose(0f, 0f, 0f, lutActive = false)
        val d = EffectPipeline.decide(
            primedBeforePrepare = false, installed = null,
            desired = empty, beforePrepare = true
        )
        assertEquals(EffectPipeline.Action.PRIME_EMPTY, d.action)
        assertTrue(!d.needsReprepare)
    }

    @Test fun effectPipelineNonNeutralStartInstallsBeforePrepare() {
        val lutOnly = EffectChain.compose(0f, 0f, 0f, lutActive = true)
        val d = EffectPipeline.decide(
            primedBeforePrepare = false, installed = null,
            desired = lutOnly, beforePrepare = true
        )
        assertEquals(EffectPipeline.Action.INSTALL, d.action)
        assertTrue(!d.needsReprepare)
    }

    @Test fun effectPipelineMidPlaybackEnableAfterPrimingInstallsLive() {
        // سناریوی لاگ: استریم خنثی شروع شد (خط لوله آماده)، بعد LUT
        // بلاک‌باستر و تنظیم رنگ وسط پخش فعال شدند ← نصب زنده، بدون
        // prepare دوباره
        val lutOnly = EffectChain.compose(0f, 0f, 0f, lutActive = true)
        val d1 = EffectPipeline.decide(
            primedBeforePrepare = true, installed = null,
            desired = lutOnly, beforePrepare = false
        )
        assertEquals(EffectPipeline.Action.INSTALL, d1.action)
        assertTrue(!d1.needsReprepare)
        val both = EffectChain.compose(50f, 38f, 73f, lutActive = true)
        val d2 = EffectPipeline.decide(
            primedBeforePrepare = true, installed = lutOnly,
            desired = both, beforePrepare = false
        )
        assertEquals(EffectPipeline.Action.INSTALL, d2.action)
        assertTrue(!d2.needsReprepare)
        // تعویض پریست با همان ترکیب: صدای اضافه لازم نیست (مقادیر mutable)
        val d3 = EffectPipeline.decide(
            primedBeforePrepare = true, installed = both,
            desired = both, beforePrepare = false
        )
        assertEquals(EffectPipeline.Action.NONE, d3.action)
    }

    @Test fun effectPipelineMidPlaybackEnableWithoutPrimingNeedsReprepare() {
        val both = EffectChain.compose(50f, 38f, 73f, lutActive = true)
        val d = EffectPipeline.decide(
            primedBeforePrepare = false, installed = null,
            desired = both, beforePrepare = false
        )
        assertEquals(EffectPipeline.Action.INSTALL, d.action)
        assertTrue(d.needsReprepare)
    }

    @Test fun effectPipelineResetRemovesAndNeutralStaysIdle() {
        val both = EffectChain.compose(50f, 38f, 73f, lutActive = true)
        val empty = EffectChain.compose(0f, 0f, 0f, lutActive = false)
        val remove = EffectPipeline.decide(
            primedBeforePrepare = true, installed = both,
            desired = empty, beforePrepare = false
        )
        assertEquals(EffectPipeline.Action.REMOVE, remove.action)
        val idle = EffectPipeline.decide(
            primedBeforePrepare = true, installed = null,
            desired = empty, beforePrepare = false
        )
        assertEquals(EffectPipeline.Action.NONE, idle.action)
    }

    @Test fun cubeToPixelsHaldLayout() {
        val cube = MutableLut.identityCube(2)
        val pixels = LutParser.cubeToPixels(cube)
        assertEquals(8, pixels.size)
        // چیدمان HALD: شاخص = B + N*(G + N*R)
        assertEquals(cube[0][0][0], pixels[0])
        assertEquals(cube[0][0][1], pixels[1])
        assertEquals(cube[0][1][0], pixels[2])
        assertEquals(cube[1][0][0], pixels[4])
        assertEquals(cube[1][1][1], pixels[7])
        assertEquals(0xFFFFFFFF.toInt(), pixels[7])
    }

    // ---------- نسخهٔ ۱٫۴: استریم URL ----------
    @Test fun streamUrlValidation() {
        assertTrue(StreamUrl.validate("https://example.com/movie.mp4") is StreamUrl.Result.Ok)
        assertTrue(StreamUrl.validate("http://192.168.1.2:8080/live.m3u8") is StreamUrl.Result.Ok)
        assertTrue(StreamUrl.validate("") is StreamUrl.Result.Error)
        assertTrue(StreamUrl.validate("   ") is StreamUrl.Result.Error)
        assertTrue(StreamUrl.validate("ftp://example.com/movie.mp4") is StreamUrl.Result.Error)
        assertTrue(StreamUrl.validate("example.com/movie.mp4") is StreamUrl.Result.Error)
        assertTrue(StreamUrl.validate("https://exa mple.com/movie.mp4") is StreamUrl.Result.Error)
        assertTrue(StreamUrl.validate("https:///movie.mp4") is StreamUrl.Result.Error)
    }

    @Test fun streamUrlKindDetection() {
        assertEquals(StreamUrl.Kind.HLS, StreamUrl.kindOf("https://x.com/live/stream.m3u8"))
        assertEquals(StreamUrl.Kind.HLS, StreamUrl.kindOf("https://x.com/live/stream.m3u8?token=abc"))
        assertEquals(StreamUrl.Kind.DASH, StreamUrl.kindOf("https://x.com/movie/manifest.mpd"))
        assertEquals(StreamUrl.Kind.PROGRESSIVE, StreamUrl.kindOf("https://x.com/movie.mp4"))
        assertEquals(StreamUrl.Kind.PROGRESSIVE, StreamUrl.kindOf("https://x.com/watch?v=123"))
        val ok = StreamUrl.validate("https://x.com/a/b/My%20Movie.mp4") as StreamUrl.Result.Ok
        assertEquals("My Movie.mp4", ok.title)
    }

    @Test fun streamHeadersParsing() {
        val headers = StreamHeaders.parse(
            "Referer: https://example.com/\n" +
                "Authorization: Bearer abc:123\n" +
                "# comment\n" +
                "\n" +
                "bad line without colon\n" +
                "X-Custom:value\n" +
                ": empty-name\n" +
                "Empty-Value:\n"
        )
        assertEquals(3, headers.size)
        assertEquals("https://example.com/", headers["Referer"])
        assertEquals("Bearer abc:123", headers["Authorization"])
        assertEquals("value", headers["X-Custom"])
        assertTrue(StreamHeaders.parse("").isEmpty())
    }

    // ---------- نسخهٔ ۱٫۵: پریست‌های LUT داخلی ----------
    @Test fun lutPresetsCountAndUniqueIds() {
        // ۸ پریست اولیه + ۱۲ سبک فیلمی + ۱۶ پک CC0
        assertEquals(36, LutPresets.presets.size)
        assertEquals(36, LutPresets.presets.map { it.id }.toSet().size)
        assertEquals(16, LutPresets.presets.count { it.assetPath != null })
        assertTrue(LutPresets.presets.all { it.nameFa.isNotBlank() && it.nameEn.isNotBlank() })
    }

    @Test fun lutPresetTransformsAreDistinctAndClamped() {
        val samples = listOf(
            floatArrayOf(0.2f, 0.4f, 0.6f),
            floatArrayOf(0.8f, 0.5f, 0.3f),
            floatArrayOf(0.1f, 0.1f, 0.1f),
            floatArrayOf(0.9f, 0.9f, 0.9f)
        )
        val signatures = HashSet<String>()
        for (preset in LutPresets.presets.filter { it.transform != null }) {
            val sig = StringBuilder()
            for (sample in samples) {
                val out = preset.transform!!(sample[0], sample[1], sample[2])
                for (v in out) {
                    assertTrue("${preset.id} out of range: $v", v in -0.15f..1.15f)
                    sig.append((v * 255).toInt()).append(',')
                }
            }
            assertTrue("duplicate preset look: ${preset.id}", signatures.add(sig.toString()))
        }
        assertEquals(20, signatures.size)
    }

    @Test fun lutPresetGeneratedCube() {
        val preset = LutPresets.byId("blockbuster")!!
        val lut = LutPresets.generate(preset, size = 17)
        assertEquals(17, lut.size)
        // مشکی تقریباً مشکی و سفید تقریباً سفید می‌ماند
        val black = lut.cube[0][0][0]
        val white = lut.cube[16][16][16]
        assertTrue(((black shr 16) and 0xFF) < 40)
        assertTrue(((white shr 16) and 0xFF) > 215)
        // شدت صفر = هویت
        val identity = LutParser.blendWithIdentity(lut, 0f)
        assertEquals(0xFF000000.toInt(), identity[0][0][0])
        assertEquals(0xFFFFFFFF.toInt(), identity[16][16][16])
    }

    @Test fun lutSourceSelectionLogic() {
        // مهاجرت از ۱٫۴: فایل فعال ← سفارشی
        assertEquals(LutPresets.SOURCE_CUSTOM,
            LutPresets.effectiveSource("", legacyEnabled = true, hasCustom = true))
        assertEquals(LutPresets.SOURCE_NONE,
            LutPresets.effectiveSource("", legacyEnabled = false, hasCustom = true))
        assertEquals(LutPresets.SOURCE_NONE,
            LutPresets.effectiveSource("", legacyEnabled = true, hasCustom = false))
        // انتخاب ذخیره‌شدهٔ پریست
        assertEquals("preset:film-noir",
            LutPresets.effectiveSource("preset:film-noir", legacyEnabled = false, hasCustom = false))
        assertEquals("preset:clipabay-sepia",
            LutPresets.effectiveSource("preset:clipabay-sepia", legacyEnabled = false, hasCustom = false))
        // پریست ناشناخته و سفارشیِ بدون فایل ← بدون LUT
        assertEquals(LutPresets.SOURCE_NONE,
            LutPresets.effectiveSource("preset:unknown", legacyEnabled = false, hasCustom = false))
        assertEquals(LutPresets.SOURCE_NONE,
            LutPresets.effectiveSource(LutPresets.SOURCE_CUSTOM, legacyEnabled = true, hasCustom = false))
        assertEquals(LutPresets.SOURCE_NONE,
            LutPresets.effectiveSource(LutPresets.SOURCE_NONE, legacyEnabled = true, hasCustom = true))
        // نام نمایشی
        assertEquals("خاموش", LutPresets.displayNameFa(LutPresets.SOURCE_NONE, ""))
        assertEquals("my.cube", LutPresets.displayNameFa(LutPresets.SOURCE_CUSTOM, "my.cube"))
        assertTrue(LutPresets.displayNameFa("preset:western", "").contains("Western"))
    }

    // ---------- نسخهٔ ۱٫۶: پوشه‌ها، چینش، زبان ----------
    private data class FakeLib(val title: String, val folder: String, val size: Long)

    @Test fun folderGrouping() {
        val items = listOf(
            FakeLib("a.mp4", "Movies", 10), FakeLib("b.mp4", "Camera", 20),
            FakeLib("c.mp4", "Movies", 30), FakeLib("d.mp4", "", 40),
            FakeLib("e.mp4", "camera", 50))
        val groups = LibraryBrowse.groupByFolder(items) { it.folder }
        // مرتب بر اساس نام پوشه؛ گروه خالی اول؛ ترتیب داخل گروه حفظ می‌شود
        assertEquals(listOf("", "Camera", "camera", "Movies"), groups.map { it.folder })
        assertEquals(listOf("a.mp4", "c.mp4"),
            groups.first { it.folder == "Movies" }.items.map { it.title })
        assertEquals(40L, groups.first { it.folder == "Movies" }.items.sumOf { it.size })
        assertTrue(LibraryBrowse.groupByFolder(emptyList<FakeLib>()) { it.folder }.isEmpty())
    }

    @Test fun sizeAndDateFormatting() {
        assertEquals("", LibraryBrowse.formatSize(0))
        assertEquals("512 B", LibraryBrowse.formatSize(512))
        assertEquals("2 KB", LibraryBrowse.formatSize(2048))
        assertEquals("1.5 MB", LibraryBrowse.formatSize(1536 * 1024))
        assertEquals("2.00 GB", LibraryBrowse.formatSize(2L * 1024 * 1024 * 1024))
        assertEquals("", LibraryBrowse.formatDate(0))
        assertTrue(LibraryBrowse.formatDate(1_700_000_000).matches(Regex("\\d{4}/\\d{2}/\\d{2}")))
    }

    @Test fun languageTranslation() {
        val before = L10n.lang
        try {
            L10n.lang = L10n.FA
            assertEquals("تنظیمات برنامه", L10n.t("تنظیمات برنامه"))
            assertEquals("۵ ثانیه", L10n.t("۵ ثانیه"))
            L10n.lang = L10n.EN
            assertEquals("App settings", L10n.t("تنظیمات برنامه"))
            assertEquals("Local", L10n.t("پخش محلی"))
            assertEquals("Folders", L10n.t("پوشه‌ها"))
            // متن ترکیبی با عبارت شناخته‌شده
            assertEquals("10 sec", L10n.t("10 ثانیه"))
            assertEquals("Aspect ratio: Fit", L10n.t("نسبت تصویر: برازش"))
            assertEquals("Brightness 50%", L10n.t("روشنایی 50٪"))
            // متن ترکیبی «عنوان: مقدار» با عنوان چندکلمه‌ای (0.0.2)
            assertEquals("Contrast: 0", L10n.t("کنتراست: 0"))
            assertEquals("Saturation: -12", L10n.t("اشباع رنگ: -12"))
            assertFalse(L10n.t("روشنایی تصویر: 0").contains("تصویر"))
            // متن ناشناخته دست نمی‌خورد (نام فایل ویدیو)
            assertEquals("My Movie 2026.mp4", L10n.t("My Movie 2026.mp4"))
            assertEquals(android.view.View.LAYOUT_DIRECTION_LTR, L10n.dir)
        } finally {
            L10n.lang = before
        }
    }

    @Test fun browseStateConstants() {
        assertEquals(0, LibraryBrowse.BROWSE_ALL)
        assertEquals(1, LibraryBrowse.BROWSE_FOLDERS)
        assertEquals(0, LibraryBrowse.LAYOUT_GRID)
        assertEquals(1, LibraryBrowse.LAYOUT_LIST)
        assertEquals(0, LibraryBrowse.TAB_LOCAL)
        assertEquals(1, LibraryBrowse.TAB_STREAM)
    }

    // نسخهٔ ۱٫۶٫۳: آیکون چینش کنار سورت، با لمس بین دو ستونه و لیست جابه‌جا می‌شود
    @Test fun layoutToggleIcon() {
        assertEquals(LibraryBrowse.LAYOUT_LIST,
            LibraryBrowse.nextLayoutMode(LibraryBrowse.LAYOUT_GRID))
        assertEquals(LibraryBrowse.LAYOUT_GRID,
            LibraryBrowse.nextLayoutMode(LibraryBrowse.LAYOUT_LIST))
        // مقدار نامعتبر هم به حالت معتبر برمی‌گردد
        assertEquals(LibraryBrowse.LAYOUT_GRID, LibraryBrowse.nextLayoutMode(99))
        val before = L10n.lang
        try {
            L10n.lang = L10n.EN
            assertEquals("Video layout", L10n.t("چینش ویدیوها"))
            assertEquals("Watch your videos in your own colors.",
                L10n.t("ویدیوهات رو با رنگ دلخواه خودت ببین."))
        } finally {
            L10n.lang = before
        }
    }

    // نسخهٔ ۱٫۶٫۱: ارسال لاگ به سازنده
    @Test fun logShareFileName() {
        assertEquals("vivlume-log-1.6.1-20261219235100.txt",
            LogShare.fileName("1.6.1", "20261219-235100"))
        // نسخهٔ عجیب/خالی نام فایل را خراب نمی‌کند
        assertEquals("vivlume-log-x-20261219.txt",
            LogShare.fileName("", "2026-12-19"))
        assertTrue(LogShare.fileName("1.6 beta/2", "20261219").endsWith(".txt"))
        assertFalse(LogShare.fileName("1.6 beta/2", "20261219").contains("/"))
        assertFalse(LogShare.fileName("1.6 beta/2", "20261219").contains(" "))
    }

    @Test fun logShareHeaderAndFileText() {
        val header = LogShare.header("1.6.1", "Xiaomi", "M2010J19SG", "12", 31,
            "2026-12-19 23:51:00")
        assertTrue(header.contains("Vivlume 1.6.1"))
        assertTrue(header.contains("Xiaomi M2010J19SG"))
        assertTrue(header.contains("اندروید: 12 (API 31)"))
        assertTrue(header.contains("2026-12-19 23:51:00"))
        // بدون خطای جاری، فایل همان خروجی لاگ است
        assertEquals("LOG", LogShare.fileText("LOG", null))
        assertEquals("LOG", LogShare.fileText("LOG", "  "))
        // با خطای جاری، خطا بالای لاگ کامل می‌نشیند
        val withError = LogShare.fileText("LOG", "ERROR_CODE_X")
        assertTrue(withError.startsWith("خطای جاری:"))
        assertTrue(withError.contains("ERROR_CODE_X"))
        assertTrue(withError.endsWith("LOG"))
    }

    @Test fun logShareTelegramPick() {
        assertEquals("org.telegram.messenger",
            LogShare.pickTelegram(setOf("org.thunderdog.challegram", "org.telegram.messenger")))
        assertEquals("org.telegram.messenger.web",
            LogShare.pickTelegram(setOf("org.telegram.messenger.web")))
        assertEquals("org.thunderdog.challegram",
            LogShare.pickTelegram(setOf("org.thunderdog.challegram", "com.example.other")))
        assertNull(LogShare.pickTelegram(emptySet()))
        assertNull(LogShare.pickTelegram(setOf("com.whatsapp")))
        assertEquals("لاگ Vivlume", LogShare.CAPTION)
        assertEquals("text/plain", LogShare.MIME)
    }

    @Test fun logShareButtonTranslation() {
        val before = L10n.lang
        try {
            L10n.lang = L10n.FA
            assertEquals("ارسال لاگ به سازنده", L10n.t("ارسال لاگ به سازنده"))
            L10n.lang = L10n.EN
            assertEquals("Send log to the developer", L10n.t("ارسال لاگ به سازنده"))
            assertEquals("Pick the developer’s chat and tap send",
                L10n.t("چت سازنده رو انتخاب کن و ارسال رو بزن"))
        } finally {
            L10n.lang = before
        }
    }

    // نسخهٔ ۱٫۶٫۲: کامل‌بودن ترجمهٔ انگلیسی (سورت، توضیحات و پیام‌ها)
    @Test fun englishLocalizationCompleteness() {
        val before = L10n.lang
        try {
            L10n.lang = L10n.EN
            val fa = Regex("[\u0600-\u06FF]")
            // گزینه‌های سورت، هم تکی و هم در متن ترکیبی وضعیت صفحهٔ اصلی
            for (name in VideoSort.namesFa) {
                assertFalse("sort name not translated: $name", fa.containsMatchIn(L10n.t(name)))
                assertFalse("sort status not translated: $name",
                    fa.containsMatchIn(L10n.t("29 ویدیو روی گوشی • سورت: " + L10n.t(name))))
                assertFalse("sort fragment not translated: $name",
                    fa.containsMatchIn(L10n.t("29 ویدیو روی گوشی • سورت: $name")))
            }
            // توضیحات و متن‌های راهنما
            val descriptions = listOf(
                "لینک مستقیم ویدیو یا جریان زنده را وارد کن؛ MP4/WebM و HLS ‏(.m3u8) و DASH ‏(.mpd) پشتیبانی می‌شوند.",
                "مثبت یعنی صدا دیرتر از تصویر پخش شود؛ منفی یعنی صدا جلو بیفتد. هر قدم ۱۰۰ میلی‌ثانیه است.",
                "پیش‌نمایش زنده است؛ برای ذخیره و اعمال نهایی دکمهٔ «اعمال» را بزن. اگه بدون اعمال ببندی، تغییرات برمی‌گردد.",
                "پریست‌های Clipabay با مجوز CC0 (مالکیت عمومی) از clipabay.com/free-luts آمده‌اند؛ بقیهٔ پریست‌ها ساختهٔ خود برنامه‌اند.",
                "دیکدر نرم‌افزاری وقتی به کار می‌آید که گوشی کدک جریان را سخت‌افزاری پخش نمی‌کند؛ ممکن است باتری بیشتری مصرف کند.",
                "سرعت و نسبت تصویر انتخابی داخل پلیر هم ذخیره می‌شود و پخش بعدی با همان شروع می‌شود.",
                "اگه خطایی دیدی، با «ارسال لاگ به سازنده» لاگ کامل به‌صورت فایل به تلگرام می‌رود؛ فقط چت سازنده رو انتخاب کن و ارسال رو بزن تا دقیق پیداش کنیم.",
                "بدون اجازه، فهرست ویدیوهای گوشی نشون داده نمی‌شه؛ با دکمهٔ زیر فایلت رو باز کن.",
                "روی گوشی ویدیویی پیدا نکردیم؛ با دکمهٔ زیر از هر پوشه‌ای فایل باز کن.",
                "خالی بگذار تا پیش‌فرض پلیر استفاده شود",
                "برای بازنشانی روی مقدار بزن",
                "هیچ پالت رنگی اعمال نمی‌شود.",
                "یک فایل .cube از گوشی انتخاب کن."
            )
            for (d in descriptions)
                assertFalse("description not translated: $d", fa.containsMatchIn(L10n.t(d)))
            // پیام‌های ترکیبی LUT و خطاها
            assertFalse(fa.containsMatchIn(
                L10n.t("LUT «test.cube» در پیش‌نمایش آمد؛ برای نهایی‌شدن «اعمال» را بزن")))
            assertFalse(fa.containsMatchIn(
                L10n.t("LUT «test.cube» اعمال شد (اندازه 33)")))
            assertEquals("Could not read the file", L10n.t("فایل خوانده نشد"))
            assertFalse(fa.containsMatchIn(L10n.t("فایل LUT ناقص است: 10 ردیف از 35937")))
            assertEquals("Direct • https://x", L10n.t("مستقیم") + " • https://x")
            assertEquals("Video layout", L10n.t("چینش ویدیوها"))
        } finally {
            L10n.lang = before
        }
    }

    // نسخهٔ ۱٫۷ و بازآرایی ۱٫۷٫۲: دستهٔ «پخش» با زیربخش‌های زیرنویس/صدا/تصویر
    @Test fun settingsNavStructure() {
        val ids = SettingsNav.categories.map { it.id }
        assertEquals(7, ids.size) // ۱٫۱۴٫۰: دستهٔ دستیار هوش مصنوعی اضافه شد
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(SettingsNav.ABOUT, ids.last())
        assertTrue(SettingsNav.PLAYBACK in ids)
        // ۱٫۸٫۶: «شخصی‌سازی محیط پلیر» با «پخش» ادغام شد؛ دستهٔ سطح بالا نیست
        assertFalse(SettingsNav.PLAYER in ids)
        assertEquals(SettingsNav.PLAYBACK, SettingsNav.parentOf(SettingsNav.PLAYER))
        assertEquals(SettingsNav.playerSection, SettingsNav.category(SettingsNav.PLAYER))
        // زیرنویس/صدا/تصویر دیگر دستهٔ سطح بالا نیستند؛ زیر «پخش»‌اند
        val sectionIds = SettingsNav.playbackSections.map { it.id }
        assertEquals(
            listOf(SettingsNav.SUBTITLE, SettingsNav.AUDIO, SettingsNav.PICTURE), sectionIds)
        for (id in sectionIds) {
            assertFalse(id in ids)
            assertEquals(SettingsNav.PLAYBACK, SettingsNav.parentOf(id))
        }
        assertEquals(null, SettingsNav.parentOf(SettingsNav.PLAYBACK))
        for (cat in SettingsNav.categories + SettingsNav.playbackSections) {
            assertTrue(cat.titleFa.isNotEmpty())
            assertTrue(cat.subtitleFa.isNotEmpty())
            assertEquals(cat, SettingsNav.category(cat.id))
        }
        assertEquals("نسخهٔ 1.8.8 (24)", SettingsNav.versionLabel("1.8.8", 24))
        val before = L10n.lang
        try {
            L10n.lang = L10n.EN
            val fa = Regex("[\u0600-\u06FF]")
            assertEquals("Playback", L10n.t("پخش"))
            for (cat in SettingsNav.categories + SettingsNav.playbackSections) {
                assertFalse("category title not translated: ${cat.titleFa}",
                    fa.containsMatchIn(L10n.t(cat.titleFa)))
                assertFalse("category subtitle not translated: ${cat.subtitleFa}",
                    fa.containsMatchIn(L10n.t(cat.subtitleFa)))
            }
            assertFalse(fa.containsMatchIn(L10n.t(SettingsNav.versionLabel("1.8.8", 24))))
            assertFalse(fa.containsMatchIn(L10n.t("دربارهٔ برنامه")))
            assertFalse(fa.containsMatchIn(L10n.t("مجوزها")))
        } finally {
            L10n.lang = before
        }
    }

    // نسخهٔ ۱٫۸ آزمایشی: نشانه‌های طراحی WinUI 3
    @Test fun winUiDesignTokens() {
        assertEquals(8f, WinUi.CARD_RADIUS, 0f)
        assertEquals(6f, WinUi.CONTROL_RADIUS, 0f)
        assertEquals(12f, WinUi.SHEET_RADIUS, 0f)
        // شعاع‌های بزرگ قدیمی کارت‌ها به ۸ محدود می‌شوند
        assertEquals(8f, WinUi.radiusFor(20f), 0f)
        assertEquals(8f, WinUi.radiusFor(26f), 0f)
        assertEquals(6f, WinUi.radiusFor(6f), 0f)
        assertEquals(12f, WinUi.radiusFor(12f), 0f)
        // دایره/قرص واقعی (نشان مدت، سواچ رنگ) دست نمی‌خورد
        assertEquals(999f, WinUi.radiusFor(999f), 0f)
        val before = L10n.lang
        try {
            L10n.lang = L10n.EN
            val fa = Regex("[\u0600-\u06FF]")
            assertFalse(fa.containsMatchIn(L10n.t(
                "نسخهٔ ۱٫۸٫۷: دیزاین جدید نوار پایین پلیر؛ آیکون یکی‌شدهٔ زیرنویس و صدا حذف شد و در نوار فقط دکمهٔ زیرنویس با آیکون کلاسیک و واضح CC هست، کنار تنظیم تصویر و تمام‌صفحه. ترک صدا و تأخیرش حذف نشده و داخل شیت زیرنویس با بخش جدا و در منوی تنظیمات پلیر در دسترس است؛ همهٔ ویژگی‌ها حفظ شده‌اند.")))
        } finally { L10n.lang = before }
    }

    // نسخهٔ ۱٫۸٫۱: تشخیص تغییر تم برای تازه‌سازی صفحهٔ اصلی در بازگشت از تنظیمات
    @Test fun themeSignatureRefreshDetection() {
        val built = ThemeSignature("sunset_coral", AppTheme.MODE_DARK, true, "en")
        // بدون تغییر: بازسازی لازم نیست (جلوگیری از حلقهٔ recreate)
        assertFalse(AppTheme.needsRefresh(built, built.copy()))
        // هنوز ساخته نشده: بازسازی لازم نیست
        assertFalse(AppTheme.needsRefresh(null, built))
        // تغییر پالت (گزارش مرتضی: سبز سیدی و شاموتی ← بنفش نیمه‌شب)
        assertTrue(AppTheme.needsRefresh(built, built.copy(paletteId = "midnight_violet")))
        // تغییر حالت شب/روز و حالت سیستم با شب/روز حل‌شدهٔ متفاوت
        assertTrue(AppTheme.needsRefresh(built,
            built.copy(themeMode = AppTheme.MODE_LIGHT, isDark = false)))
        assertTrue(AppTheme.needsRefresh(
            built.copy(themeMode = AppTheme.MODE_SYSTEM),
            built.copy(themeMode = AppTheme.MODE_SYSTEM, isDark = false)))
        // تغییر زبان هم صفحهٔ اصلی را تازه می‌کند
        assertTrue(AppTheme.needsRefresh(built, built.copy(language = "fa")))
    }
    // نسخهٔ ۱٫۸٫۲: عرض نوارهای پلیر با قاب واقعی ویدیو (اسکرین‌شات مرتضی:
    // ویدیوی ۴:۳ روی صفحهٔ عریض، نوارها نباید روی نوار سیاه کش بیایند)
    @Test fun overlayBarWidthMatchesVideoFrame() {
        // صفحهٔ ۲۴۰۰×۱۰۸۰، ویدیوی ۴:۳ برازش‌شده ۱۴۴۰ عرض، حاشیه ۳۶، حداقل ۱۲۶۰
        assertEquals(1440 - 72, AspectMath.overlayBarWidth(2400, 1440, 1f, 36, 1260))
        // حالت پرکردن: مقیاس بزرگ، نوار عرض کامل صفحه منهای حاشیه
        assertEquals(2400 - 72, AspectMath.overlayBarWidth(2400, 1440, 1.67f, 36, 1260))
        // ویدیوی خیلی باریک: نوار دست‌کم حداقل می‌ماند تا دکمه‌ها جا شوند
        assertEquals(1260, AspectMath.overlayBarWidth(2400, 608, 1f, 36, 1260))
        // صفحهٔ کوچک‌تر از حداقل: نوار از صفحه پهن‌تر نمی‌شود
        assertEquals(1080 - 72, AspectMath.overlayBarWidth(1080, 608, 1f, 36, 1260))
        // ورودی نامعتبر: عرض کامل منهای حاشیه / صفر
        assertEquals(2400 - 72, AspectMath.overlayBarWidth(2400, 0, 1f, 36, 1260))
        assertEquals(0, AspectMath.overlayBarWidth(0, 1440, 1f, 36, 1260))
    }

    // نسخهٔ ۱٫۸٫۷: در نوار پایین فقط زیرنویس هست؛ صدا داخل شیت
    // زیرنویس (بخش «ترک صدا») و منوی تنظیمات پخش در دسترس است
    @Test fun subtitleOnlyPlayerBarLabels() {
        val before = L10n.lang
        try {
            L10n.lang = L10n.FA
            assertEquals("زیرنویس", L10n.t("زیرنویس"))
            assertEquals("تنظیم تصویر", L10n.t("تنظیم تصویر"))
            assertEquals("ترک صدا و تأخیر صدا", L10n.t("ترک صدا و تأخیر صدا"))
            L10n.lang = L10n.EN
            assertEquals("Subtitles", L10n.t("زیرنویس"))
            assertEquals("Picture adjustment", L10n.t("تنظیم تصویر"))
            assertEquals("Audio track & delay", L10n.t("ترک صدا و تأخیر صدا"))
            val fa = Regex("[\u0600-\u06FF]")
            assertFalse(fa.containsMatchIn(L10n.t("زیرنویس")))
            assertFalse(fa.containsMatchIn(L10n.t("تنظیم تصویر")))
            assertFalse(fa.containsMatchIn(L10n.t("ترک صدا و تأخیر صدا")))
        } finally { L10n.lang = before }
    }

    // نسخهٔ ۱٫۸٫۵: مقیاس تایپوگرافی یکدست + برچسب الصاق از کلیپ‌بورد
    @Test fun typographyScaleAndClipboardLabel() {
        // پله‌ها مرتب و صعودی‌اند
        assertEquals(TypeScale.steps.sorted(), TypeScale.steps)
        assertEquals(TypeScale.steps.size, TypeScale.steps.toSet().size)
        // اندازه‌های نیم‌پله‌ای قدیمی روی پلهٔ نزدیک می‌نشینند
        assertEquals(14f, TypeScale.snap(14.5f), 0f)
        assertEquals(15f, TypeScale.snap(15.5f), 0f)
        assertEquals(13f, TypeScale.snap(13.5f), 0f)
        assertEquals(12f, TypeScale.snap(12.5f), 0f)
        assertEquals(20f, TypeScale.snap(21f), 0f)
        assertEquals(24f, TypeScale.snap(26f), 0f)
        // هر اندازهٔ درخواستی روی یکی از پله‌هاست
        for (size in listOf(11f, 11.5f, 12f, 13f, 14f, 15f, 16f, 16.5f, 17f, 18f, 19f, 22f, 26f)) {
            assertTrue("$size not on scale", TypeScale.snap(size) in TypeScale.steps)
        }
        // فاصلهٔ خط فارسی: متن معمولی بازتر از عنوان بزرگ
        assertTrue(TypeScale.lineSpacing(14f) > TypeScale.lineSpacing(24f))
        val before = L10n.lang
        try {
            L10n.lang = L10n.EN
            assertEquals("Paste from clipboard", L10n.t("الصاق از کلیپ‌بورد"))
            assertEquals("Clipboard is empty", L10n.t("کلیپ‌بورد خالی است"))
        } finally { L10n.lang = before }
    }

    // نسخهٔ ۱٫۸٫۹: خواندن LUT بدون Regex برای هر خط
    @Test fun lutSplitWhitespaceAndLargeCube() {
        assertEquals(listOf("0.1", "0.2", "0.3"), LutParser.splitWhitespace("  0.1\t0.2   0.3 "))
        assertEquals(listOf("LUT_3D_SIZE", "33"), LutParser.splitWhitespace("LUT_3D_SIZE 33"))
        assertEquals(emptyList<String>(), LutParser.splitWhitespace("   "))
        // فایل بزرگ ۳۳×۳۳×۳۳ (۳۵۹۳۷ ردیف، حدود ۱ مگابایت) درست خوانده شود
        val n = 33
        val sb = StringBuilder("TITLE \"big\"\nLUT_3D_SIZE $n\n")
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            sb.append(r / (n - 1f)).append(' ')
                .append(g / (n - 1f)).append(' ')
                .append(b / (n - 1f)).append('\n')
        }
        val lut = LutParser.parse(sb.toString())
        assertEquals(n, lut.size)
        assertEquals(0xFF000000.toInt(), lut.cube[0][0][0])
        assertEquals(0xFFFFFFFF.toInt(), lut.cube[n - 1][n - 1][n - 1])
        assertEquals(0xFFFF0000.toInt(), lut.cube[n - 1][0][0])
    }

    // نسخهٔ ۱٫۸٫۹: strings.xml و values-en با نقشهٔ ترجمه هماهنگ باشند
    @Test fun stringsXmlCompleteness() {
        fun findRes(relative: String): java.io.File {
            val candidates = listOf(
                "app/src/main/res/$relative",
                "src/main/res/$relative",
                "../app/src/main/res/$relative"
            )
            return candidates.map { java.io.File(it) }.firstOrNull { it.exists() }
                ?: throw AssertionError("strings file not found: $relative")
        }
        fun parseStrings(file: java.io.File): Map<String, String> {
            val text = file.readText()
            val regex = Regex(
                "<string name=\"(str_[0-9a-f]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            return regex.findAll(text).associate { m ->
                var value = m.groupValues[2]
                if (value.startsWith("\"") && value.endsWith("\"") && value.length >= 2)
                    value = value.substring(1, value.length - 1)
                value = value.replace("\\n", "\n").replace("\\'", "'")
                    .replace("\\\"", "\"").replace("&lt;", "<").replace("&gt;", ">")
                    .replace("&amp;", "&")
                m.groupValues[1] to value
            }
        }
        val fa = parseStrings(findRes("values/strings.xml"))
        val en = parseStrings(findRes("values-en/strings.xml"))
        assertEquals("fa/en string keys differ", fa.keys, en.keys)
        assertTrue("blank English string", en.values.none { it.isBlank() })
        assertEquals("strings.xml fa set differs from L10n map",
            L10n.exactEntries().keys, fa.values.toSet())
        for ((key, faText) in fa) {
            assertEquals("translation mismatch for $faText",
                L10n.exactEntries()[faText], en[key])
        }
    }

    // 0.0.31: تب‌های تنظیم تصویر؛ هر کنترل دقیقاً در یک تب و چیدمان افقی
    @Test fun pictureTabsMappingAndLayout() {
        assertEquals(listOf("رنگ و LUT", "تیزی و حرکت", "نسبت تصویر"), PictureTabs.TITLES)
        val all = (0 until PictureTabs.TAB_COUNT).flatMap { PictureTabs.controlsIn(it) }
        assertEquals(PictureTabs.Control.values().toSet(), all.toSet())
        assertEquals(all.size, all.toSet().size)
        assertEquals(PictureTabs.COLOR_LUT, PictureTabs.tabFor(PictureTabs.Control.LUT_IMPORT))
        assertEquals(PictureTabs.SHARPEN_MOTION, PictureTabs.tabFor(PictureTabs.Control.MOTION_MODE))
        assertEquals(PictureTabs.ASPECT, PictureTabs.tabFor(PictureTabs.Control.ASPECT_MODE))
        assertEquals(0, PictureTabs.validTab(-3))
        assertEquals(2, PictureTabs.validTab(9))
        assertTrue(PictureTabs.isLandscape(800, 360))
        assertFalse(PictureTabs.isLandscape(360, 800))
        // افقی دوستونه تا اسکرول لازم نشود؛ عمودی تک‌ستونه
        assertEquals(2, PictureTabs.columns(PictureTabs.COLOR_LUT, landscape = true))
        assertEquals(2, PictureTabs.columns(PictureTabs.SHARPEN_MOTION, landscape = true))
        assertEquals(1, PictureTabs.columns(PictureTabs.COLOR_LUT, landscape = false))
        assertEquals(4, PictureTabs.aspectColumns(landscape = true))
        assertEquals(3, PictureTabs.aspectColumns(landscape = false))
        assertTrue(PictureTabs.contentMaxFraction(true) > PictureTabs.contentMaxFraction(false))
        // 0.0.32: مجموع شیت افقی (سربرگ+فوتر+اسکرول+فاصلهٔ بالا) از
        // ارتفاع صفحه بیشتر نمی‌شود تا فوتر بریده نشود؛ با فونت بزرگ
        // کروم بلندتر و سقف اسکرول کوتاه‌تر می‌شود
        for ((screen, chrome) in listOf(1080 to 330, 1080 to 420, 720 to 300, 1440 to 380)) {
            val cap = PictureTabs.sheetScrollMaxPx(screen, chrome, topGapPx = 30, minPx = 216)
            assertTrue("screen=$screen chrome=$chrome cap=$cap",
                chrome + cap + 30 <= screen)
        }
        assertEquals(720, PictureTabs.sheetScrollMaxPx(1080, 330, 30, 216))
        // کروم افراطی: کف سقف اسکرول صفر نمی‌شود و محتوا اسکرول می‌شود
        assertEquals(216, PictureTabs.sheetScrollMaxPx(720, 900, 30, 216))
        // 0.0.33: اسکیل اجزا کوچک‌تر از 0.0.32 و فاصله‌ها بیشتر؛
        // هدف لمسی دکمه‌ها دست‌کم ۴۰dp می‌ماند
        val land = PictureTabs.scale(landscape = true)
        val port = PictureTabs.scale(landscape = false)
        assertTrue(land.titleSp < 14f && port.titleSp < 15f)
        assertTrue(land.sliderDp < 30f && port.sliderDp < 46f)
        assertTrue(land.aspectCardDp < 52f && port.aspectCardDp < 68f)
        assertTrue(land.cardGapDp > 8f && land.columnGapDp > 18f)
        assertTrue(land.buttonMinDp >= 40f && port.buttonMinDp >= 40f)
        assertTrue(land.buttonSp < 14f && land.tabSp < 13.5f)
        assertEquals(7, PictureTabs.ASPECT_MODE_COUNT)
        assertEquals(6, PictureTabs.validAspectMode(99))
        assertEquals(0, PictureTabs.validAspectMode(-1))
        // لغزش تب در RTL و LTR قرینه است و تب یکسان لغزش ندارد
        assertEquals(0f, PictureTabs.slideFromXDp(1, 1, rtl = true))
        assertEquals(-PictureTabs.slideFromXDp(0, 1, rtl = false),
            PictureTabs.slideFromXDp(0, 1, rtl = true))
        // عنوان تب‌ها در حالت انگلیسی فارسی نمی‌ماند
        val prev = L10n.lang
        try {
            L10n.lang = L10n.EN
            assertEquals("Color & LUT", L10n.t("رنگ و LUT"))
            assertEquals("Sharpness & motion", L10n.t("تیزی و حرکت"))
            assertEquals("Aspect ratio", L10n.t("نسبت تصویر"))
        } finally { L10n.lang = prev }
    }

    // 0.0.31: کنتراست تب‌های تنظیم تصویر در هر ۷ پالت، روشن و تیره
    @Test fun pictureTabContrastAllPalettes() {
        for (spec in Palettes.all) for (dark in listOf(true, false)) {
            val c = PictureTabs.colors(spec, dark)
            assertTrue("${spec.id} dark=$dark activeText ${Contrast.ratio(c.activeText, c.activeBg)}",
                Contrast.ratio(c.activeText, c.activeBg) >= 4.5)
            assertTrue("${spec.id} dark=$dark activeIcon ${Contrast.ratio(c.activeIcon, c.activeBg)}",
                Contrast.ratio(c.activeIcon, c.activeBg) >= 3.0)
            assertTrue("${spec.id} dark=$dark inactiveText ${Contrast.ratio(c.inactiveText, c.panelBg)}",
                Contrast.ratio(c.inactiveText, c.panelBg) >= 4.5)
            assertTrue("${spec.id} dark=$dark inactiveIcon ${Contrast.ratio(c.inactiveIcon, c.panelBg)}",
                Contrast.ratio(c.inactiveIcon, c.panelBg) >= 3.0)
        }
    }

    // نسخهٔ ۱٫۸٫۹: کلید کش بندانگشتی و شناسهٔ پایدار آیتم‌های خانه
    @Test fun thumbCacheKeyAndHomeItemIds() {
        val uri = "content://media/external/video/media/42"
        assertEquals("$uri|400x225", Thumbs.cacheKey(uri, 400, 225))
        assertNotEquals(Thumbs.cacheKey(uri, 400, 225), Thumbs.cacheKey(uri, 200, 200))
        assertEquals("folder:Movies", HomeItem.FolderRow("Movies", 2, 10).stableId)
        assertNotEquals(HomeItem.Hero.stableId, HomeItem.Tabs(0).stableId)
    }

    // نسخهٔ ۱٫۹٫۰: ترکیب زنجیره با CAS (آخرین حلقه، فقط وقتی روشن است)
    @Test fun casEffectChainComposition() {
        val casOnly = EffectChain.compose(0f, 0f, 0f, lutActive = false, casActive = true)
        assertTrue(casOnly.includeCas)
        assertFalse(casOnly.includeMatrix)
        assertFalse(casOnly.isEmpty)
        assertEquals("شارپنینگ CAS", casOnly.describeFa())
        val all = EffectChain.compose(10f, 0f, 0f, lutActive = true, casActive = true)
        assertEquals("ماتریس رنگ + LUT + شارپنینگ CAS", all.describeFa())
        val off = EffectChain.compose(0f, 0f, 0f, lutActive = false, casActive = false)
        assertTrue(off.isEmpty)
    }

    // نرم‌سازی حرکت Optical Flow (۷ دی ۱۴۰۵): ترکیب زنجیره و تشخیص seek
    @Test fun opticalFlowEffectChainComposition() {
        val flowOnly = EffectChain.compose(0f, 0f, 0f, lutActive = false,
            casActive = false, opticalFlowActive = true)
        assertTrue(flowOnly.includeOpticalFlow)
        assertFalse(flowOnly.isEmpty)
        assertEquals("نرم‌سازی حرکت", flowOnly.describeFa())
        val all = EffectChain.compose(10f, 0f, 0f, lutActive = true,
            casActive = true, opticalFlowActive = true)
        assertEquals("ماتریس رنگ + LUT + شارپنینگ CAS + نرم‌سازی حرکت", all.describeFa())
        val off = EffectChain.compose(0f, 0f, 0f, lutActive = false,
            casActive = false, opticalFlowActive = false)
        assertTrue(off.isEmpty)
        // فریم عادی بعدی seek نیست؛ پرش بزرگ و برگشت به عقب هست
        assertFalse(MutableOpticalFlow.isSeekJump(1_000_000L, 1_033_000L))
        assertFalse(MutableOpticalFlow.isSeekJump(-1L, 5_000_000L))
        assertTrue(MutableOpticalFlow.isSeekJump(1_000_000L, 3_000_000L))
        assertTrue(MutableOpticalFlow.isSeekJump(3_000_000L, 1_000_000L))
    }

    // نسخهٔ ۱٫۹٫۰: رمزنگاری گاوصندوق (PBKDF2 + AES-256-GCM تکه‌ای)
    @Test fun vaultCryptoRoundTrip() {
        assertTrue(VaultCrypto.isValidPin("123456"))
        assertFalse(VaultCrypto.isValidPin("12345"))
        assertFalse(VaultCrypto.isValidPin("12345a"))
        val salt = VaultCrypto.randomBytes(VaultCrypto.SALT_BYTES)
        val kek = VaultCrypto.deriveKey("123456".toCharArray(), salt, 10_000)
        val master = VaultCrypto.newMasterKey()
        val wrapped = VaultCrypto.wrapKey(kek, master)
        assertArrayEquals(master, VaultCrypto.unwrapKey(kek, wrapped.iv, wrapped.ciphertext))
        // پین اشتباه نباید کلید را باز کند
        val wrongKek = VaultCrypto.deriveKey("654321".toCharArray(), salt, 10_000)
        try {
            VaultCrypto.unwrapKey(wrongKek, wrapped.iv, wrapped.ciphertext)
            fail("wrong PIN must not unwrap")
        } catch (e: Exception) { /* مورد انتظار */ }
        // رفت‌وبرگشت تکه با AAD و تشخیص دست‌کاری
        val key = VaultCrypto.masterKeySpec(master)
        val plain = ByteArray(100_000) { (it % 251).toByte() }
        val aad = VaultFormat.chunkAad("item-1", 3)
        val sealed = VaultCrypto.encryptChunk(key, plain, aad)
        assertArrayEquals(plain, VaultCrypto.decryptChunk(key, sealed.iv, sealed.ciphertext, aad))
        val tampered = sealed.ciphertext.copyOf().also { it[0] = (it[0] + 1).toByte() }
        try {
            VaultCrypto.decryptChunk(key, sealed.iv, tampered, aad)
            fail("tampered chunk must fail authentication")
        } catch (e: Exception) { /* مورد انتظار */ }
    }

    @Test fun vaultFormatAndLockout() {
        val chunk = 1024 * 1024
        assertEquals(0L, VaultFormat.chunkCount(0, chunk))
        assertEquals(1L, VaultFormat.chunkCount(1, chunk))
        assertEquals(3L, VaultFormat.chunkCount(2L * chunk + 5, chunk))
        assertEquals(5, VaultFormat.plainChunkLength(2, chunk, 2L * chunk + 5))
        assertTrue(VaultFormat.storedChunkOffset(1, chunk) > VaultFormat.storedChunkOffset(0, chunk))
        assertEquals(0L, VaultCrypto.lockoutMsFor(2))
        assertTrue(VaultCrypto.lockoutMsFor(3) > 0)
        assertTrue(VaultCrypto.lockoutMsFor(6) > VaultCrypto.lockoutMsFor(3))
        assertTrue(VaultCrypto.lockoutMsFor(50) <= 10 * 60_000L)
    }

    // نسخهٔ ۱٫۹٫۰: کمک‌های مدیریت فایل
    @Test fun fileOpsHelpers() {
        assertEquals("film.2024" to ".mp4", FileOps.splitName("film.2024.mp4"))
        assertEquals("noext" to "", FileOps.splitName("noext"))
        assertEquals(".hidden" to "", FileOps.splitName(".hidden"))
        assertTrue(FileOps.formatSize(0).contains("0"))
        assertTrue(FileOps.formatSize(5L * 1024 * 1024).contains("5"))
    }

    // نسخهٔ ۱٫۹٫۲: ادامهٔ پخش فقط با قصد کاربر و حالت معتبر
    @Test fun playbackResumeLogic() {
        assertTrue(PlaybackResume.shouldResume(true, 3, false))   // READY
        assertTrue(PlaybackResume.shouldResume(true, 2, false))   // BUFFERING
        assertFalse(PlaybackResume.shouldResume(false, 3, false)) // کاربر مکث کرده
        assertFalse(PlaybackResume.shouldResume(true, 4, false))  // ENDED
        assertFalse(PlaybackResume.shouldResume(true, 1, false))  // IDLE
        assertFalse(PlaybackResume.shouldResume(true, 3, true))   // در حال خروج
    }

    // نسخهٔ ۱٫۹٫۲: inset صفر روی MIUI با منبع سیستم جبران می‌شود
    @Test fun insetsFallbackLogic() {
        assertEquals(120, InsetsMath.effectiveBarPx(120, true, 132))
        assertEquals(132, InsetsMath.effectiveBarPx(0, true, 132))
        assertEquals(0, InsetsMath.effectiveBarPx(0, false, 132))
        assertEquals(0, InsetsMath.effectiveBarPx(0, true, 0))
    }

    // نسخهٔ ۱٫۱۰٫۰: خوانایی نوشته‌های نوار مدیریت در هر پالت و حالت
    @Test fun manageBarLabelContrastAllPalettes() {
        for (spec in Palettes.all) for (dark in listOf(true, false)) {
            val c = ManageBarPalette.forSpec(spec, dark)
            assertTrue("${spec.id} dark=$dark label ${Contrast.ratio(c.label, c.barBg)}",
                Contrast.ratio(c.label, c.barBg) >= 4.5)
            assertTrue("${spec.id} dark=$dark danger",
                Contrast.ratio(c.danger, c.barBg) >= 4.5)
            assertTrue("${spec.id} dark=$dark primary",
                Contrast.ratio(c.primaryLabel, c.primaryCapsule) >= 4.5)
        }
        assertTrue(Contrast.ratio(0xFFFFFFFF.toInt(), 0xFF000000.toInt()) > 20.0)
    }

    // نسخهٔ ۱٫۱۲٫۰: توکن و کنتراست هر سه سبک رابط کاربری
    @Test fun uiStyleTokensAndContrast() {
        assertEquals(UiStyle.WINUI, UiStyles.fromId("winui"))
        assertEquals(UiStyle.PIXEL, UiStyles.fromId("pixel"))
        assertEquals(UiStyle.GLASS, UiStyles.fromId("glass"))
        assertEquals(UiStyle.WINUI, UiStyles.fromId("unknown"))
        assertTrue(UiStyles.cardRadius(UiStyle.PIXEL) > UiStyles.cardRadius(UiStyle.WINUI))
        assertTrue(UiStyles.sheetRadius(UiStyle.GLASS) > UiStyles.sheetRadius(UiStyle.WINUI))
        assertTrue(UiStyles.glassAlpha(UiStyle.GLASS) < UiStyles.glassAlpha(UiStyle.PIXEL))
        // ۱٫۱۳٫۰: بلور شیشهٔ مایع از بقیهٔ سبک‌ها قوی‌تر است
        assertTrue(UiStyles.blurRadiusDp(UiStyle.GLASS) > UiStyles.blurRadiusDp(UiStyle.WINUI))
        assertTrue(UiStyles.blurRadiusDp(UiStyle.GLASS) >= 90f)
        val before = UiStyles.current
        try {
            UiStyles.current = UiStyle.PIXEL
            assertEquals(999f, WinUi.radiusFor(6f), 0f)
            assertEquals(24f, WinUi.radiusFor(8f), 0f)
            UiStyles.current = UiStyle.GLASS
            assertEquals(26f, WinUi.radiusFor(12f), 0f)
            UiStyles.current = UiStyle.WINUI
            assertEquals(8f, WinUi.radiusFor(20f), 0f)
        } finally { UiStyles.current = before }
        for (spec in Palettes.all) for (dark in listOf(true, false))
            for (style in UiStyle.values()) {
                val c = ManageBarPalette.forSpec(spec, dark, style)
                assertTrue("${spec.id} $style dark=$dark",
                    Contrast.ratio(c.label, c.barBg) >= 4.5 &&
                    Contrast.ratio(c.danger, c.barBg) >= 4.5 &&
                    Contrast.ratio(c.primaryLabel, c.primaryCapsule) >= 4.5)
            }
        val built = ThemeSignature("morteza", AppTheme.MODE_DARK, true, "fa", "winui")
        assertTrue(AppTheme.needsRefresh(built, built.copy(uiStyle = "pixel")))
    }

    // نسخهٔ ۱٫۱۰٫۰: متن ترانهٔ LRC و سورت موسیقی
    @Test fun lrcParsingAndMusicSort() {
        val lines = Lrc.parse("[00:01.50]خط اول\n[01:02.345]خط دوم\nبدون زمان\n[00:30]وسط")
        assertEquals(3, lines.size)
        assertEquals(1500L, lines[0].timeMs)
        assertEquals(30000L, lines[1].timeMs)
        assertEquals(62345L, lines[2].timeMs)
        assertEquals(-1, Lrc.lineAt(lines, 1000))
        assertEquals(0, Lrc.lineAt(lines, 2000))
        assertEquals(2, Lrc.lineAt(lines, 99999))
        fun song(id: Long, title: String, artist: String, date: Long) =
            Song(id, title, artist, "آلبوم", 1, 1000, 0, date, "/Music/$title.mp3")
        val songs = listOf(song(1, "ب", "x", 10), song(2, "الف", "y", 30), song(3, "ج", "x", 20))
        assertEquals(listOf(2L, 1L, 3L),
            MusicSort.sort(songs, MusicSort.TITLE).map { it.id })
        assertEquals(listOf(2L, 3L, 1L),
            MusicSort.sort(songs, MusicSort.DATE_DESC).map { it.id })
        assertEquals("Music", songs[0].folder)
    }

    // نسخهٔ ۱٫۱۰٫۴: بازهٔ اندازهٔ خودکار متن همیشه min < max (رفع کرش)
    @Test fun autoSizeRangeAlwaysValid() {
        for (maxSp in listOf(8f, 9f, 10f, 10.5f, 11f, 12f, 14f, 15f, 20f, 22f)) {
            val (min, max) = AutoSizeMath.range(maxSp)
            assertTrue("maxSp=$maxSp min=$min max=$max", min < max)
            assertTrue(min >= 8)
        }
        assertEquals(9 to 10, AutoSizeMath.range(10.5f))
        assertEquals(11 to 14, AutoSizeMath.range(14f))
    }

    // نسخهٔ ۱٫۱۰٫۵: کاور کنار فایل آهنگ هم پیدا می‌شود
    @Test fun coverFileCandidates() {
        val c = CoverFiles.candidates("/storage/emulated/0/Music/Album/song.mp3")
        assertEquals("/storage/emulated/0/Music/Album/song.jpg", c.first())
        assertTrue(c.contains("/storage/emulated/0/Music/Album/cover.jpg"))
        assertTrue(c.contains("/storage/emulated/0/Music/Album/folder.png"))
        assertTrue(CoverFiles.candidates("").isEmpty())
        assertTrue(CoverFiles.candidates("song.mp3").isEmpty())
    }

    // نسخهٔ ۱٫۱۰٫۹: کپسول ناوبری همیشه داخل قاب نوار می‌ماند (رفع نوار قرمز بزرگ)
    @Test fun navCapsuleGeometryStaysInsideBar() {
        // RTL: پخش محلی راست، موسیقی وسط، استریم چپ
        assertEquals(696 to 344, NavCapsuleGeometry.segment(1052, 12, 3, 0, rtl = true))
        assertEquals(354 to 342, NavCapsuleGeometry.segment(1052, 12, 3, 1, rtl = true))
        assertEquals(12 to 342, NavCapsuleGeometry.segment(1052, 12, 3, 2, rtl = true))
        // LTR برعکس
        assertEquals(12 to 342, NavCapsuleGeometry.segment(1052, 12, 3, 0, rtl = false))
        assertEquals(696 to 344, NavCapsuleGeometry.segment(1052, 12, 3, 2, rtl = false))
        // دو بخش و حالت‌های لبه‌ای
        for (count in 2..3) for (rtl in listOf(true, false))
            for (i in 0 until count) {
                val (left, width) = NavCapsuleGeometry.segment(997, 12, count, i, rtl)
                assertTrue(left >= 12 && width > 0 && left + width <= 997 - 12)
            }
        assertEquals(12 to 0, NavCapsuleGeometry.segment(0, 12, 3, 1, rtl = true))
        assertEquals(12 to 976, NavCapsuleGeometry.clamp(1000, 12, -500, 5000))
        assertEquals(988 to 0, NavCapsuleGeometry.clamp(1000, 12, 5000, 300))
    }

    @Test fun swipeAndEqBarsMath() {
        // LTR: کشیدن به چپ بعدی، به راست قبلی
        assertEquals(1, SwipeMath.delta(-120f, 10f, 72f, rtl = false))
        assertEquals(-1, SwipeMath.delta(120f, 10f, 72f, rtl = false))
        // RTL برعکس است (زبانه‌ها از راست چیده شده‌اند)
        assertEquals(1, SwipeMath.delta(120f, 10f, 72f, rtl = true))
        assertEquals(-1, SwipeMath.delta(-120f, 10f, 72f, rtl = true))
        // سوایپ کوتاه یا بیشتر عمودی: جابه‌جایی نیست
        assertEquals(0, SwipeMath.delta(-40f, 0f, 72f, rtl = false))
        assertEquals(0, SwipeMath.delta(-120f, 120f, 72f, rtl = false))
        // بستن شیت با کشیدن به پایین
        assertTrue(SwipeMath.sheetDismiss(150f, 800, 110f))
        assertTrue(SwipeMath.sheetDismiss(90f, 300, 110f))
        assertFalse(SwipeMath.sheetDismiss(40f, 800, 110f))
        // ارتفاع میله‌های نشانگر همیشه در بازهٔ امن است
        for (bar in 0..2) {
            var phase = 0f
            while (phase <= 1f) {
                val h = EqBarsMath.height(phase, bar)
                assertTrue(h in 0.25f..1f)
                phase += 0.05f
            }
            assertTrue(EqBarsMath.pausedHeight(bar) in 0.25f..1f)
        }
    }

    @Test fun springMathSettles() {
        assertEquals(0f, SpringMath.settle(0f), 0.001f)
        assertEquals(1f, SpringMath.settle(1f), 0.001f)
        var t=0f; while(t<=1f){ assertTrue(SpringMath.settle(t) in 0f..1.04f); t+=0.02f }
        assertEquals(0L, SpringMath.staggerDelay(0)); assertEquals(238L, SpringMath.staggerDelay(99))
    }

    // نسخهٔ ۱٫۱۳٫۰: دانلود چندرشته‌ای (بخش‌بندی، نام فایل، Range)
    @Test fun downloadSegmentsAndParsing() {
        val segs = DownloadMath.segments(1000, 8)
        assertEquals(8, segs.size)
        assertEquals(0L, segs.first().start)
        assertEquals(999L, segs.last().endInclusive)
        assertEquals(1000L, segs.sumOf { it.length })
        for (i in 1 until segs.size)
            assertEquals(segs[i - 1].endInclusive + 1, segs[i].start)
        assertEquals(10, DownloadMath.segments(10, 16).size)
        assertEquals(8, DownloadMath.chooseConnections(50L * 1024 * 1024, 8, true))
        assertEquals(1, DownloadMath.chooseConnections(50L * 1024 * 1024, 8, false))
        assertEquals(1, DownloadMath.chooseConnections(1024, 16, true))
        assertEquals(1, DownloadMath.chooseConnections(-1, 8, true))
        assertEquals("movie.mp4",
            DownloadMath.fileNameFrom("https://x.com/a/movie.mp4?token=secret"))
        assertEquals("my file.mkv", DownloadMath.fileNameFrom(
            "https://x.com/dl", "attachment; filename=\"my file.mkv\""))
        assertEquals("a_b.mp4", DownloadMath.sanitizeFileName("a/b.mp4"))
        assertEquals(Triple(0L, 99L, 1234L),
            DownloadMath.parseContentRange("bytes 0-99/1234"))
        assertNull(DownloadMath.parseContentRange("garbage"))
        assertTrue(DownloadMath.isAdaptive("https://x.com/a.m3u8"))
        assertTrue(DownloadMath.isAdaptive("https://x.com/a", "application/dash+xml"))
        assertFalse(DownloadMath.isAdaptive("https://x.com/a.mp4", "video/mp4"))
        assertEquals("video/x-matroska", DownloadMath.mimeOf("a.mkv"))
        assertEquals(-1L, DownloadMath.etaSeconds(1000, 0))
        assertFalse(DownloadMath.safeUrlForLog("https://x.com/a.mp4?token=secret")
            .contains("secret"))
        // سقف حجم لاگ آنلاین: انتهای لاگ می‌ماند
        val capped = LogUpload.capText("x".repeat(1000), 100)
        assertTrue(capped.toByteArray(Charsets.UTF_8).size <= 180)
        assertEquals("abc", LogUpload.capText("abc", 100))
        assertTrue(LogUpload.RELAY_URL.startsWith("https://"))
    }

    // نسخهٔ ۱٫۱۴٫۰: دستیار هوش مصنوعی (نام فایل، پروتکل، قالب کلید)
    @Test fun aiFilenameParsing() {
        val movie = AiFilename.parse("Dune.Part.Two.2024.1080p.BluRay.x265.mkv")
        assertEquals("Dune Part Two", movie.title)
        assertEquals(2024, movie.year)
        assertFalse(movie.ambiguous)
        val series = AiFilename.parse("Breaking.Bad.S02E05.720p.WEB-DL.mp4")
        assertEquals("Breaking Bad", series.title)
        assertEquals(2, series.season)
        assertEquals(5, series.episode)
        assertTrue(AiFilename.parse("video.mp4").ambiguous)
        assertTrue(AiFilename.parse("12345.mkv").ambiguous)
        val plain = AiFilename.parse("Interstellar.mkv")
        assertEquals("Interstellar", plain.title)
        assertNull(plain.year)
    }

    @Test fun aiProtocolBuildingAndParsing() {
        val msgs = listOf(AiMessage("system", "sys"), AiMessage("user", "hi"),
            AiMessage("assistant", "hello"), AiMessage("user", "again"))
        val openAi = AiProtocol.requestBody(AiProvider.OPENAI, "gpt-4o-mini", msgs)
        assertTrue(openAi.contains("\"model\":\"gpt-4o-mini\""))
        assertTrue(openAi.contains("\"role\":\"system\""))
        val gemini = AiProtocol.requestBody(AiProvider.GEMINI, "gemini-2.5-flash", msgs)
        assertTrue(gemini.contains("systemInstruction"))
        assertTrue(gemini.contains("\"role\":\"model\""))
        assertEquals("https://api.openai.com/v1/chat/completions",
            AiProtocol.endpoint(AiProvider.OPENAI, "https://api.openai.com/v1/", "m"))
        assertTrue(AiProtocol.endpoint(AiProvider.GEMINI,
            AiProvider.GEMINI.defaultBaseUrl, "gemini-2.5-flash")
            .endsWith("/models/gemini-2.5-flash:generateContent"))
        assertEquals("salam", AiProtocol.parseReply(AiProvider.OPENAI,
            "{\"choices\":[{\"message\":{\"content\":\" salam \"}}]}"))
        assertEquals("salam", AiProtocol.parseReply(AiProvider.GEMINI,
            "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"sa\"},{\"text\":\"lam\"}]}}]}"))
        assertNull(AiProtocol.parseReply(AiProvider.OPENAI, "not json"))
        assertEquals("key", AiProtocol.errorKind(401))
        assertEquals("quota", AiProtocol.errorKind(429))
        assertEquals("server", AiProtocol.errorKind(503))
        // قالب ذخیرهٔ کلید: رفت‌وبرگشت iv/cipher و رد قالب خراب
        val packed = AiKeyStore.pack(byteArrayOf(1, 2, 3), byteArrayOf(4, 5, 6, 7))
        val unpacked = AiKeyStore.unpack(packed)!!
        assertArrayEquals(byteArrayOf(1, 2, 3), unpacked.first)
        assertArrayEquals(byteArrayOf(4, 5, 6, 7), unpacked.second)
        assertNull(AiKeyStore.unpack("garbage"))
        assertEquals(AiProvider.GEMINI, AiProvider.byId("unknown"))
        assertTrue(AiPrompts.movieInfo(AiFilename.parse("Dune.2024.mkv"), true)
            .contains("بدون اسپویل"))
    }

    // نسخهٔ ۱٫۱۴٫۱: فهرست زندهٔ مدل‌ها + ارائه‌دهندهٔ Meta
    @Test fun aiModelListParsing() {
        val gemini = AiProtocol.parseModels(AiProvider.GEMINI,
            "{\"models\":[{\"name\":\"models/gemini-2.5-flash\",\"supportedGenerationMethods\":[\"generateContent\"]}," +
            "{\"name\":\"models/text-embedding-004\",\"supportedGenerationMethods\":[\"embedContent\"]}," +
            "{\"name\":\"models/gemini-2.5-pro\",\"supportedGenerationMethods\":[\"generateContent\",\"countTokens\"]}]}")
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro"), gemini)
        val openAi = AiProtocol.parseModels(AiProvider.OPENAI,
            "{\"data\":[{\"id\":\"gpt-4o-mini\"},{\"id\":\"gpt-4o-audio-preview\"},{\"id\":\"o3-mini\"}," +
            "{\"id\":\"text-embedding-3-small\"},{\"id\":\"whisper-1\"},{\"id\":\"gpt-4o\"}]}")
        assertEquals(listOf("gpt-4o", "gpt-4o-mini", "o3-mini"), openAi)
        val meta = AiProtocol.parseModels(AiProvider.META,
            "{\"data\":[{\"id\":\"muse-spark-1.3\"},{\"id\":\"muse-embedding-1\"}]}")
        assertEquals(listOf("muse-spark-1.3"), meta)
        assertEquals(AiProvider.META, AiProvider.byId("meta"))
        assertEquals("https://api.meta.ai/v1/models",
            AiProtocol.modelsEndpoint(AiProvider.META, AiProvider.META.defaultBaseUrl))
        assertEquals("https://api.meta.ai/v1/chat/completions",
            AiProtocol.endpoint(AiProvider.META, AiProvider.META.defaultBaseUrl, "muse-spark-1.3"))
        assertEquals("bad key",
            AiProtocol.providerErrorMessage("{\"error\":{\"message\":\"bad key\"}}"))
        assertTrue(AiProtocol.parseModels(AiProvider.OPENROUTER, "not json").isEmpty())
    }

    // نسخهٔ ۱٫۱۵٫۰: اسلایدر پارالاکس آلبوم‌ها + کپسول Dynamic Island (Inspora)
    @Test fun parallaxGeometryAndCapsuleState() {
        val center = ParallaxGeometry.transform(0f, animationsOn = true)
        assertEquals(1f, center.scale, 0.001f)
        assertEquals(1f, center.alpha, 0.001f)
        assertEquals(0f, center.translationYDp, 0.001f)
        val side = ParallaxGeometry.transform(1f, animationsOn = true)
        assertTrue(side.scale < center.scale)
        assertTrue(side.alpha < center.alpha)
        assertTrue(side.translationYDp > 0f)
        assertTrue(side.coverShiftDp < 0f)
        val far = ParallaxGeometry.transform(5f, animationsOn = true)
        assertEquals(side.scale, far.scale, 0.001f)
        val off = ParallaxGeometry.transform(1f, animationsOn = false)
        assertEquals(1f, off.scale, 0.001f)
        assertEquals(1f, off.alpha, 0.001f)
        assertEquals(0, ParallaxGeometry.centerIndex(0, 300, 6))
        assertEquals(2, ParallaxGeometry.centerIndex(620, 300, 6))
        assertEquals(5, ParallaxGeometry.centerIndex(99999, 300, 6))
        assertEquals("02 / 06", ParallaxGeometry.indexLabel(1, 6))
        assertEquals("06 / 06", ParallaxGeometry.indexLabel(99, 6))
        assertTrue(CapsuleState.toggle(false))
        assertFalse(CapsuleState.toggle(true))
        assertTrue(CapsuleState.resolve(true, hasSong = true, nowPlayingOpen = false))
        assertFalse(CapsuleState.resolve(true, hasSong = false, nowPlayingOpen = false))
        assertFalse(CapsuleState.resolve(true, hasSong = true, nowPlayingOpen = true))
    }

    @Test fun featuredAlbumsPickOrdering() {
        fun song(id: Long, album: String) =
            Song(id, "t$id", "artist", album, 1, 1000, 0, id, "/Music/$id.mp3")
        val songs = listOf(
            song(1, "کم"), song(2, "کم"),
            song(3, "زیاد"), song(4, "زیاد"), song(5, "زیاد"),
            song(6, "محبوب"), song(7, ""), song(8, "  "))
        val picked = FeaturedAlbums.pick(songs, favoriteIds = setOf(6L), max = 8)
        assertEquals(listOf("زیاد", "محبوب", "کم"), picked.map { it.title })
        assertEquals(2, FeaturedAlbums.pick(songs, emptySet(), max = 2).size)
        assertTrue(FeaturedAlbums.pick(songs, emptySet(), max = 0).isEmpty())
        val favAlbum = picked.first { it.title == "محبوب" }
        assertTrue(FeaturedAlbums.allFavorite(favAlbum, setOf(6L)))
        assertFalse(FeaturedAlbums.allFavorite(favAlbum, emptySet()))
    }

    // نسخهٔ ۱٫۱۵٫۱: جای مینی‌پلیر و کنتراست کپسول در همهٔ پالت‌ها/حالت‌ها
    @Test fun miniPlayerLayoutAndCapsuleContrast() {
        assertTrue(MiniPlayerLayout.BOTTOM_GAP_DP in 8f..12f)
        // نوار پیشرفت: تورفتگی هم‌تراز محتوا و فاصله از لبهٔ پایین
        assertTrue(MiniPlayerLayout.PROGRESS_INSET_DP in 16f..20f)
        assertTrue(MiniPlayerLayout.PROGRESS_BOTTOM_GAP_DP >= 10f)
        assertTrue(MiniPlayerLayout.PROGRESS_THICKNESS_DP in 3f..5f)
        for (spec in Palettes.all) {
            val bg = MiniPlayerLayout.capsuleBg(spec.primary)
            assertTrue(Contrast.ratio(Contrast.ensure(0xFFFFFFFF.toInt(), bg), bg) >= 4.5)
            assertTrue(Contrast.ratio(
                Contrast.ensure(0xFFC7D8DE.toInt(), bg), bg) >= 4.5)
            // برچسب زبانهٔ انتخاب‌شده/نشده در شب و روز
            assertTrue(Contrast.ratio(
                Contrast.ensure(0xFFFFFFFF.toInt(), spec.primary), spec.primary) >= 4.5)
        }
        // هدر تک‌خطی: بازهٔ autosize عنوان همیشه معتبر است
        val (min, max) = AutoSizeMath.range(21f)
        assertTrue(min < max)
    }

    // نسخهٔ ۱٫۱۵٫۲: بلور/شیشهٔ کپسول، شعاع کاور، فاصله‌ها و ناوبری خانه
    @Test fun capsuleGlassCoverRadiusSpacingAndNav() {
        // فاصلهٔ EQ تا دکمهٔ پخش و متن از کاور دست‌کم ۱۰dp است
        assertTrue(MiniPlayerLayout.EQ_GAP_DP >= 10f)
        assertTrue(MiniPlayerLayout.TEXT_GAP_DP >= 10f)
        // شعاع کاور هم‌خانواده با کپسول گرد (حدود یک‌سوم اندازه)
        assertEquals(14f, MiniPlayerLayout.coverRadiusDp(42f), 0.01f)
        assertTrue(MiniPlayerLayout.coverRadiusDp(56f) in 16f..20f)
        assertTrue(MiniPlayerLayout.coverRadiusDp(148f) <= 20f)
        // کنتراست متن روی ته‌رنگ شیشه‌ای در بدترین حالت (روی سفید) و
        // هر سه سبک رابط و هر ۷ پالت دست‌کم ۴٫۵:۱ می‌ماند
        for (style in UiStyle.values()) {
            assertTrue(MiniPlayerLayout.tintAlpha(style) in 0xB0..0xF2)
            for (spec in Palettes.all) {
                val bg = MiniPlayerLayout.effectiveBg(spec.primary, style)
                assertTrue(Contrast.ratio(
                    Contrast.ensure(0xFFFFFFFF.toInt(), bg), bg) >= 4.5)
                assertTrue(Contrast.ratio(
                    Contrast.ensure(0xFFC7D8DE.toInt(), bg), bg) >= 4.5)
            }
        }
        // ناوبری خانه: هر درخواست Local/Stream همیشه به همان بخش می‌رود،
        // از هر بخش فعلی (محلی/استریم/موسیقی) و در هر دو جهت
        for (requested in listOf(LibraryBrowse.TAB_LOCAL, LibraryBrowse.TAB_STREAM)) {
            assertEquals(requested, LibraryBrowse.resolveHomeTab(requested))
        }
        assertEquals(LibraryBrowse.TAB_LOCAL,
            LibraryBrowse.resolveHomeTab(LibraryBrowse.TAB_MUSIC))
    }

    // نسخهٔ ۱٫۱۵٫۳: مینی‌پلیر شناور بدون نوار پس‌زمینه + کش پرامپت AI
    @Test fun floatingMiniScrimAndPromptCaching() {
        // گرادیان پشت کپسول: بالا شفاف، پایین تیره‌تر ولی هرگز جامد نیست
        for (dark in listOf(true, false)) {
            val a = MiniPlayerLayout.scrimAlphas(dark)
            assertEquals(0, a[0])
            assertTrue(a[1] in 1..0x80)
            assertTrue(a[2] > a[1] && a[2] < 0xB0)
        }
        assertTrue(MiniPlayerLayout.SCRIM_TOP_DP >= 40f)
        assertTrue(MiniPlayerLayout.LIST_BOTTOM_PAD_DP >= 88f)
        assertTrue(MiniPlayerLayout.BOTTOM_GAP_DP in 8f..12f)

        val sys = AiPrompts.system(true)
        val msgs = listOf(AiMessage("user", "سؤال اول"),
            AiMessage("system", sys), AiMessage("user", "سؤال متغیر"))
        // OpenRouter: سیستم اول با cache_control، سؤال متغیر آخر
        val or = AiProtocol.requestBody(AiProvider.OPENROUTER, "m", msgs)
        assertTrue(or.indexOf("\"role\":\"system\"") < or.indexOf("سؤال اول"))
        assertTrue(or.contains("\"cache_control\":{\"type\":\"ephemeral\"}"))
        assertTrue(or.lastIndexOf("سؤال متغیر") > or.indexOf("cache_control"))
        // بدون کش: هیچ فیلد کشی نیست (تلاش دوباره)
        val orNo = AiProtocol.requestBody(AiProvider.OPENROUTER, "m", msgs, useCache = false)
        assertFalse(orNo.contains("cache_control"))
        // OpenAI: کلید کش ثابت و سیستم اول؛ بدون cache_control
        val oa = AiProtocol.requestBody(AiProvider.OPENAI, "gpt-4o-mini", msgs)
        assertTrue(oa.contains("\"prompt_cache_key\":\"${AiProtocol.PROMPT_CACHE_KEY}\""))
        assertFalse(oa.contains("cache_control"))
        assertTrue(oa.indexOf("\"role\":\"system\"") < oa.indexOf("سؤال اول"))
        // Meta/سفارشی: هیچ فیلد کش ناشناخته‌ای نیست، فقط پیشوند پایدار
        for (prov in listOf(AiProvider.META, AiProvider.CUSTOM)) {
            val b = AiProtocol.requestBody(prov, "m", msgs)
            assertFalse(b.contains("cache_control"))
            assertFalse(b.contains("prompt_cache_key"))
            assertTrue(b.indexOf("\"role\":\"system\"") < b.indexOf("سؤال اول"))
        }
        // Gemini: systemInstruction قبل از contents (کش ضمنی)
        val ge = AiProtocol.requestBody(AiProvider.GEMINI, "gemini-2.5-flash", msgs)
        assertTrue(ge.indexOf("systemInstruction") < ge.indexOf("\"contents\""))
        assertTrue(ge.indexOf("systemInstruction") < ge.indexOf("سؤال متغیر"))
        // پیشوند ثابت در دو درخواست با سؤال متفاوت بایت‌به‌بایت یکی است
        val b1 = AiProtocol.requestBody(AiProvider.OPENROUTER, "m",
            listOf(AiMessage("system", sys), AiMessage("user", "الف")))
        val b2 = AiProtocol.requestBody(AiProvider.OPENROUTER, "m",
            listOf(AiMessage("system", sys), AiMessage("user", "ب")))
        val prefix = b1.substringBefore("الف")
        assertTrue(b2.startsWith(prefix.dropLast(20)))
        // خطای فیلد کش و خواندن توکن کش از پاسخ‌ها
        assertTrue(AiProtocol.isCacheFieldError(400, "cache_control not supported"))
        assertFalse(AiProtocol.isCacheFieldError(400, "bad model"))
        assertFalse(AiProtocol.isCacheFieldError(401, "cache"))
        assertEquals(128, AiProtocol.parseCachedTokens(
            "{\"usage\":{\"prompt_tokens_details\":{\"cached_tokens\":128}}}"))
        assertEquals(64, AiProtocol.parseCachedTokens(
            "{\"usage\":{\"cache_read_input_tokens\":64}}"))
        assertEquals(32, AiProtocol.parseCachedTokens(
            "{\"usageMetadata\":{\"cachedContentTokenCount\":32}}"))
        assertNull(AiProtocol.parseCachedTokens("{\"usage\":{}}"))
    }

    @Test fun setupWizardStepsAndPermissions() {
        assertEquals(5, SetupWizard.STEP_COUNT)
        assertEquals(0, SetupWizard.clampStep(-3))
        assertEquals(4, SetupWizard.clampStep(99))
        assertEquals(1, SetupWizard.next(0))
        assertEquals(4, SetupWizard.next(4))
        assertEquals(0, SetupWizard.prev(0))
        assertEquals(3, SetupWizard.prev(4))
        assertTrue(SetupWizard.isLast(4)); assertFalse(SetupWizard.isLast(3))
        // حالت اجازه: داده‌شده / نخواسته / ردشده / رد دائمی
        assertEquals(SetupWizard.PermissionState.GRANTED,
            SetupWizard.permissionState(true, true, false))
        assertEquals(SetupWizard.PermissionState.NOT_ASKED,
            SetupWizard.permissionState(false, false, false))
        assertEquals(SetupWizard.PermissionState.DENIED,
            SetupWizard.permissionState(false, true, true))
        assertEquals(SetupWizard.PermissionState.PERMANENTLY_DENIED,
            SetupWizard.permissionState(false, true, false))
        // اجازه‌ها به تفکیک نسخهٔ اندروید
        assertEquals(listOf("android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO"),
            SetupWizard.permissionsForSdk(33))
        assertEquals(listOf("android.permission.READ_EXTERNAL_STORAGE"),
            SetupWizard.permissionsForSdk(31))
    }

    @Test fun sharedCoverTransitionGeometry() {
        // کاور ۴۸dp ردیف در (100,800) به کاور 340dp پلیر در (40,200)
        val tr = SharedCoverTransition.fromTo(100, 800, 144, 144, 40, 200, 1020, 1020)
        assertEquals(144f / 1020f, tr.scaleX, 0.001f)
        assertEquals(60f, tr.translationX, 0.001f)
        assertEquals(600f, tr.translationY, 0.001f)
        // مبدأ نامعتبر: بدون تبدیل
        val bad = SharedCoverTransition.fromTo(0, 0, 0, 0, 40, 200, 1020, 1020)
        assertEquals(1f, bad.scaleX, 0.001f)
        assertEquals(0f, bad.translationX, 0.001f)
        assertTrue(SharedCoverTransition.DURATION_MS >= 400)
    }

    // نسخهٔ ۱٫۱۶٫۱: اطلاعات غنی AI از ویکی‌پدیا + جهت انیمیشن تعویض آهنگ
    @Test fun wikipediaLinksAndTrackDirection() {
        // ساخت آدرس‌ها: جستجو، خلاصه و لینک‌های جستجوی معتبر
        assertTrue(Wikipedia.searchUrl("en", "Dune 2021")
            .startsWith("https://en.wikipedia.org/w/api.php?"))
        assertTrue(Wikipedia.searchUrl("en", "Dune 2021").contains("Dune+2021"))
        assertEquals("https://fa.wikipedia.org/api/rest_v1/page/summary/" +
            Wikipedia.enc("هایده").replace("+", "%20"),
            Wikipedia.summaryUrl("fa", "هایده"))
        assertTrue(Wikipedia.imdbSearchUrl("Dune", 2021)
            .startsWith("https://www.imdb.com/find/?q=Dune+2021"))
        assertTrue(Wikipedia.youtubeSearchUrl("Dune trailer")
            .contains("youtube.com/results?search_query=Dune+trailer"))
        assertTrue(Wikipedia.spotifySearchUrl("Hayedeh")
            .startsWith("https://open.spotify.com/search/Hayedeh"))
        // ترتیب زبان: عنوان فارسی اول fa، انگلیسی اول en
        assertEquals(listOf("fa", "en"), Wikipedia.langOrder("هایده", false))
        assertEquals(listOf("en", "fa"), Wikipedia.langOrder("Dune", false))
        assertEquals(listOf("fa", "en"), Wikipedia.langOrder("Dune", true))
        // خواندن پاسخ جستجو و خلاصه (عکس و لینک واقعی، نه ساختهٔ مدل)
        val search = "{\"query\":{\"search\":[{\"title\":\"Dune (2021 film)\"}]}}"
        assertEquals("Dune (2021 film)", Wikipedia.parseSearchTitle(search))
        assertNull(Wikipedia.parseSearchTitle("{\"query\":{\"search\":[]}}"))
        val summary = "{\"title\":\"Dune (2021 film)\"," +
            "\"thumbnail\":{\"source\":\"https://upload.wikimedia.org/dune.jpg\"}," +
            "\"extract\":\"A 2021 epic film.\"," +
            "\"content_urls\":{\"desktop\":{\"page\":" +
            "\"https://en.wikipedia.org/wiki/Dune_(2021_film)\"}}}"
        val page = Wikipedia.parseSummary(summary, "en")!!
        assertEquals("Dune (2021 film)", page.title)
        assertEquals("https://upload.wikimedia.org/dune.jpg", page.thumbnailUrl)
        assertEquals("https://en.wikipedia.org/wiki/Dune_(2021_film)", page.pageUrl)
        assertTrue(page.extract.contains("epic"))
        // بدون بندانگشتی/لینک: صفحه با آدرس ساخته‌شده برمی‌گردد
        val bare = Wikipedia.parseSummary(
            "{\"title\":\"Hayedeh\",\"extract\":\"Singer.\"}", "en")!!
        assertNull(bare.thumbnailUrl)
        assertEquals("https://en.wikipedia.org/wiki/Hayedeh", bare.pageUrl)
        assertNull(Wikipedia.parseSummary("{}", "en"))
        // جهت تعویض آهنگ: راهنمای صریح، شاخص صف، تکرار همه و RTL
        assertEquals(1, TrackChange.direction(1, 0, 5, false))
        assertEquals(-1, TrackChange.direction(-1, 5, 0, false))
        assertEquals(1, TrackChange.direction(0, 3, 2, false))
        assertEquals(-1, TrackChange.direction(0, 1, 2, false))
        assertEquals(1, TrackChange.direction(0, 0, 9, false, queueSize = 10))
        assertEquals(48f, TrackChange.fromXDp(1, true), 0.001f)
        assertEquals(-48f, TrackChange.fromXDp(1, false), 0.001f)
        assertEquals(48f, TrackChange.fromXDp(-1, false), 0.001f)
    }

    @Test fun setupPaletteArrowsAndSlide() {
        // هر ۷ دایره داخل کارت: قطر + فاصله از عرض داخلی کمتر است
        for (inner in listOf(260f, 300f, 340f)) {
            val d = SetupWizard.paletteCircleDp(inner, 7, selected = true)
            assertTrue(d * 7 <= inner)
            assertTrue(SetupWizard.paletteCircleDp(inner, 7, false) <= d)
        }
        // جهت لغزش اسلاید و شورون ادامه در هر دو زبان
        assertEquals(84f, SetupWizard.slideFromXDp(1, true), 0.001f)
        assertEquals(-84f, SetupWizard.slideFromXDp(1, false), 0.001f)
        assertEquals(-84f, SetupWizard.slideFromXDp(-1, true), 0.001f)
        assertTrue(SetupWizard.continueChevronFlip(true))
        assertFalse(SetupWizard.continueChevronFlip(false))
    }

    @Test fun artistPhotoVerification() {
        // Deezer: تطبیق نام دقیق/نزدیک و رد نام بی‌ربط و عکس خالی
        assertTrue(Deezer.nameMatches("Habib", "Habib"))
        assertTrue(Deezer.nameMatches("Habib", "Habib Mohebian"))
        assertTrue(Deezer.nameMatches("Hayedeh", "hayedeh"))
        assertFalse(Deezer.nameMatches("Habib", "Habibi"))
        assertFalse(Deezer.nameMatches("Habib", "Someone Else"))
        assertNull(Deezer.usablePicture(
            "https://cdn-images.dzcdn.net/images/artist//1000x1000.jpg"))
        val deezerJson = "{\"data\":[{\"id\":1,\"name\":\"Someone Else\"," +
            "\"link\":\"https://deezer.com/a\"," +
            "\"picture_medium\":\"https://cdn/x.jpg\"}," +
            "{\"id\":2,\"name\":\"Habib\",\"link\":\"https://deezer.com/b\"," +
            "\"picture_xl\":\"https://cdn/habib-xl.jpg\"}]}"
        val picked = Deezer.pick("Habib", Deezer.parseArtists(deezerJson))!!
        assertEquals("https://cdn/habib-xl.jpg", picked.pictureUrl)
        assertNull(Deezer.pick("Nobody", Deezer.parseArtists(deezerJson)))
        assertTrue(Deezer.searchUrl("Habib")
            .startsWith("https://api.deezer.com/search/artist?q=Habib"))
        // ویکی‌پدیا: صفحهٔ نامربوط «Habib» رد، خواننده قبول
        val wrong = Wikipedia.Page("Habib", "An Arabic word meaning beloved.",
            "https://upload.wikimedia.org/wrong.jpg",
            "https://en.wikipedia.org/wiki/Habib", "en", "Arabic term", "standard")
        assertFalse(Wikipedia.isVerified(wrong, Wikipedia.Kind.ARTIST))
        val singer = Wikipedia.Page("Habib (singer)",
            "Habib Mohebian was an Iranian singer and musician.",
            "https://upload.wikimedia.org/habib.jpg",
            "https://en.wikipedia.org/wiki/Habib_(singer)", "en",
            "Iranian singer", "standard")
        assertTrue(Wikipedia.isVerified(singer, Wikipedia.Kind.ARTIST))
        val disambig = singer.copy(title = "Habib", type = "disambiguation",
            extract = "Habib may refer to several singers.")
        assertFalse(Wikipedia.isVerified(disambig, Wikipedia.Kind.ARTIST))
        val faSinger = Wikipedia.Page("حبیب محبیان", "حبیب محبیان خوانندهٔ ایرانی بود.",
            null, "https://fa.wikipedia.org/wiki/x", "fa", "", "standard")
        assertTrue(Wikipedia.isVerified(faSinger, Wikipedia.Kind.ARTIST))
        // فیلم: فقط صفحهٔ فیلم/سریال
        val film = Wikipedia.Page("Dune (2021 film)", "A 2021 epic film.",
            null, "https://en.wikipedia.org/wiki/Dune", "en", "2021 film", "standard")
        assertTrue(Wikipedia.isVerified(film, Wikipedia.Kind.MOVIE))
        assertFalse(Wikipedia.isVerified(wrong, Wikipedia.Kind.MOVIE))
        assertEquals("Habib singer",
            Wikipedia.disambiguatedQuery("Habib", Wikipedia.Kind.ARTIST, "en"))
        assertEquals("حبیب خواننده",
            Wikipedia.disambiguatedQuery("حبیب", Wikipedia.Kind.ARTIST, "fa"))
        // چند نتیجهٔ جستجو خوانده می‌شود تا صفحهٔ تأییدشده پیدا شود
        val titles = Wikipedia.parseSearchTitles(
            "{\"query\":{\"search\":[{\"title\":\"Habib\"},{\"title\":\"Habib (singer)\"}]}}")
        assertEquals(listOf("Habib", "Habib (singer)"), titles)
    }

    @Test fun moviePosterExactMatch() {
        // نمونهٔ مرتضی: پوستر The Odyssey برای Project Hail Mary رد است
        assertFalse(Wikipedia.titleMatches("Project Hail Mary",
            "The Odyssey (2026 film)", 2026))
        assertTrue(Wikipedia.titleMatches("Project Hail Mary",
            "Project Hail Mary (film)", 2026))
        assertTrue(Wikipedia.titleMatches("Dune", "Dune (2021 film)", 2021))
        assertFalse(Wikipedia.titleMatches("Dune", "Dune (1984 film)", 2021))
        assertTrue(Wikipedia.titleMatches("The Odyssey", "Odyssey (2026 film)", 2026))
        // iTunes: عنوان دقیق + سال خوانا، artwork بزرگ می‌شود
        val itunes = "{\"resultCount\":2,\"results\":[" +
            "{\"wrapperType\":\"track\",\"kind\":\"feature-movie\"," +
            "\"trackName\":\"The Odyssey\",\"artworkUrl100\":" +
            "\"https://is1-ssl.mzstatic.com/image/thumb/odyssey/100x100bb.jpg\"," +
            "\"releaseDate\":\"2026-07-17T07:00:00Z\"," +
            "\"trackViewUrl\":\"https://tv.apple.com/odyssey\"}," +
            "{\"wrapperType\":\"track\",\"kind\":\"feature-movie\"," +
            "\"trackName\":\"Project Hail Mary\",\"artworkUrl100\":" +
            "\"https://is1-ssl.mzstatic.com/image/thumb/phm/100x100bb.jpg\"," +
            "\"releaseDate\":\"2026-03-20T07:00:00Z\"," +
            "\"trackViewUrl\":\"https://tv.apple.com/phm\"}]}"
        val movies = MoviePoster.parseItunes(itunes)
        assertEquals(2, movies.size)
        val picked = MoviePoster.pick("Project Hail Mary", 2026, movies)!!
        assertEquals("Project Hail Mary", picked.title)
        assertTrue(picked.imageUrl.contains("600x600bb"))
        assertEquals("Apple TV (iTunes)", picked.source)
        // سال اشتباه و عنوان ناموجود = بدون پوستر
        assertNull(MoviePoster.pick("Project Hail Mary", 1999, movies))
        assertNull(MoviePoster.pick("Interstellar", 2014, movies))
        // یک سال اختلاف اکران با عنوان دقیق قبول است
        assertTrue(MoviePoster.pick("Dune", 2021, listOf(
            MoviePoster.Poster("Dune", 2020, "https://x/d.jpg", null, "iTunes"))) != null)
        // هم‌نام‌های بازسازی بدون سال = مبهم، پوستر نمی‌آید
        assertNull(MoviePoster.pick("Dune", null, listOf(
            MoviePoster.Poster("Dune", 1984, "https://x/a.jpg", null, "iTunes"),
            MoviePoster.Poster("Dune", 2021, "https://x/b.jpg", null, "iTunes"))))
        // سریال از TVMaze: نام دقیق + سال شروع
        val tvmaze = "[{\"score\":0.9,\"show\":{\"id\":1,\"name\":\"Severance\"," +
            "\"premiered\":\"2022-02-18\",\"url\":\"https://www.tvmaze.com/shows/1\"," +
            "\"image\":{\"medium\":\"https://static.tvmaze.com/m.jpg\"," +
            "\"original\":\"https://static.tvmaze.com/o.jpg\"}}}," +
            "{\"score\":0.5,\"show\":{\"id\":2,\"name\":\"Severance Package\"," +
            "\"premiered\":\"2022-01-01\",\"image\":{\"medium\":\"https://x/s.jpg\"}}}]"
        val shows = MoviePoster.parseTvmaze(tvmaze)
        val show = MoviePoster.pick("Severance", 2022, shows)!!
        assertEquals("https://static.tvmaze.com/o.jpg", show.imageUrl)
        assertEquals("TVMaze", show.source)
        assertNull(MoviePoster.pick("Severance", 1990, shows))
        assertTrue(MoviePoster.itunesSearchUrl("Project Hail Mary")
            .contains("media=movie&entity=movie"))
        assertTrue(MoviePoster.tvmazeSearchUrl("Severance")
            .startsWith("https://api.tvmaze.com/search/shows?q=Severance"))
    }

    @Test fun subtitleLiftWithControls() {
        // نوار پنهان: همان پوزیشن کاربر؛ نوار ظاهر: بالای نوار
        assertEquals(0.08f, SubtitleLift.fraction(0.08f, 110, 1000, false), 0.001f)
        assertEquals(0.11f, SubtitleLift.fraction(0.08f, 110, 1000, true), 0.001f)
        // پوزیشن بالای کاربر با نوار پایین نمی‌آید
        assertEquals(0.3f, SubtitleLift.fraction(0.3f, 110, 1000, true), 0.001f)
        assertEquals(0.08f, SubtitleLift.fraction(0.08f, 110, 0, true), 0.001f)
    }

    @Test fun glassHighlightAndAspectSizeSource() {
        // خط برق داخل گوشهٔ گرد می‌ماند و از یک‌سوم عرض جلوتر نمی‌رود
        assertEquals(24f, GlassHighlight.lineInset(24f, 300), 0.001f)
        assertEquals(100f, GlassHighlight.lineInset(999f, 300), 0.001f)
        assertEquals(0f, GlassHighlight.lineInset(-5f, 300), 0.001f)
        // اندازهٔ ویدیو: ۰×۰ پلیر رد و اولین منبع معتبر انتخاب می‌شود
        val r = AspectMath.resolveSize(listOf(
            Triple(0, 0, "رویداد"), Triple(0, 0, "player.videoSize"),
            Triple(1920, 1080, "قالب ترک ویدیو"),
            Triple(2262, 1080, "اندازهٔ سطح")))!!
        assertEquals(1920, r.first); assertEquals("قالب ترک ویدیو", r.third)
        assertNull(AspectMath.resolveSize(listOf(Triple(0, 0, "x"))))
        // با اندازهٔ ترک، مقیاس پرکردن واقعی است نه ۱
        val (dw, dh) = AspectMath.fitSize(2262, 1080, 1920, 1080)
        val (sx, _) = AspectMath.scale(AspectMath.MODE_FILL, 2262, 1080, dw, dh, 1920, 1080)
        assertTrue(sx > 1f)
    }

    @Test fun tvModeDetectionAndRemote() {
        // تشخیص تلویزیون: نوع رابط تلویزیون یا ویژگی leanback؛ گوشی هیچ‌کدام
        assertTrue(TvMode.isTv(
            android.content.res.Configuration.UI_MODE_TYPE_TELEVISION, false))
        assertTrue(TvMode.isTv(
            android.content.res.Configuration.UI_MODE_TYPE_NORMAL, true))
        assertTrue(!TvMode.isTv(
            android.content.res.Configuration.UI_MODE_TYPE_NORMAL, false))
        // نگاشت کلید ریموت
        assertEquals(TvMode.RemoteAction.TOGGLE_PLAY,
            TvMode.remoteAction(android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(TvMode.RemoteAction.SEEK_BACK,
            TvMode.remoteAction(android.view.KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(TvMode.RemoteAction.SEEK_FORWARD,
            TvMode.remoteAction(android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(TvMode.RemoteAction.SHOW_CONTROLS,
            TvMode.remoteAction(android.view.KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(TvMode.RemoteAction.NONE,
            TvMode.remoteAction(android.view.KeyEvent.KEYCODE_VOLUME_UP))
        // پیشرفت ادامهٔ تماشا
        assertEquals(0.5f, TvMode.progressFraction(5000, 10000), 0.001f)
        assertEquals(0f, TvMode.progressFraction(5000, 0), 0.001f)
        assertEquals(1f, TvMode.progressFraction(20000, 10000), 0.001f)
        // کنتراست متن تلویزیون روی پس‌زمینهٔ تیرهٔ هر ۷ پالت ≥۴٫۵:۱
        for (spec in Palettes.all) {
            val text = Contrast.ensure(0xFFFFFFFF.toInt(), spec.deep)
            assertTrue("contrast ${spec.id}",
                Contrast.ratio(text, spec.deep) >= 4.5)
            val dim = Contrast.ensure(blend(0xFFFFFFFF.toInt(), spec.deep, 0.35f), spec.deep)
            assertTrue("dim contrast ${spec.id}",
                Contrast.ratio(dim, spec.deep) >= 4.5)
        }
    }

    @Test fun videoOrientationFromSize() {
        assertFalse(VideoOrientation.isPortrait(1920, 1080, 0))
        assertTrue(VideoOrientation.isPortrait(1080, 1920, 0))
        assertTrue(VideoOrientation.isPortrait(1920, 1080, 90))
        assertTrue(VideoOrientation.isPortrait(1920, 1080, 270))
        assertFalse(VideoOrientation.isPortrait(1080, 1080, 0))
        assertFalse(VideoOrientation.isPortrait(720, 960, 0, 2f))
        assertFalse(VideoOrientation.isPortrait(0, 0, 0))
    }

    // فریم‌سازی واقعی فاز ۱ (۸ دی ۱۴۰۵)
    @Test fun frameInterpolationEligibility() {
        assertTrue(FrameInterpolation.eligible(1920, 1080, false))
        assertFalse(FrameInterpolation.eligible(0, 0, false))
        assertFalse(FrameInterpolation.eligible(3840, 2160, false))
        assertFalse(FrameInterpolation.eligible(1280, 720, true))
        assertEquals(1280 to 720, FrameInterpolation.storageSize(0, 0))
        assertEquals(42, FrameInterpolation.presentationDelayMs(23.976f))
        assertEquals(33, FrameInterpolation.presentationDelayMs(30f))
        assertEquals(42, FrameInterpolation.presentationDelayMs(-1f))
        assertEquals(17, FrameInterpolation.presentationDelayMs(60f))
        // سقف داخلی 720p (0.0.25): 1080p داخل فریم‌ساز 1280×720 می‌شود
        // و 1920×800 استریم مرتضی زیر بودجهٔ پیکسلی می‌آید؛ 720p دست نمی‌خورد
        assertEquals(1280 to 720, FrameInterpolation.storageSize(1920, 1080))
        assertEquals(1280 to 534, FrameInterpolation.storageSize(1280, 534))
        val (sw, sh) = FrameInterpolation.storageSize(1920, 800)
        assertTrue(sw.toLong() * sh <= FrameInterpolation.MAX_INTERNAL_PIXELS)
        assertTrue(FrameInterpolation.isCapped(1920, 800))
        assertTrue(FrameInterpolation.isCapped(1920, 1080))
        assertFalse(FrameInterpolation.isCapped(1280, 720))
        assertFalse(FrameInterpolation.isCapped(1280, 534))
        assertFalse(FrameInterpolation.isCapped(0, 0))
        val (w, h) = FrameInterpolation.storageSize(3840, 2160)
        assertTrue(w.toLong() * h <= FrameInterpolation.MAX_INTERNAL_PIXELS && w % 2 == 0 && h % 2 == 0)
    }

    @Test fun framePacerInterpolatesBetweenFrames() {
        val vsync = 16_666_667L
        val p24 = 41_666_667L
        val frames = listOf(PacedFrame(1, 0L), PacedFrame(2, p24))
        val mid = FramePacer.pick(frames, p24 / 2, vsync)!!
        assertEquals(1, mid.a); assertEquals(2, mid.b)
        assertEquals(0.5f, mid.alpha, 0.01f)
        // پیش از اولین فریم و بعد از آخرین فریم فقط یک فریم
        assertEquals(PaceDecision(1, -1, 0f), FramePacer.pick(frames, -5L, vsync))
        assertEquals(PaceDecision(2, -1, 0f), FramePacer.pick(frames, p24 + 1, vsync))
        // منبع ۶۰ فریمی روی نمایشگر ۶۰ هرتز: بدون فریم‌سازی
        val f60 = listOf(PacedFrame(1, 0L), PacedFrame(2, vsync))
        assertEquals(-1, FramePacer.pick(f60, vsync / 2, vsync)!!.b)
        // وقفهٔ طولانی: بدون فریم‌سازی
        val gap = listOf(PacedFrame(1, 0L), PacedFrame(2, 200_000_000L))
        assertEquals(-1, FramePacer.pick(gap, 100_000_000L, vsync)!!.b)
        assertNull(FramePacer.pick(emptyList(), 0L, vsync))
    }

    @Test fun frameClockUsesDecoderTimestampWhenValid() {
        val c = FrameClock()
        assertEquals(1_040_000_000L, c.effective(1_040_000_000L, 1_000_000_000L))
        assertFalse(c.usingArrival)
        val e = c.effective(0L, 2_000_000_000L)
        assertTrue(c.usingArrival)
        assertTrue(e > 2_000_000_000L)
    }

    @Test fun interpDoubleRateQuantizeAndDisplayMode() {
        assertEquals(PaceDecision(1, -1, 0f), FramePacer.quantizeDouble(PaceDecision(1, 2, 0.2f)))
        assertEquals(PaceDecision(1, 2, 0.5f), FramePacer.quantizeDouble(PaceDecision(1, 2, 0.4f)))
        assertEquals(PaceDecision(2, -1, 0f), FramePacer.quantizeDouble(PaceDecision(1, 2, 0.8f)))
        assertEquals(PaceDecision(3, -1, 0f), FramePacer.quantizeDouble(PaceDecision(3, -1, 0f)))
        val m60 = listOf(1 to 60f)
        assertNull(InterpDisplayModes.pick(m60, 48f))
        assertEquals(1 to 60f, InterpDisplayModes.pick(m60, 60f))
        val m = listOf(1 to 60f, 2 to 90f, 3 to 120f, 4 to 96f)
        assertEquals(4 to 96f, InterpDisplayModes.pick(m, 48f))
        assertEquals(1 to 60f, InterpDisplayModes.pick(m, 59.94f))
    }

    @Test fun sceneCutDetectorCutsOnlyOnRealCut() {
        val d = SceneCutDetector()
        // پخش عادی: خطای کم، برش نیست و خط مبنا ساخته می‌شود
        repeat(10) { assertFalse(d.evaluate(0.02f, 0.05f, 0.005f)) }
        // برش واقعی: خطای بزرگ، بیشتر بلوک‌ها بد و روشنایی جابه‌جا شده
        assertTrue(d.evaluate(0.22f, 0.85f, 0.18f))
        // بعد از برش تاریخچه ریست است؛ جفت عادی بعدی برش نیست
        assertFalse(d.evaluate(0.02f, 0.05f, 0.005f))
        // پن سریع: خطا بالا ولی روشنایی میانگین تقریباً ثابت و بلوک بد نه
        // آن‌قدر زیاد؛ نباید برش اعلام شود
        val pan = SceneCutDetector()
        repeat(10) { assertFalse(pan.evaluate(0.03f, 0.10f, 0.004f)) }
        assertFalse(pan.evaluate(0.09f, 0.60f, 0.006f))
        // حرکت تند پیوسته: میانهٔ جاری بالا می‌رود و آستانه نسبی می‌ماند
        val sport = SceneCutDetector()
        repeat(12) { assertFalse(sport.evaluate(0.08f, 0.45f, 0.01f)) }
        assertFalse(sport.evaluate(0.10f, 0.55f, 0.03f))
        // ورودی نامعتبر برش نیست
        assertFalse(d.evaluate(Float.NaN, 0.9f, 0.5f))
    }

    @Test fun interpBlendWeightsAndMask() {
        // خنثی: همان ترکیب متقارن قبلی
        val (wa0, wb0) = InterpBlend.frameWeights(0.5f, 0f)
        assertEquals(0.5f, wa0, 0.001f); assertEquals(0.5f, wb0, 0.001f)
        // پس‌زمینه فقط در B دیده می‌شود: تقریباً همهٔ وزن با B است
        val (wa1, wb1) = InterpBlend.frameWeights(0.5f, 1f)
        assertTrue(wb1 > 0.9f && wa1 < 0.1f)
        // پنهان‌شدن: تقریباً همهٔ وزن با A است
        val (wa2, wb2) = InterpBlend.frameWeights(0.5f, -1f)
        assertTrue(wa2 > 0.9f && wb2 < 0.1f)
        // جمع وزن‌ها همیشه یک است
        for (alpha in listOf(0.1f, 0.3f, 0.5f, 0.8f)) {
            for (vis in listOf(-1f, -0.4f, 0f, 0.4f, 1f)) {
                val (wa, wb) = InterpBlend.frameWeights(alpha, vis)
                assertEquals(1f, wa + wb, 0.001f)
            }
        }
        // واگرایی بدون خطای تطبیق (زوم واقعی) دیده‌شدن را منحرف نمی‌کند
        assertEquals(0f, InterpBlend.visibilityFromDivergence(3f, 0.01f), 0.001f)
        // گسترش با خطای بالا یعنی اعتماد به B؛ فشردگی یعنی اعتماد به A
        assertTrue(InterpBlend.visibilityFromDivergence(3f, 0.20f) > 0.9f)
        assertTrue(InterpBlend.visibilityFromDivergence(-3f, 0.20f) < -0.9f)
        // اعتماد ماسک: خطای کم اعتماد کامل، خطای زیاد اعتماد نزدیک صفر
        assertEquals(1f, InterpBlend.confidenceFromResidual(0.01f), 0.001f)
        assertTrue(InterpBlend.confidenceFromResidual(0.30f) < 0.01f)
        // ماسک بد اعتماد رسم را به‌شدت کم می‌کند، ماسک خوب دست نمی‌زند
        assertTrue(InterpBlend.drawConfidence(1f, 0f) < 0.2f)
        assertEquals(1f, InterpBlend.drawConfidence(1f, 1f), 0.001f)
        // ترکیب نرم: نامزد دوم نزدیک سهم می‌گیرد، دور تقریباً هیچ
        assertEquals(0.30f, InterpBlend.softSecondShare(0.05f, 0.05f), 0.001f)
        assertTrue(InterpBlend.softSecondShare(0.05f, 0.30f) < 0.02f)
    }

    @Test fun brightUniformHaloRisk() {
        // آسمان روشن یکدست کنار مرز حرکت: ریسک بالا، حتی با خطای تطبیق کم
        val sky = InterpBlend.brightUniformRisk(0.92f, 0.01f, 8f)
        assertTrue(sky > 0.9f)
        assertTrue(InterpBlend.confidenceWithTexture(0.01f, sky) < 0.3f)
        // آسمان ثابت بدون جسم متحرک: گرادیان حرکت نیست، ریسک صفر و
        // اعتماد کامل می‌ماند تا روانی از بین نرود
        assertEquals(0f, InterpBlend.brightUniformRisk(0.92f, 0.01f, 0f), 0.001f)
        assertEquals(1f, InterpBlend.confidenceWithTexture(0.01f, 0f), 0.001f)
        // پس‌زمینهٔ روشن ولی پر بافت (دیوار آجری سفید): ریسک پایین است
        assertTrue(InterpBlend.brightUniformRisk(0.92f, 0.25f, 8f) < 0.05f)
        // پس‌زمینهٔ تیرهٔ یکدست کنار مرز: این اصلاح مخصوص روشن است
        assertTrue(InterpBlend.brightUniformRisk(0.25f, 0.01f, 8f) < 0.05f)
        // ورودی نامعتبر ریسک نمی‌سازد
        assertEquals(0f, InterpBlend.brightUniformRisk(Float.NaN, 0.01f, 8f), 0.001f)
        // دیده‌شدن در ریسک روشن حتی با خطای کم از دروازه رد می‌شود
        assertTrue(InterpBlend.visibilityFromDivergence(3f, 0.01f, sky) > 0.8f)
        assertTrue(InterpBlend.visibilityFromDivergence(-3f, 0.01f, sky) < -0.8f)
        // ترکیب نامتقارن در ریسک روشن قوی‌تر فریم اشتباه را حذف می‌کند
        val (waSky, wbSky) = InterpBlend.frameWeights(0.5f, 1f, sky)
        val (waPlain, wbPlain) = InterpBlend.frameWeights(0.5f, 1f, 0f)
        assertTrue(wbSky > wbPlain && waSky < waPlain)
        assertEquals(1f, waSky + wbSky, 0.001f)
        // اعتماد رسم با ریسک روشن کمتر می‌شود، بدون ریسک دست نمی‌خورد
        assertTrue(InterpBlend.drawConfidence(1f, 1f, sky) < 0.6f)
        assertEquals(1f, InterpBlend.drawConfidence(1f, 1f, 0f), 0.001f)
    }

    @Test fun backgroundFillAndBilateral() {
        // تکسل مطمئن بذر پر کردن است؛ کم‌اعتماد یا پرریسک بذر نیست
        assertTrue(InterpBlend.backgroundSeedWeight(0.95f, 0f) > 0.9f)
        assertTrue(InterpBlend.backgroundSeedWeight(0.10f, 0f) < 0.05f)
        assertTrue(InterpBlend.backgroundSeedWeight(0.95f, 1f) < 0.2f)
        assertEquals(0f, InterpBlend.backgroundSeedWeight(Float.NaN, 0f), 0.001f)
        // جای مطمئن: نمونه‌برداری تک‌فریمی وارد نمی‌شود، روانی حفظ می‌شود
        assertTrue(InterpBlend.backgroundFillStrength(0.95f, 0f, 1f, 1f) < 0.05f)
        // نوار بد با جهت دیده‌شدن معلوم و پر شدن مطمئن: قدرت بالا
        assertTrue(InterpBlend.backgroundFillStrength(0.05f, 0f, 1f, 1f) > 0.8f)
        assertTrue(InterpBlend.backgroundFillStrength(0.05f, 0f, -1f, 1f) > 0.8f)
        // ریسک روشنایی به‌تنهایی هم نوار را فعال می‌کند
        assertTrue(InterpBlend.backgroundFillStrength(0.95f, 1f, 1f, 1f) > 0.8f)
        // جهت نامعلوم یا پر شدن بی‌اعتماد: قدرت صفر
        assertEquals(0f, InterpBlend.backgroundFillStrength(0.05f, 0f, 0f, 1f), 0.001f)
        assertEquals(0f, InterpBlend.backgroundFillStrength(0.05f, 0f, 1f, 0f), 0.001f)
        assertEquals(0f, InterpBlend.backgroundFillStrength(Float.NaN, 0f, 1f, 1f), 0.001f)
        // وزن دوطرفه: هم‌روشنایی و نزدیک بیشترین، آن‌طرف لبه ناچیز
        val near = InterpBlend.bilateralWeight(0f, 0f)
        assertTrue(near > 0.99f)
        assertTrue(InterpBlend.bilateralWeight(0f, 0.30f) < 0.01f)
        assertTrue(InterpBlend.bilateralWeight(2f, 0f) < near * 0.3f)
        assertEquals(0f, InterpBlend.bilateralWeight(Float.NaN, 0f), 0.001f)
    }

    @Test fun contrastHaloRiskBothPolarities() {
        // جسم تیره جلوی آسمان: روشنایی میانگین متوسط و بافت لبه زیاد است،
        // ریسک روشنایی قدیمی کم می‌ماند ولی کنتراست لبه ریسک می‌سازد
        val darkOnSky = InterpBlend.contrastRisk(0.55f, 0.45f, 8f, 0.45f)
        assertTrue(darkOnSky > 0.9f)
        assertTrue(InterpBlend.brightUniformRisk(0.55f, 0.45f, 8f) < 0.05f)
        // جسم سفید جلوی پس‌زمینهٔ تیره: همان حفاظت، قطبیت برعکس
        val whiteOnDark = InterpBlend.contrastRisk(0.45f, 0.50f, 8f, 0.50f)
        assertTrue(whiteOnDark > 0.9f)
        // لبهٔ پرکنتراست ثابت بدون مرز حرکت: ریسک صفر، روانی حفظ می‌شود
        assertEquals(0f, InterpBlend.contrastRisk(0.5f, 0.5f, 0f, 0.5f), 0.001f)
        // بافت شلوغ با کنتراست میانگین دو طرف کم: ریسک پایین
        assertTrue(InterpBlend.contrastRisk(0.5f, 0.4f, 8f, 0.03f) < 0.05f)
        // آسمان روشن یکدست همچنان از مسیر قدیمی ریسک می‌گیرد
        assertTrue(InterpBlend.contrastRisk(0.92f, 0.01f, 8f, 0.02f) > 0.9f)
        // ورودی نامعتبر ریسک نمی‌سازد
        assertEquals(0f, InterpBlend.contrastRisk(0.5f, 0.5f, 8f, Float.NaN), 0.001f)
        // نوار جهت‌دار با اختلاف جابه‌جایی پهن‌تر می‌شود و سقف دارد
        assertEquals(1f, InterpBlend.directionalBandWidth(0f, 0f), 0.001f)
        assertTrue(InterpBlend.directionalBandWidth(4f, 4f) >
            InterpBlend.directionalBandWidth(1f, 1f))
        assertEquals(5f, InterpBlend.directionalBandWidth(20f, 20f), 0.001f)
        assertEquals(1f, InterpBlend.directionalBandWidth(Float.NaN, 4f), 0.001f)
        // در نوار پرریسک با جهت نامعلوم اعتماد رسم کمتر از جهت معلوم است
        val uncertain = InterpBlend.drawConfidence(1f, 1f, 1f, 0f)
        val certain = InterpBlend.drawConfidence(1f, 1f, 1f, 1f)
        assertTrue(uncertain < certain)
        assertTrue(uncertain < 0.3f)
    }

    @Test fun qualityModeRemovedFallsBackToSmooth() {
        // 0.0.27: گزینهٔ Quality حذف شد؛ مقدار ذخیره‌شده هرچه باشد روان
        assertFalse(LegacyPrefsMigration.interpQualityAfterUpgrade(true))
        assertFalse(LegacyPrefsMigration.interpQualityAfterUpgrade(false))
        // رفتار روان ثابت است: سقف داخلی 720p همیشه اعمال می‌شود
        assertTrue(FrameInterpolation.isCapped(1920, 800))
        val (w, h) = FrameInterpolation.storageSize(1920, 800)
        assertTrue(w.toLong() * h.toLong() <= FrameInterpolation.MAX_INTERNAL_PIXELS + 4096)
        assertFalse(FrameInterpolation.isCapped(1280, 534))
        // پوشش اطلاعات فنی دیگر حالت کیفیت نشان نمی‌دهد
        val before = L10n.lang
        try {
            L10n.lang = L10n.FA
            val lines = TechInfo.lines(TechInfo.Snapshot(
                sourceFps = 24f, interpActive = true))
            assertFalse(lines.any { it.contains("حالت کیفیت") })
        } finally {
            L10n.lang = before
        }
    }

    @Test fun bitrateEstimateAndResolve() {
        // بیت‌ریت واقعی ترک: بهترینِ سه مقدار؛ هر سه ناموجود یعنی -1
        assertEquals(2_500_000, TechInfo.trackBitrate(-1, 2_500_000, -1))
        assertEquals(3_000_000, TechInfo.trackBitrate(1_000_000, 2_500_000, 3_000_000))
        assertEquals(-1, TechInfo.trackBitrate(-1, -1, -1))
        // برآورد از بایت و زمان رسانهٔ بافرشده: ۱۰ ثانیه رسانه با
        // ۳٫۱۲۵ مگابایت یعنی ۲٫۵ مگابیت بر ثانیه
        val est = OverallBitrateEstimator()
        assertEquals(-1, est.estimate)
        est.onLoad(1, 0) // لنگر
        est.onLoad(100_000, 2_000) // پنجره هنوز کوتاه است
        assertEquals(-1, est.estimate)
        est.onLoad(1_462_500, 5_000) // جمع ۱٫۵۶۲۵ مگابایت در ۵ ثانیه
        assertEquals(2_500_000, est.estimate)
        // seek لنگر را تازه می‌کند و برآورد قبلی نمی‌پرد
        est.onDiscontinuity()
        est.onLoad(500_000, 62_000)
        assertEquals(2_500_000, est.estimate)
        est.onLoad(3_125_000, 72_000)
        assertEquals(2_500_000, est.estimate)
        // ورودی نامعتبر نمونه نمی‌سازد
        val bad = OverallBitrateEstimator()
        bad.onLoad(0, 10_000); bad.onLoad(1_000_000, -1)
        assertEquals(-1, bad.estimate)
        // تقسیم کلی بین ویدیو و صدا
        // هر دو نامعلوم (استریم MKV): کلی تقریبی به ویدیو، صدا نامعلوم
        var r = TechInfo.resolveBitrates(-1, -1, 2_628_000)
        assertEquals(2_628_000, r[0]); assertEquals(1, r[1])
        assertEquals(-1, r[2]); assertEquals(0, r[3])
        // صدای واقعی معلوم: سهم ویدیو از کلی کم می‌شود
        r = TechInfo.resolveBitrates(-1, 128_000, 2_628_000)
        assertEquals(2_500_000, r[0]); assertEquals(1, r[1])
        assertEquals(128_000, r[2]); assertEquals(0, r[3])
        // ویدیوی واقعی معلوم: سهم صدا تقریبی
        r = TechInfo.resolveBitrates(2_500_000, -1, 2_628_000)
        assertEquals(2_500_000, r[0]); assertEquals(0, r[1])
        assertEquals(128_000, r[2]); assertEquals(1, r[3])
        // بدون برآورد و بدون ترک: نامعلوم می‌ماند، عدد ساختگی نیست
        r = TechInfo.resolveBitrates(-1, -1, -1)
        assertEquals(-1, r[0]); assertEquals(-1, r[2])
        // برچسب تقریبی فقط روی عدد برآوردی می‌آید
        val before = L10n.lang
        try {
            L10n.lang = L10n.FA
            assertTrue(TechInfo.bitrateLabel(2_500_000, true).contains("تقریبی"))
            assertFalse(TechInfo.bitrateLabel(2_500_000, false).contains("تقریبی"))
            assertEquals("—", TechInfo.bitrateLabel(-1, true))
        } finally {
            L10n.lang = before
        }
    }

    @Test fun techInfoOverlayGatingAndFormat() {
        // بدون حالت پیشرفته نه گزینهٔ منو هست نه پوشش، حتی با سوییچ روشن
        assertFalse(TechInfo.menuOptionVisible(false))
        assertTrue(TechInfo.menuOptionVisible(true))
        assertFalse(TechInfo.overlayVisible(false, true))
        assertFalse(TechInfo.overlayVisible(true, false))
        assertTrue(TechInfo.overlayVisible(true, true))
        // بیت‌ریت خوانا و ناموجود
        assertEquals("—", TechInfo.bitrate(-1))
        assertEquals("—", TechInfo.bitrate(0))
        assertEquals("128 kb/s", TechInfo.bitrate(128_000))
        assertEquals("2.50 Mb/s", TechInfo.bitrate(2_500_000))
        // مقدار ناموجود «—» است و خط فریم‌ساز فقط وقتی فعال است می‌آید
        val before = L10n.lang
        try {
            L10n.lang = L10n.FA
            val plain = TechInfo.lines(TechInfo.Snapshot(sourceFps = 23.976f))
            assertTrue(plain.any { it.contains("24.0") })
            assertTrue(plain.any { it.contains("—") })
            assertFalse(plain.any { it.contains("GPU") })
            val full = TechInfo.lines(TechInfo.Snapshot(
                sourceFps = 24f, inputFps = 24f, outputFps = 36f, interpFps = 12f,
                videoW = 1920, videoH = 800, videoCodec = "avc1.640028",
                videoBitrate = 2_500_000, audioBitrate = 128_000,
                decoderSoftware = false, decoderName = "c2.mtk.avc.decoder",
                droppedFrames = 3, interpActive = true,
                flowMs = 18.0, drawMs = 15.0, maskMs = 1.5, fillMs = 2.0,
                censusTier = 3, internalW = 1488, internalH = 620,
                internalCapped = true, bufferSec = 12.5f))
            assertTrue(full.any { it.contains("1920×800") })
            assertTrue(full.any { it.contains("avc1.640028") })
            assertTrue(full.any { it.contains("HW") })
            assertTrue(full.any { it.contains("1488×620") && it.contains("720p cap") })
            assertTrue(full.any { it.contains("12.5") })
            L10n.lang = L10n.EN
            val en = TechInfo.lines(TechInfo.Snapshot(sourceFps = 24f))
            assertTrue(en.any { it.startsWith("Source fps") })
        } finally {
            L10n.lang = before
        }
    }

    @Test fun debugUiFollowsAppLanguage() {
        // 0.0.29: بخش Debug/حالت پیشرفته/اطلاعات فنی از زبان برنامه
        // پیروی می‌کند؛ در انگلیسی هیچ رشتهٔ فارسی در UI نمی‌ماند
        // (متن داخلی لاگ عمداً فارسی است و جزو UI نیست)
        val before = L10n.lang
        try {
            L10n.lang = L10n.EN
            val persian = Regex("[\u0600-\u06FF]")
            val debugStrings = listOf(
                "لاگ و عیب‌یابی", "مشاهدهٔ لاگ و ارسال به سازنده",
                "مشاهدهٔ لاگ", "ارسال لاگ به سازنده", "فایل لاگ در تلگرام",
                "حالت پیشرفته", "نمایش اطلاعات فنی", "روشن", "خاموش",
                "با روشن‌کردن حالت پیشرفته، گزینهٔ «نمایش اطلاعات فنی» در منوی تنظیمات پخش پلیر ظاهر می‌شود و فریم‌ریت، بیت‌ریت، دیکدر و آمار فریم‌سازی روی ویدیو نمایش داده می‌شود. خاموش‌کردنش گزینه و پوشش را همان لحظه پنهان می‌کند.",
                "ارسال خودکار لاگ", "ارسال آنلاین لاگ", "همین حالا",
                "لاگ برنامه", "کپی همهٔ لاگ", "اشتراک‌گذاری", "پاک‌کردن",
                "خانه")
            for (fa in debugStrings) {
                val en = L10n.t(fa)
                assertFalse("debug string stays Persian in EN: $fa",
                    persian.containsMatchIn(en))
            }
            val lines = TechInfo.lines(TechInfo.Snapshot(
                sourceFps = 24f, inputFps = 24f, outputFps = 36f,
                interpFps = 12f, videoW = 1280, videoH = 534,
                videoCodec = "avc1", videoBitrate = 2_500_000,
                videoBitrateApprox = true, audioBitrate = 128_000,
                decoderSoftware = false, droppedFrames = 3,
                interpActive = true, flowMs = 18.0, drawMs = 15.0,
                maskMs = 1.5, fillMs = 2.0, censusTier = 3,
                internalW = 1280, internalH = 534, bufferSec = 12.5f))
            assertFalse("tech overlay stays Persian in EN",
                lines.any { persian.containsMatchIn(it) })
            L10n.lang = L10n.FA
            assertEquals("حالت پیشرفته", L10n.t("حالت پیشرفته"))
            assertTrue(TechInfo.lines(TechInfo.Snapshot(sourceFps = 24f))
                .any { it.startsWith("فریم منبع") })
        } finally {
            L10n.lang = before
        }
    }

    @Test fun upscaleTargetSize() {
        // 720p سینمایی روی صفحهٔ 2262×1080: ضریب ۱٫۷۷
        assertEquals(2262 to 950, UpscaleSize.target(1280, 538, 1080, 2262))
        // 1080p روی همان صفحه: بزرگ‌نمایی لازم نیست
        assertNull(UpscaleSize.target(1920, 1080, 2262, 1080))
        // 480p: سقف ۲ برابر
        assertEquals(1708 to 960, UpscaleSize.target(854, 480, 2262, 1080))
        // عمودی
        assertEquals(1080 to 1920, UpscaleSize.target(720, 1280, 2262, 1080)?.let { it })
        assertEquals(SharpenMode.CAS, SharpenMode.effective(SharpenMode.AI))
        val c = EffectChain.compose(adjustmentsActive = false, lutActive = false, casActive = true,
            sharpenMode = SharpenMode.FSR1, upscale = true)
        assertTrue(c.upscale)
        val off = EffectChain.compose(adjustmentsActive = false, lutActive = false, casActive = false,
            sharpenMode = SharpenMode.FSR1, upscale = true)
        assertFalse(off.upscale)
    }

    // 0.0.28: چارت محلی، میکس‌های محلی، هنرمند، صف و شمارش پخش
    private fun pageSong(id: Long, artist: String = "هنرمند", album: String = "آلبوم",
                         date: Long = id) =
        Song(id, "t$id", artist, album, 1, 1000, 0, date, "/Music/$id.mp3")

    @Test fun chartRankingOrderAndLimit() {
        val songs = listOf(
            pageSong(1, date = 100),          // تازه‌ترین ولی بی‌پخش و غیرعلاقه‌مند
            pageSong(2, date = 10),           // علاقه‌مند بی‌پخش
            pageSong(3, date = 10),           // ۵ پخش
            pageSong(4, date = 50),           // ۵ پخش و علاقه‌مند
            pageSong(5, date = 90))           // ۹ پخش
        val counts = mapOf(3L to 5, 4L to 5, 5L to 9)
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L),
            ChartRanking.rank(songs, counts, setOf(2L, 4L)).map { it.id })
        // سقف ۱۰۰ آهنگ چارت
        val many = (1L..150L).map { pageSong(it) }
        assertEquals(100, ChartRanking.rank(many, emptyMap(), emptySet()).size)
        assertTrue(ChartRanking.rank(songs, counts, emptySet(), limit = 0).isEmpty())
        assertTrue(ChartRanking.hasAnyPlay(songs, counts))
        assertFalse(ChartRanking.hasAnyPlay(songs, emptyMap()))
    }

    @Test fun localMixesAreRealAndNonEmpty() {
        val songs = (1L..10L).map { pageSong(it, date = it * 10) }
        val mixes = LocalMixes.build(songs, setOf(2L, 3L),
            mapOf(4L to 7, 5L to 1), shuffleSeed = 42)
        assertEquals(
            listOf(LocalMixes.Kind.FAVORITES, LocalMixes.Kind.RECENT,
                LocalMixes.Kind.MOST_PLAYED, LocalMixes.Kind.SHUFFLE_ALL),
            mixes.map { it.kind })
        assertEquals(setOf(2L, 3L),
            mixes[0].songs.map { it.id }.toSet())
        assertEquals(10L, mixes[1].songs.first().id) // تازه‌ترین جلو
        assertEquals(listOf(4L, 5L), mixes[2].songs.map { it.id })
        // پخش تصادفی همه: همان آهنگ‌ها، ترتیب بذردار و تکرارپذیر
        assertEquals(songs.map { it.id }.toSet(),
            mixes[3].songs.map { it.id }.toSet())
        assertEquals(mixes[3].songs.map { it.id },
            LocalMixes.shuffled(songs, 42).map { it.id })
        // بدون علاقه‌مندی و شمارش پخش، آن دو میکس ساخته نمی‌شوند
        val bare = LocalMixes.build(songs, emptySet(), emptyMap())
        assertEquals(listOf(LocalMixes.Kind.RECENT, LocalMixes.Kind.SHUFFLE_ALL),
            bare.map { it.kind })
        assertTrue(LocalMixes.build(emptyList(), emptySet(), emptyMap()).isEmpty())
    }

    @Test fun homeCardsFallbackToRealAlbumsAndFavorites() {
        val songs = listOf(
            pageSong(1, album = "الف"), pageSong(2, album = "الف"),
            pageSong(3, album = "ب"))
        val playlist = Playlist(9, "پلی‌لیست من", mutableListOf(3L, 99L))
        val cards = HomeCards.pick(listOf(playlist), songs, emptySet())
        assertEquals(1, cards.size)
        assertEquals(HomeCards.Kind.PLAYLIST, cards[0].kind)
        assertEquals(listOf(3L), cards[0].songs.map { it.id }) // شناسهٔ گمشده حذف
        // پلی‌لیست خالی یعنی کارت آلبوم واقعی
        val empty = Playlist(10, "خالی", mutableListOf())
        val albumCards = HomeCards.pick(listOf(empty), songs, emptySet())
        assertTrue(albumCards.isNotEmpty())
        assertTrue(albumCards.all { it.kind == HomeCards.Kind.ALBUM })
        // بدون آلبوم، کارت علاقه‌مندی واقعی
        val noAlbum = listOf(pageSong(1, album = ""), pageSong(2, album = ""))
        val favCards = HomeCards.pick(emptyList(), noAlbum, setOf(2L))
        assertEquals(HomeCards.Kind.FAVORITES, favCards.single().kind)
        assertEquals(listOf(2L), favCards.single().songs.map { it.id })
        assertTrue(HomeCards.pick(emptyList(), emptyList(), emptySet()).isEmpty())
    }

    @Test fun artistTopSongsAndLatestAlbum() {
        val songs = listOf(
            pageSong(1, artist = "الف", album = "قدیمی", date = 10),
            pageSong(2, artist = "الف", album = "قدیمی", date = 20),
            pageSong(3, artist = "الف", album = "تازه", date = 90),
            pageSong(4, artist = "الف", album = "تازه", date = 80),
            pageSong(5, artist = "ب", album = "تازه", date = 999))
        val mine = ArtistPageLogic.songsOfArtist(songs, "الف")
        assertEquals(4, mine.size)
        val latest = ArtistPageLogic.latestAlbum(mine)!!
        assertEquals("تازه", latest.title)
        assertEquals(90L, latest.latestDateAddedSec)
        assertEquals(2, ArtistPageLogic.albumCount(mine))
        // برتر: شمارش پخش، بعد علاقه‌مندی
        val top = ArtistPageLogic.topSongs(mine, mapOf(1L to 3, 3L to 3),
            setOf(3L), limit = 2)
        assertEquals(listOf(3L, 1L), top.map { it.id })
        assertEquals(3L, ArtistPageLogic.heroSong(mine, emptyMap(), emptySet())!!.id)
        assertNull(ArtistPageLogic.latestAlbum(emptyList()))
    }

    @Test fun queueUpNextAndRepeatModes() {
        assertEquals(listOf(3, 4),
            QueuePageLogic.upNextIndices(5, 2, QueuePageLogic.REPEAT_OFF))
        assertEquals(listOf(3, 4, 0, 1),
            QueuePageLogic.upNextIndices(5, 2, QueuePageLogic.REPEAT_ALL))
        assertEquals(listOf(3, 4),
            QueuePageLogic.upNextIndices(5, 2, QueuePageLogic.REPEAT_ONE))
        assertTrue(QueuePageLogic.upNextIndices(0, 0, 0).isEmpty())
        assertTrue(QueuePageLogic.upNextIndices(5, 9, 0).isEmpty())
        // تکرار: خاموش ← همه ← یک ← خاموش؛ بی‌نهایت: یک آهنگ روشن/خاموش
        assertEquals(QueuePageLogic.REPEAT_ALL,
            QueuePageLogic.nextRepeatMode(QueuePageLogic.REPEAT_OFF))
        assertEquals(QueuePageLogic.REPEAT_ONE,
            QueuePageLogic.nextRepeatMode(QueuePageLogic.REPEAT_ALL))
        assertEquals(QueuePageLogic.REPEAT_OFF,
            QueuePageLogic.nextRepeatMode(QueuePageLogic.REPEAT_ONE))
        assertEquals(QueuePageLogic.REPEAT_ONE,
            QueuePageLogic.infinityTarget(QueuePageLogic.REPEAT_ALL))
        assertEquals(QueuePageLogic.REPEAT_OFF,
            QueuePageLogic.infinityTarget(QueuePageLogic.REPEAT_ONE))
        assertEquals(1, QueuePageLogic.repeatPrefValue(QueuePageLogic.REPEAT_ALL))
        assertEquals(2, QueuePageLogic.repeatPrefValue(QueuePageLogic.REPEAT_ONE))
    }

    @Test fun playCountTrackerCountsStartsNotResumes() {
        val tracker = PlayCountTracker()
        // شروع پخش صف: گذار با قصد پخش شمرده می‌شود
        assertEquals(10L, tracker.onTransition(10L, 0, playIntent = true))
        // ادامه بعد از مکث/بافر دوباره نمی‌شمارد
        assertNull(tracker.onPlayStarted(10L, 0))
        assertNull(tracker.onPlayStarted(10L, 0))
        // تعویض آهنگ شروع تازه است
        assertEquals(11L, tracker.onTransition(11L, 1, playIntent = true))
        // تکرار یک آهنگ (بی‌نهایت) هر بار شمرده می‌شود
        assertEquals(11L, tracker.onTransition(11L, 1, playIntent = true))
        // گذار در حالت مکث با اولین پخش شمرده می‌شود، فقط یک بار
        assertNull(tracker.onTransition(12L, 2, playIntent = false))
        assertEquals(12L, tracker.onPlayStarted(12L, 2))
        assertNull(tracker.onPlayStarted(12L, 2))
        // پایان صف و پخش دوبارهٔ همان آهنگ
        tracker.onEnded()
        assertEquals(12L, tracker.onPlayStarted(12L, 2))
        assertNull(tracker.onTransition(null, -1, playIntent = true))
        assertNull(tracker.onPlayStarted(null, -1))
    }

    @Test fun playCountsCodecRoundTrip() {
        val counts = mapOf(3L to 5, 1L to 2, 9L to 0)
        val decoded = PlayCountsCodec.decode(PlayCountsCodec.encode(counts))
        assertEquals(mapOf(1L to 2, 3L to 5), decoded)
        assertTrue(PlayCountsCodec.decode("").isEmpty())
        assertTrue(PlayCountsCodec.decode("خراب").isEmpty())
    }

    @Test fun cardGradientAndChartRedContrast() {
        // متن سفید روی هر ایستگاه کارت و قرمز چارت دست‌کم ۴٫۵:۱
        for (spec in Palettes.all) {
            val colors = listOf(spec.primary, spec.accent, spec.primaryBright,
                spec.surfaceLight, spec.accentBright, spec.primaryGlow)
            for (i in 0..7) {
                val stops = CardGradients.stops(i, colors)
                assertTrue(Contrast.ratio(0xFFFFFFFF.toInt(), stops.first) >= 4.5)
                assertTrue(Contrast.ratio(0xFFFFFFFF.toInt(), stops.second) >= 4.5)
            }
        }
        assertTrue(Contrast.ratio(0xFFFFFFFF.toInt(),
            CardGradients.CHART_RED_TOP) >= 4.5)
        assertTrue(Contrast.ratio(0xFFFFFFFF.toInt(),
            CardGradients.CHART_RED_BOTTOM) >= 4.5)
        // رنگ روشن هم تا کنتراست لازم تیره می‌شود
        val darkened = CardGradients.darkenForWhiteText(0xFFFFFF00.toInt())
        assertTrue(Contrast.ratio(0xFFFFFFFF.toInt(), darkened) >= 4.5)
    }

    // ---------- 0.0.30: امنیت و کیفیت کد ----------

    @Test fun streamHeaderGuardInternalAndHost() {
        val headers = mapOf(
            "Authorization" to "Bearer x", "Cookie" to "a=b",
            "X-Api-Key" to "k", "Referer" to "https://example.com/")
        // اینتنت خارجی: هیچ هدر ذخیره‌شده‌ای نمی‌گیرد
        assertTrue(StreamHeaderGuard.allowed(headers, false, "cdn.example.com", "cdn.example.com").isEmpty())
        // داخلی و همان میزبان: همه می‌روند
        assertEquals(4, StreamHeaderGuard.allowed(headers, true, "cdn.example.com", "cdn.example.com").size)
        // داخلی ولی میزبان دیگر (سگمنت HLS): حساس‌ها نمی‌روند
        val other = StreamHeaderGuard.allowed(headers, true, "seg.other.com", "cdn.example.com")
        assertEquals(setOf("Referer"), other.keys)
        // ریدایرکت به میزبان دیگر: حساس حذف؛ همان میزبان: می‌ماند
        assertEquals(setOf("Referer"), StreamHeaderGuard.forRedirect(
            headers, "https", "a.com", "https", "b.com").keys)
        assertEquals(4, StreamHeaderGuard.forRedirect(
            headers, "https", "a.com", "https", "a.com").size)
        assertFalse(StreamHeaderGuard.redirectAllowed("https", "http"))
        assertTrue(StreamHeaderGuard.redirectAllowed("http", "https"))
        assertTrue(StreamHeaderGuard.redirectAllowed("https", "https"))
        // نشانهٔ شروع داخلی یک‌بارمصرف و وابسته به همان نشانی است
        val token = InternalPlayerLaunch.register("https://a.com/x.mp4")
        assertFalse(InternalPlayerLaunch.consume(token, "https://b.com/x.mp4"))
        val token2 = InternalPlayerLaunch.register("https://a.com/x.mp4")
        assertTrue(InternalPlayerLaunch.consume(token2, "https://a.com/x.mp4"))
        assertFalse(InternalPlayerLaunch.consume(token2, "https://a.com/x.mp4"))
    }

    @Test fun logSanitizerStripsTokensAndNames() {
        val out = LogSanitizer.sanitize(
            "شروع https://cdn.example.com/movie/secret-name.mkv?token=abc123&x=1 " +
            "vault://item42 content://media/external/video/99 " +
            "Authorization: Bearer abcdef123456 Cookie: session=xyz")
        assertFalse(out.contains("secret-name"))
        assertFalse(out.contains("abc123"))
        assertFalse(out.contains("item42"))
        assertFalse(out.contains("abcdef123456"))
        assertFalse(out.contains("session=xyz"))
        assertTrue(out.contains("https://cdn.example.com/…"))
        assertTrue(out.contains("vault://…"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun lutParserRejectsOversizeCube() {
        LutParser.parse("LUT_3D_SIZE 128\n0 0 0\n")
    }

    @Test(expected = IllegalArgumentException::class)
    fun lutParserRejectsOversizeText() {
        LutParser.parse("x".repeat(LutParser.MAX_TEXT_CHARS + 1))
    }

    @Test fun aiBaseUrlHttpsOnlyExceptLocal() {
        assertTrue(AiBaseUrl.isAllowed("https://api.example.com/v1"))
        assertTrue(AiBaseUrl.isAllowed(""))
        assertTrue(AiBaseUrl.isAllowed("http://localhost:11434/v1"))
        assertTrue(AiBaseUrl.isAllowed("http://192.168.1.10:11434/v1"))
        assertTrue(AiBaseUrl.isAllowed("http://10.0.0.5/v1"))
        assertFalse(AiBaseUrl.isAllowed("http://api.example.com/v1"))
        assertFalse(AiBaseUrl.isAllowed("http://8.8.8.8/v1"))
        assertFalse(AiBaseUrl.isAllowed("ftp://api.example.com"))
        assertFalse(AiBaseUrl.isAllowed("not a url"))
    }

    @Test fun bufferingIndicatorOnlyForSustainedStall() {
        // توقف واقعی استریم با قصد پخش: بعد از آستانه دیده می‌شود
        assertTrue(BufferingIndicator.shouldShow(true, true, 450))
        assertTrue(BufferingIndicator.shouldShow(true, true, 5_000))
        // بافرینگ کوتاه seek/شروع فایل محلی برق نمی‌زند
        assertFalse(BufferingIndicator.shouldShow(true, true, 449))
        assertFalse(BufferingIndicator.shouldShow(true, true, 0))
        // مکث کاربر و پخش عادی نشانگر نمی‌آورد
        assertFalse(BufferingIndicator.shouldShow(true, false, 5_000))
        assertFalse(BufferingIndicator.shouldShow(false, true, 5_000))
    }

    @Test fun censusTierReachesLightTierFastAndRemembers() {
        val budget = 29.0
        // اضافه‌بار زیاد: از پلهٔ ۱ یکجا به سبک‌ترین پلهٔ ۳
        assertEquals(3, CensusTierPolicy.decide(1, budget * 1.7, budget))
        // اضافه‌بار معمولی: یک پله سبک‌تر؛ سقف ۳ رد نمی‌شود
        assertEquals(2, CensusTierPolicy.decide(1, budget * 1.1, budget))
        assertEquals(3, CensusTierPolicy.decide(3, budget * 2.0, budget))
        // بار سبک: یک پله سنگین‌تر (کیفیت بیشتر)؛ کف ۰
        assertEquals(2, CensusTierPolicy.decide(3, budget * 0.5, budget))
        assertEquals(0, CensusTierPolicy.decide(0, budget * 0.5, budget))
        // ناحیهٔ مرده و ورودی نامعتبر: بدون تغییر
        assertEquals(1, CensusTierPolicy.decide(1, budget * 0.8, budget))
        assertEquals(1, CensusTierPolicy.decide(1, Double.NaN, budget))
        // شروع از حافظهٔ دستگاه؛ مقدار نامعتبر یعنی پیش‌فرض
        assertEquals(3, CensusTierPolicy.startTier(3))
        assertEquals(0, CensusTierPolicy.startTier(0))
        assertEquals(CensusTierPolicy.DEFAULT_TIER, CensusTierPolicy.startTier(-1))
        assertEquals(CensusTierPolicy.DEFAULT_TIER, CensusTierPolicy.startTier(9))
        // اندازه‌گیری ابتدای پخش متراکم و بعد از جاافتادن عادی است
        assertEquals(6, CensusTierPolicy.flowTimingEvery(0, 0))
        assertEquals(48, CensusTierPolicy.flowTimingEvery(12, 0))
        assertEquals(48, CensusTierPolicy.flowTimingEvery(2, 3))
        assertEquals(12, CensusTierPolicy.drawTimingEvery(0, 0))
        assertEquals(120, CensusTierPolicy.drawTimingEvery(12, 0))
        // سطل رزولوشن داخلی برای حافظهٔ پله
        assertEquals("sd", CensusTierPolicy.bucket(640, 360))
        assertEquals("hd", CensusTierPolicy.bucket(1280, 720))
        assertEquals("hd", CensusTierPolicy.bucket(1920, 1080))
    }

    @Test fun recentStreamBadgeFromRealSource() {
        assertTrue(RecentSource.isStreamUri("https://example.com/movie.mp4"))
        assertTrue(RecentSource.isStreamUri("http://192.168.1.5:8080/live.m3u8"))
        assertTrue(RecentSource.isStreamUri("HTTPS://example.com/a.mpd"))
        assertFalse(RecentSource.isStreamUri("content://media/external/video/42"))
        assertFalse(RecentSource.isStreamUri("file:///storage/emulated/0/movie.mp4"))
        assertFalse(RecentSource.isStreamUri("vault://item1"))
        // نام فایل شبیه استریم گول نمی‌زند؛ فقط scheme واقعی
        assertFalse(RecentSource.isStreamUri("content://media/https-stream-movie"))
        // تاریخچهٔ قدیمی بدون فیلد stream از خود URI خوانده می‌شود
        assertTrue(RecentSource.resolve(null, "https://example.com/x.mp4"))
        assertFalse(RecentSource.resolve(null, "content://media/1"))
        // مقدار ثبت‌شده بر حدس مقدم است
        assertTrue(RecentSource.resolve(true, "content://media/1"))
        assertFalse(RecentSource.resolve(false, "https://example.com/x.mp4"))
    }

    // ---------- 0.0.35: طرح spotlight پلیر آهنگ ----------

    @Test fun spotlightPlayerContrastSpinAndQueue() {
        // چرخش صفحه فقط هنگام پخش و با انیمیشن روشن؛ مکث/خاموش = ثابت
        assertTrue(SpotlightPlayer.shouldSpin(playing = true, animationsEnabled = true))
        assertFalse(SpotlightPlayer.shouldSpin(playing = false, animationsEnabled = true))
        assertFalse(SpotlightPlayer.shouldSpin(playing = true, animationsEnabled = false))
        assertTrue(SpotlightPlayer.MIN_TOUCH_DP >= 46f)
        // 0.0.37: فاصلهٔ کپسول تا ردیف پایین چسبیده نیست و هر شش
        // کنترل پخش داخل کپسول‌اند
        assertTrue(SpotlightPlayer.CAPSULE_QUIET_GAP_DP >= 16f)
        assertEquals(6, SpotlightPlayer.CAPSULE_CONTROL_COUNT)
        // 0.0.38: ردیف پایین سه کنترل متقارن دارد؛ اکولایزر چپ
        // فیزیکی، قرص وسط و صف راست فیزیکی در هر دو زبان
        assertEquals(3, SpotlightPlayer.QUIET_ROW_CONTROL_COUNT)
        assertEquals(
            Triple(SpotlightPlayer.QuietSide.LEFT,
                SpotlightPlayer.QuietSide.CENTER,
                SpotlightPlayer.QuietSide.RIGHT),
            SpotlightPlayer.quietRowSides())
        // اندازهٔ صفحه در افقی کوچک‌تر از عمودی است و در بازه می‌ماند
        val portrait = SpotlightPlayer.discSizeDp(400f, 800f)
        val landscape = SpotlightPlayer.discSizeDp(800f, 360f)
        assertTrue(portrait in 168f..304f)
        assertTrue(landscape < portrait)
        // 0.0.39 (عکس مرتضی از 0.0.38): عنوان بلند + فونت بزرگ در
        // عمودی بدون هم‌پوشانی جا می‌شود؛ دیسک کوچک‌تر و فونت
        // عنوان تطبیقی می‌شود و مجموع از ارتفاع صفحه نمی‌زند
        val longTitle = "Sami Beigi - In Eshghe I Official Video " +
            "(سامی بیگی - این عشقه)"
        val tight = SpotlightPlayer.layoutPlan(
            widthDp = 400f, heightDp = 800f, fontScale = 1.3f,
            title = longTitle, hasAlbum = true, hasLyricsLine = false)
        assertTrue("disc ${tight.discDp}", tight.discDp < portrait)
        assertTrue("titleSp ${tight.titleSp}", tight.titleSp < 29f)
        assertTrue(tight.titleLines in 1..2)
        assertTrue("total ${tight.totalDp}", tight.totalDp <= 800f + 0.5f)
        assertFalse(tight.needsScroll)
        // عنوان کوتاه با فونت عادی: دیسک بزرگ و فونت کامل می‌ماند
        val roomy = SpotlightPlayer.layoutPlan(
            widthDp = 400f, heightDp = 800f, fontScale = 1.0f,
            title = "Del Sookhteh", hasAlbum = true, hasLyricsLine = false)
        assertEquals(29f, roomy.titleSp, 0.01f)
        assertTrue(roomy.discDp > tight.discDp)
        assertTrue(roomy.totalDp <= 800f + 0.5f)
        // افقی با فونت بزرگ: یا جا می‌شود یا اسکرول محتوا اعلام
        // می‌شود، ولی دیسک از حداقل و عرض صفحه بزرگ‌تر نمی‌شود
        val land = SpotlightPlayer.layoutPlan(
            widthDp = 800f, heightDp = 360f, fontScale = 1.3f,
            title = longTitle, hasAlbum = true, hasLyricsLine = true)
        assertTrue(land.discDp <= 800f * 0.74f)
        assertTrue(land.discDp >= SpotlightPlayer.MIN_DISC_DP - 0.5f)
        assertEquals(land.totalDp > 360f + 0.5f, land.needsScroll)
        // شماره‌های صف از ۱ و بدون ردیف ساختگی
        assertEquals(listOf(1, 2, 3), SpotlightPlayer.queueNumbers(3))
        assertTrue(SpotlightPlayer.queueNumbers(0).isEmpty())
        // 0.0.36: قرص کاور بین نمای کاور و متن ترانه جابه‌جا می‌شود و
        // برچسبش نمای جاری است
        assertEquals(SpotlightPlayer.NowPlayingView.COVER,
            SpotlightPlayer.viewOf(lyricsMode = false))
        assertEquals(SpotlightPlayer.NowPlayingView.LYRICS,
            SpotlightPlayer.viewOf(lyricsMode = true))
        assertEquals(SpotlightPlayer.NowPlayingView.LYRICS,
            SpotlightPlayer.viewAfterCoverPill(SpotlightPlayer.NowPlayingView.COVER))
        assertEquals(SpotlightPlayer.NowPlayingView.COVER,
            SpotlightPlayer.viewAfterCoverPill(SpotlightPlayer.NowPlayingView.LYRICS))
        assertEquals("کاور", SpotlightPlayer.coverPillLabelFa(
            SpotlightPlayer.NowPlayingView.COVER))
        assertEquals("متن ترانه", SpotlightPlayer.coverPillLabelFa(
            SpotlightPlayer.NowPlayingView.LYRICS))
        // کنتراست در هر هفت پالت، روشن/تیره و با کاور روشن/تیره/بدون کاور
        val dominants = listOf<Int?>(null, 0xFFFFFFFF.toInt(),
            0xFF000000.toInt(), 0xFFE8B33D.toInt(), 0xFF7DEFFC.toInt())
        for (spec in Palettes.all) for (dark in listOf(true, false))
            for (dom in dominants) {
                val c = SpotlightPlayer.colors(spec, dark, dom)
                val where = "${spec.id} dark=$dark dom=$dom"
                assertTrue("text $where", Contrast.ratio(c.text, c.bgBottom) >= 4.5)
                assertTrue("dim $where", Contrast.ratio(c.dim, c.bgBottom) >= 4.5)
                assertTrue("accent $where", Contrast.ratio(c.accent, c.bgBottom) >= 4.5)
                assertTrue("onAccent $where", Contrast.ratio(c.onAccent, c.accent) >= 4.5)
                assertTrue("capsule icon $where",
                    Contrast.ratio(c.capsuleIcon, c.capsuleBg) >= 3.0)
            }
    }
}
