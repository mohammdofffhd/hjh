package app.moataseem.studio

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private lateinit var packsList: LinearLayout
    private lateinit var search: EditText
    private var selected: String? = null
    private var query = ""
    private var selectedStickerIndex = -1
    private var showingPackDetails = false
    private val bg = Color.rgb(12, 10, 22)
    private val panel = Color.rgb(29, 24, 45)
    private val purple = Color.rgb(139, 92, 246)
    private val muted = Color.rgb(183, 174, 202)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        // Remove the old built-in audio demo pack from existing installations.
        runCatching { PackStore.dir(this, "pack_audio_import_test").deleteRecursively() }
        buildHome()
    }

    private fun hasMediaAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= 34) {
            checkSelfPermission("android.permission.READ_MEDIA_IMAGES") == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission("android.permission.READ_MEDIA_VIDEO") == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED
        } else if (Build.VERSION.SDK_INT >= 33) {
            checkSelfPermission("android.permission.READ_MEDIA_IMAGES") == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission("android.permission.READ_MEDIA_VIDEO") == PackageManager.PERMISSION_GRANTED
        } else {
            checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE") == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestMediaAccess() {
        if (Build.VERSION.SDK_INT >= 34) {
            requestPermissions(arrayOf(
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.READ_MEDIA_VIDEO",
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
            ), 201)
        } else if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.READ_MEDIA_VIDEO"
            ), 201)
        } else {
            requestPermissions(arrayOf("android.permission.READ_EXTERNAL_STORAGE"), 201)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 201) {
            if (hasMediaAccess()) {
                openMediaPicker()
            } else {
                AlertDialog.Builder(this)
                    .setTitle("إذن الوصول للصور والفيديو")
                    .setMessage("اسمح للتطبيق بالوصول إلى الصور والفيديو من إعدادات الهاتف، أو اختر الملفات يدويًا من زر المتابعة.")
                    .setNegativeButton("لاحقًا", null)
                    .setPositiveButton("اختيار الملفات") { _, _ -> openMediaPicker() }
                    .show()
            }
        }
    }

    override fun onBackPressed() {
        if (showingPackDetails) buildHome() else super.onBackPressed()
    }

    private fun buildHome() {
        showingPackDetails = false
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(bg)
        }
        scroll.addView(root)
        setContentView(scroll)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageView(this).apply { setImageResource(R.drawable.app_icon); scaleType = ImageView.ScaleType.CENTER_CROP; background = rounded(panel, 14); clipToOutline = true }, LinearLayout.LayoutParams(dp(54), dp(54)).apply { marginEnd = dp(12) })
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("𝑴𝑶𝑨𝑻𝑨𝑺𝑬𝑬𝑴", 21, Color.WHITE, true))
        brand.addView(label("STICKER STUDIO", 10, 0xffc4a7ff.toInt(), true))
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label("PRO", 11, 0xffe6d5ff.toInt(), true).apply { setPadding(dp(10), dp(6), dp(10), dp(6)); background = rounded(0xff49346b.toInt(), 20) })
        root.addView(top)
        root.addView(label("اصنع ملصقاتك. رتّب حزمك. وشاركها.", 13, muted).apply { setPadding(0, dp(5), 0, dp(18)) })

        val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = rounded(0xff302348.toInt(), 22); setPadding(dp(18), dp(18), dp(18), dp(18)) }
        hero.addView(label("مساحتك الإبداعية ✨", 20, Color.WHITE, true))
        hero.addView(label("حوّل صورك إلى ملصقات عادية أو متحركة، واجمعها في حزم جاهزة لواتساب.", 13, 0xffddd3ed.toInt()).apply { setPadding(0, dp(7), 0, dp(14)) })
        hero.addView(actionButton("＋ إنشاء حزمة جديدة", true) { showCreateDialog() })
        root.addView(hero, full())

        val stats = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(16), 0, dp(18)) }
        val all = PackStore.all(this)
        stat(stats, all.size.toString(), "حزمة")
        stat(stats, all.sumOf { it.stickers.size }.toString(), "ملصق")
        stat(stats, all.count { it.stickers.size >= 3 }.toString(), "جاهزة")
        root.addView(stats)
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(label("مكتبتي", 20, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
        heading.addView(label("حزمك المحفوظة", 11, muted))
        root.addView(heading)
        search = EditText(this).apply {
            hint = "ابحث عن حزمة..."; setHintTextColor(muted); setTextColor(Color.WHITE); textSize = 14f
            setSingleLine(true); setPadding(dp(14), 0, dp(14), 0); background = rounded(panel, 14)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { query = s?.toString()?.trim().orEmpty(); refreshPacks() }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12); bottomMargin = dp(12) })
        packsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(packsList, full())
        root.addView(label("يدعم استيراد عدة صور دفعة واحدة، وصور الغلاف، وملفات Animated WebP، وإرفاق صوت لكل ملصق.", 11, muted).apply { gravity = Gravity.CENTER; setPadding(dp(4), dp(18), dp(4), 0) })
        refreshPacks()
    }

    private fun refreshPacks() {
        if (!::packsList.isInitialized) return
        packsList.removeAllViews()
        val packs = PackStore.all(this).filter { it.name.contains(query, true) || it.publisher.contains(query, true) }
        if (packs.isEmpty()) {
            val empty = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = rounded(panel, 18); setPadding(dp(20), dp(28), dp(20), dp(28)) }
            empty.addView(label(if (query.isBlank()) "ما عندك حزم لسه 🌱" else "ما لقينا حزمة بهذا الاسم", 17, Color.WHITE, true))
            empty.addView(label(if (query.isBlank()) "ابدأ بإنشاء أول حزمة، وستظهر هنا دائمًا." else "جرّب كلمة بحث ثانية.", 12, muted).apply { setPadding(0, dp(7), 0, dp(12)) })
            if (query.isBlank()) empty.addView(actionButton("إنشاء أول حزمة", true) { showCreateDialog() })
            packsList.addView(empty, full())
            return
        }
        packs.forEach { p ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = rounded(panel, 18); setPadding(dp(12), dp(12), dp(12), dp(12)); setOnClickListener { showPackDetails(p.id) } }
            val cover = ImageView(this).apply {
                val f = java.io.File(PackStore.dir(this@MainActivity, p.id), "tray.png")
                if (f.exists()) setImageBitmap(BitmapFactory.decodeFile(f.absolutePath)) else setImageResource(R.drawable.ic_launcher)
                scaleType = ImageView.ScaleType.CENTER_CROP; background = rounded(0xff47345f.toInt(), 14); clipToOutline = true
            }
            card.addView(cover, LinearLayout.LayoutParams(dp(68), dp(68)))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(6), 0) }
            info.addView(label(p.name, 16, Color.WHITE, true))
            info.addView(label(p.publisher, 11, muted).apply { setPadding(0, dp(3), 0, dp(6)) })
            val ready = p.stickers.size >= 3
            info.addView(label(p.stickers.size.toString() + "/60 ملصق  •  " + if (ready) "جاهزة لواتساب" else "تحتاج " + (3 - p.stickers.size) + " ملصقات", 11, if (ready) 0xff83dfb0.toInt() else 0xffffc779.toInt()))
            card.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(label("›", 28, muted))
            packsList.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun showCreateDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        box.addView(label("اختر نوع الملصقات", 14, muted, true).apply {
            setPadding(0, dp(4), 0, dp(8))
        })
        val modes = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val staticMode = RadioButton(this).apply {
            id = 1; text = "ملصقات ثابتة  •  صور"; setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(purple)
            isChecked = true
        }
        val animatedMode = RadioButton(this).apply {
            id = 2; text = "ملصقات متحركة  •  فيديو / GIF"; setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(purple)
        }
        val audioMode = RadioButton(this).apply {
            id = 3; text = "إرفاق صوت بملصق موجود"; setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(purple)
        }
        modes.addView(staticMode); modes.addView(animatedMode); modes.addView(audioMode)
        box.addView(modes)
        val name = field("اسم الحزمة")
        val author = field("اسم الناشر")
        box.addView(name, full()); box.addView(author, full())
        modes.setOnCheckedChangeListener { _, checkedId ->
            val creating = checkedId != 3
            name.visibility = if (creating) android.view.View.VISIBLE else android.view.View.GONE
            author.visibility = if (creating) android.view.View.VISIBLE else android.view.View.GONE
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("صناعة الملصقات")
            .setView(box)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("متابعة", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                when (modes.checkedRadioButtonId) {
                    3 -> {
                        val packs = PackStore.all(this)
                        if (packs.isEmpty()) {
                            toast("أنشئ حزمة أولًا، ثم أرفق الصوت بملصقاتها")
                            return@setOnClickListener
                        }
                        dialog.dismiss()
                        val labels = packs.map {
                            it.name + "  •  " + it.stickers.size + " ملصق"
                        }.toTypedArray()
                        AlertDialog.Builder(this)
                            .setTitle("اختر الحزمة")
                            .setItems(labels) { _, index -> showSoundStickerPicker(packs[index].id) }
                            .setNegativeButton("إلغاء", null)
                            .show()
                    }
                    else -> {
                        val n = name.text.toString().trim()
                        val a = author.text.toString().trim()
                        if (n.isBlank() || a.isBlank()) {
                            toast("اكتب اسم الحزمة والناشر")
                        } else if (n.length > 128 || a.length > 128) {
                            toast("اسم الحزمة والناشر يجب ألا يتجاوزا 128 حرفًا")
                        } else {
                            val animated = modes.checkedRadioButtonId == 2
                            val p = PackStore.create(this, n, a, animated)
                            selected = p.id
                            dialog.dismiss()
                            refreshPacks()
                            if (animated) {
                                toast("اختر فيديو أو GIF أو Animated WebP")
                            } else {
                                toast("اختر الصور التي تريد تحويلها إلى ملصقات")
                            }
                            pickerMedia(true)
                        }
                    }
                }
            }
        }
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.90f).toInt(), -2)
    }

    private fun showPackDetails(id: String) {
        showingPackDetails = true
        val p = runCatching { PackStore.read(this, id) }.getOrNull() ?: return
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
            setBackgroundColor(bg)
        }
        scroll.addView(root)
        setContentView(scroll)

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(actionButton("‹ رجوع", false) { buildHome() }, LinearLayout.LayoutParams(dp(94), dp(44)))
        top.addView(label(p.name, 19, Color.WHITE, true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
        root.addView(top)
        root.addView(label(p.publisher + "  •  " + if (p.animated) "ملصقات متحركة" else "ملصقات عادية", 12, muted).apply { setPadding(0, dp(8), 0, dp(4)) })
        root.addView(label("${p.stickers.size} / 60 ملصقًا", 14, 0xffc6a8ff.toInt(), true).apply { setPadding(0, 0, 0, dp(14)) })
        root.addView(actionButton("＋ إضافة ملصقات", true) {
            selected = id
            pickerMedia(true)
        })
        root.addView(actionButton("إدارة الحزمة وإعداداتها", false) { showPackActions(id) })

        val grid = android.widget.GridLayout(this).apply { columnCount = 3; useDefaultMargins = false }
        p.stickers.forEachIndexed { index, sticker ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = rounded(panel, 14)
                setPadding(dp(7), dp(7), dp(7), dp(7))
            }
            val f = java.io.File(PackStore.dir(this@MainActivity, id), sticker.file)
            val image = ImageView(this@MainActivity).apply {
                if (f.exists()) setImageBitmap(BitmapFactory.decodeFile(f.absolutePath))
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(Color.WHITE)
                setOnClickListener {
                    val big = ImageView(this@MainActivity).apply {
                        if (f.exists()) setImageBitmap(BitmapFactory.decodeFile(f.absolutePath))
                        adjustViewBounds = true
                    }
                    AlertDialog.Builder(this@MainActivity).setTitle("ملصق ${index + 1}").setView(big)
                        .setPositiveButton("إغلاق", null).show()
                }
            }
            cell.addView(image, LinearLayout.LayoutParams(-1, dp(100)))
            cell.addView(label("ملصق ${index + 1}", 11, Color.WHITE, true).apply { setPadding(0, dp(6), 0, dp(4)) })
            val controls = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            val soundButton = TextView(this@MainActivity).apply {
                text = if (sticker.sound == null) "♫ صوت" else "♫ مرفق"
                textSize = 10f; setTextColor(0xffd9c4ff.toInt()); gravity = Gravity.CENTER
                setPadding(dp(5), dp(7), dp(5), dp(7))
                setOnClickListener { selected = id; selectedStickerIndex = index; picker(102, "audio/*") }
            }
            val deleteButton = TextView(this@MainActivity).apply {
                text = "حذف"; textSize = 10f; setTextColor(0xffff9b9b.toInt()); gravity = Gravity.CENTER
                setPadding(dp(5), dp(7), dp(5), dp(7))
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity).setTitle("حذف الملصق؟")
                        .setMessage("سيتم حذف هذا الملصق من الحزمة.")
                        .setNegativeButton("إلغاء", null)
                        .setPositiveButton("حذف") { _, _ ->
                            PackStore.removeSticker(this@MainActivity, id, index)
                            showPackDetails(id); refreshPacks(); toast("تم حذف الملصق")
                        }.show()
                }
            }
            controls.addView(soundButton); controls.addView(deleteButton); cell.addView(controls)
            val lp = android.widget.GridLayout.LayoutParams().apply {
                width = 0; height = -2; columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            grid.addView(cell, lp)
        }
        root.addView(grid, full())
        if (p.stickers.isEmpty()) root.addView(label("لسه ما أضفت ملصقات. اضغط إضافة ملصقات للبدء.", 13, muted).apply { setPadding(0, dp(18), 0, 0) })
        root.addView(actionButton("إضافة الحزمة إلى واتساب", true) { addToWhatsApp(PackStore.read(this, id)) })
        root.addView(actionButton("تشخيص رفض واتساب وعرض السبب", false) { showProviderDiagnostics() })
    }

    private fun showProviderDiagnostics() {
        val report = ProviderDiagnostics.read(this).ifBlank { "لا يوجد سجل بعد. اضغط إضافة الحزمة إلى واتساب، انتظر ظهور الرفض، ثم افتح التقرير." }
        val view = android.widget.TextView(this).apply {
            text = report
            textSize = 11f
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val scroll = ScrollView(this).apply { addView(view) }
        AlertDialog.Builder(this)
            .setTitle("تقرير تشخيص واتساب")
            .setView(scroll)
            .setPositiveButton("نسخ التقرير") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("WhatsApp diagnostics", report))
                toast("تم نسخ التقرير. الصقه هنا")
            }
            .setNeutralButton("مسح التقرير") { _, _ -> ProviderDiagnostics.clear(this); toast("تم مسح التقرير") }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun showPackActions(id: String) {
        val p = PackStore.read(this, id)
        val options = arrayOf("إضافة صور أو فيديو أو GIF", "اختيار صورة غلاف", "إرفاق صوت لملصق", "إضافة الحزمة إلى واتساب", "تعديل اسم الحزمة والناشر", "نسخ الحزمة", "حذف الحزمة")
        AlertDialog.Builder(this).setTitle("إدارة الحزمة").setItems(options) { _, which ->
            selected = id
            when (which) {
                0 -> pickerMedia(true)
                1 -> picker(103, "image/*")
                2 -> showSoundStickerPicker(id)
                3 -> addToWhatsApp(p)
                4 -> renamePack(id)
                5 -> duplicatePack(id)
                6 -> AlertDialog.Builder(this).setTitle("حذف الحزمة؟").setMessage("سيتم حذف الحزمة وملصقاتها من هذا التطبيق.").setNegativeButton("إلغاء", null).setPositiveButton("حذف") { _, _ -> PackStore.dir(this, id).deleteRecursively(); refreshPacks(); toast("تم حذف الحزمة") }.show()
            }
        }.show()
    }

    private fun renamePack(id: String) {
        val p = PackStore.read(this, id)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), 0, dp(20), 0) }
        val name = field("اسم الحزمة").apply { setText(p.name) }
        val author = field("اسم الناشر").apply { setText(p.publisher) }
        box.addView(name, full()); box.addView(author, full())
        AlertDialog.Builder(this).setTitle("تعديل بيانات الحزمة").setView(box).setNegativeButton("إلغاء", null).setPositiveButton("حفظ") { _, _ ->
            val n = name.text.toString().trim(); val a = author.text.toString().trim()
            if (n.isNotBlank() && a.isNotBlank() && n.length <= 128 && a.length <= 128) { PackStore.save(this, p.copy(name = n, publisher = a, version = System.currentTimeMillis().toString())); refreshPacks(); toast("تم تحديث بيانات الحزمة") }
            else toast("اكتب الاسم والناشر، ولا يتجاوز أي منهما 128 حرفًا")
        }.show()
    }

    private fun duplicatePack(id: String) {
        try {
            val source = PackStore.read(this, id)
            val copy = PackStore.create(this, source.name + " - نسخة", source.publisher, source.animated)
            val from = PackStore.dir(this, id)
            val to = PackStore.dir(this, copy.id)
            from.listFiles()?.filter { it.name != "pack.json" }?.forEach { it.copyTo(java.io.File(to, it.name), overwrite = true) }
            PackStore.save(this, copy.copy(stickers = source.stickers.toMutableList()))
            refreshPacks()
            toast("تم نسخ الحزمة بكل ملصقاتها")
        } catch (e: Exception) { toast(e.message ?: "تعذر نسخ الحزمة") }
    }

    private fun addToWhatsApp(p: Pack) {
        ProviderDiagnostics.clear(this)
        ProviderDiagnostics.log(this, "EXPORT_START pack=${p.id} name=${p.name} animated=${p.animated} stickers=${p.stickers.size} sounds=${p.stickers.count { it.sound != null }}")
        if (p.stickers.size < 3) { toast("أضف 3 ملصقات على الأقل"); return }
        try {
            PackStore.validateForWhatsApp(this, p.id)
            ProviderDiagnostics.log(this, "APP_VALIDATION_OK")
            verifyWhatsAppProvider(p)
            ProviderDiagnostics.log(this, "APP_PROVIDER_PREFLIGHT_OK")
        } catch (e: Exception) {
            toast(e.message ?: "تعذر تجهيز الحزمة لواتساب")
            return
        }

        val partsCount = (p.stickers.size + 29) / 30
        if (partsCount <= 1) { startWhatsAppPack(p.id, p.name); return }

        val baseSize = p.stickers.size / partsCount
        val extra = p.stickers.size % partsCount
        var start = 1
        val labels = Array(partsCount) { index ->
            val size = baseSize + if (index < extra) 1 else 0
            val end = start + size - 1
            val label = "الحزمة ${index + 1}  •  الملصقات $start–$end"
            start = end + 1
            label
        }
        AlertDialog.Builder(this)
            .setTitle("الحزمة كبيرة لواتساب")
            .setMessage("واتساب يسمح بحد أقصى 30 ملصقًا في الحزمة الواحدة. قسمتها لك تلقائيًا؛ اختر الجزء الذي تريد إضافته.")
            .setItems(labels) { _, which ->
                val suffix = " (${which + 1}/$partsCount)"
                val exportName = p.name.take(128 - suffix.length) + suffix
                startWhatsAppPack("${p.id}_part_${which + 1}", exportName)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun verifyWhatsAppProvider(p: Pack) {
        val authority = BuildConfig.CONTENT_PROVIDER_AUTHORITY
        val resolver = contentResolver
        val meta = Uri.parse("content://$authority/metadata/${p.id}")
        val stickerList = Uri.parse("content://$authority/stickers/${p.id}")

        val metadataType = resolver.getType(meta)
        require(metadataType == "vnd.android.cursor.item/vnd.$authority.metadata") {
            "خلل في نوع بيانات الحزمة: $metadataType"
        }
        resolver.query(meta, null, null, null, null).use { cursor ->
            require(cursor != null && cursor.moveToFirst()) { "مزوّد واتساب لا يعرض بيانات الحزمة" }
            require(cursor.getString(cursor.getColumnIndexOrThrow("sticker_pack_identifier")) == p.id) {
                "معرّف الحزمة لا يطابق بيانات واتساب"
            }
            require(cursor.getString(cursor.getColumnIndexOrThrow("sticker_pack_icon")) == "tray.png") {
                "اسم غلاف الحزمة غير صحيح"
            }
        }

        val stickersType = resolver.getType(stickerList)
        require(stickersType == "vnd.android.cursor.dir/vnd.$authority.stickers") {
            "خلل في نوع قائمة الملصقات: $stickersType"
        }
        resolver.query(stickerList, null, null, null, null).use { cursor ->
            require(cursor != null && cursor.count == p.stickers.size) {
                "واتساب لا يستطيع قراءة قائمة الملصقات كاملة"
            }
            val fileColumn = cursor.getColumnIndexOrThrow("sticker_file_name")
            val soundColumn = cursor.getColumnIndex("sticker_sound_file_name")
            require(soundColumn >= 0) { "مزوّد الملصقات لا يعرض عمود ملفات الصوت" }
            val exportedSounds = mutableMapOf<String, String?>()
            while (cursor.moveToNext()) {
                exportedSounds[cursor.getString(fileColumn)] = cursor.getString(soundColumn)
            }
            require(exportedSounds.size == p.stickers.size && p.stickers.all { exportedSounds[it.file] == it.sound }) {
                "أسماء ملفات الصوت لا تطابق الملصقات المحفوظة"
            }
        }

        val assets = listOf("tray.png") + p.stickers.map { it.file } + p.stickers.mapNotNull { it.sound }
        assets.forEach { name ->
            val uri = Uri.parse("content://$authority/stickers_asset/${p.id}/$name")
            val expectedType = when {
                name == "tray.png" -> "image/png"
                name.endsWith(".m4a") -> "audio/mp4"
                name.endsWith(".opus") -> "audio/ogg"
                else -> "image/webp"
            }
            require(resolver.getType(uri) == expectedType) {
                "نوع ملف غير صحيح داخل المزوّد: $name"
            }
            resolver.openAssetFileDescriptor(uri, "r").use { descriptor ->
                require(descriptor != null) { "تعذر فتح الملف الذي سيقرأه واتساب: $name" }
            }
        }
    }

    private fun startWhatsAppPack(packId: String, packName: String) {
        try {
            ProviderDiagnostics.log(this, "ADD_INTENT_SENT pack=$packId name=$packName authority=${BuildConfig.CONTENT_PROVIDER_AUTHORITY}")
            startActivityForResult(Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK")
                .putExtra("sticker_pack_id", packId)
                .putExtra("sticker_pack_authority", BuildConfig.CONTENT_PROVIDER_AUTHORITY)
                .putExtra("sticker_pack_name", packName), 200)
        } catch (_: Exception) { toast("تأكد من تثبيت واتساب وتحديثه") }
    }

    private fun pickerMedia(multiple: Boolean = false) {
        if (!hasMediaAccess()) {
            requestMediaAccess()
            return
        }
        openMediaPicker(multiple)
    }

    private fun openMediaPicker(multiple: Boolean = true) {
        val intent = Intent(Intent.ACTION_GET_CONTENT)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*", "image/gif"))
            .addCategory(Intent.CATEGORY_OPENABLE)
        intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        if (multiple) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(Intent.createChooser(intent, "اختر الصور أو الفيديوهات"), 101)
        } catch (e: Exception) {
            val fallback = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*", "image/gif"))
                .addCategory(Intent.CATEGORY_OPENABLE)
            if (multiple) fallback.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            startActivityForResult(fallback, 101)
        }
    }

    private fun picker(code: Int, type: String, multiple: Boolean = false) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).setType(type).addCategory(Intent.CATEGORY_OPENABLE)
        if (multiple) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        startActivityForResult(i, code)
    }

    private fun showSoundStickerPicker(id: String) {
        val pack = PackStore.read(this, id)
        if (pack.stickers.isEmpty()) { toast("أضف ملصقًا أولًا"); return }
        val labels = pack.stickers.mapIndexed { index, sticker ->
            "ملصق ${index + 1}" + if (sticker.sound == null) "  •  بدون صوت" else "  •  صوت مرفق"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("اختر الملصق لإرفاق الصوت")
            .setItems(labels) { _, index ->
                selected = id
                selectedStickerIndex = index
                picker(102, "audio/*")
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun importSelectedMedia(id: String, uris: List<Uri>) {
        if (uris.isEmpty()) { toast("لم يتم اختيار ملفات"); return }
        val pack = PackStore.read(this, id)
        val containsMotion = uris.any { PackStore.requiresAnimatedPack(this, it) }
        if (containsMotion && !pack.animated) {
            AlertDialog.Builder(this)
                .setTitle("تحويل الحزمة إلى متحركة؟")
                .setMessage("واتساب لا يسمح بخلط الملصقات الثابتة والمتحركة. سأحوّل الملصقات الموجودة إلى صيغة متحركة مع الحفاظ على شكلها، ثم أضيف الفيديو أو GIF.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("تحويل وإضافة") { _, _ ->
                    val progress = ProgressDialog(this).apply {
                        setMessage("جاري تجهيز الحزمة بالخلفية…")
                        setCancelable(false)
                        show()
                    }
                    Thread {
                        val result = runCatching { PackStore.convertToAnimated(this, id) }
                        runOnUiThread {
                            progress.dismiss()
                            result.onSuccess { addMediaNow(id, uris) }
                                .onFailure {
                                    toast(it.message ?: "تعذر تحويل الحزمة")
                                    showPackDetails(id)
                                }
                        }
                    }.start()
                }
                .show()
        } else {
            addMediaNow(id, uris)
        }
    }

    private fun addMediaNow(id: String, uris: List<Uri>) {
        val progress = ProgressDialog(this).apply {
            setTitle("جاري تجهيز الملصقات")
            setMessage("نعالج الملفات بالخلفية حتى لا يتوقف التطبيق…")
            setCancelable(false)
            show()
        }
        Thread {
            var added = 0
            val errors = mutableListOf<String>()
            uris.forEachIndexed { index, uri ->
                try {
                    PackStore.add(this, id, uri)
                    added++
                } catch (e: Exception) {
                    errors.add(e.message ?: "تعذر استيراد الملف")
                }
            }
            runOnUiThread {
                progress.dismiss()
                val message = if (errors.isEmpty()) {
                    "تمت إضافة $added ملصق بنجاح"
                } else {
                    "تمت إضافة $added من ${uris.size}. السبب: ${errors.first()}"
                }
                toast(message)
                refreshPacks()
                showPackDetails(id)
            }
        }.start()
    }

    @Deprecated("legacy picker")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 200) {
            ProviderDiagnostics.log(this, "WHATSAPP_ACTIVITY_RESULT resultCode=$res dataPresent=${data != null}")
            if (res != RESULT_OK) toast("واتساب أعاد رفضًا أو إلغاء. افتح تقرير التشخيص لمعرفة ما قرأه.")
            return
        }
        if (res != RESULT_OK || data == null) return
        val id = selected ?: return
        try {
            when (req) {
                101 -> {
                    val uris = mutableListOf<Uri>()
                    data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri) }
                    if (uris.isEmpty()) data.data?.let { uris.add(it) }
                    importSelectedMedia(id, uris)
                    return
                }
                102 -> {
                    val audioUri = data.data ?: error("لم يتم اختيار صوت")
                    val progress = ProgressDialog(this).apply {
                        setMessage("جاري تجهيز الصوت…")
                        setCancelable(false)
                        show()
                    }
                    Thread {
                        val result = runCatching { PackStore.soundAt(this, id, selectedStickerIndex, audioUri) }
                        runOnUiThread {
                            progress.dismiss()
                            result.onSuccess {
                                toast("تم تجهيز الصوت وإرفاقه 🔊")
                                showPackDetails(id)
                            }.onFailure { toast(it.message ?: "تعذر استيراد الصوت") }
                        }
                    }.start()
                    return
                }
                103 -> { PackStore.setCover(this, id, data.data ?: error("لم يتم اختيار صورة")); toast("تم تحديث الغلاف 🖼") }
 
            }
        } catch (e: Exception) { toast(e.message ?: "تعذر استيراد الملف") }
        refreshPacks()
        if (req == 101 || req == 103) showPackDetails(id)
    }

    private fun stat(parent: LinearLayout, value: String, caption: String) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = rounded(panel, 14); setPadding(dp(8), dp(12), dp(8), dp(12)) }
        box.addView(label(value, 21, Color.WHITE, true)); box.addView(label(caption, 11, muted))
        parent.addView(box, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
    }

    private fun field(h: String) = EditText(this).apply {
        hint = h; setHintTextColor(muted); setTextColor(Color.WHITE); textSize = 16f; setSingleLine(true)
        setPadding(dp(16), 0, dp(16), 0); background = rounded(panel, 14)
        layoutParams = LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(12) }
    }
    private fun label(s: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size.toFloat(); setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun actionButton(s: String, primary: Boolean, click: () -> Unit) = Button(this).apply {
        text = s; textSize = 13f; isAllCaps = false; setTextColor(Color.WHITE)
        background = rounded(if (primary) purple else 0xff49365f.toInt(), 13); setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(5) }
    }
    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun full() = LinearLayout.LayoutParams(-1, -2)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}