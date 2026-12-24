package com.micmax.ascolta

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/** Small helpers: the whole screen is built in code, with the colours of the theme. */
fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
fun Context.col(id: Int) = ContextCompat.getColor(this, id)

fun Context.roundBg(color: Int, radiusDp: Int = 16, stroke: Int? = null) = GradientDrawable().apply {
    cornerRadius = dp(radiusDp).toFloat(); setColor(color); if (stroke != null) setStroke(dp(1), stroke)
}

fun Context.featureBanner(parent: LinearLayout, eyebrow: String, title: String, subtitle: String, emoji: String) {
    val banner = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundBg(col(R.color.accent), 22)
        setPadding(dp(18), dp(16), dp(16), dp(16))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
    }
    val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
    copy.addView(TextView(this).apply {
        text = eyebrow.uppercase(java.util.Locale.ITALIAN); textSize = 10.5f; letterSpacing = 0.12f
        setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(0xFFDCE6FF.toInt())
    })
    copy.addView(TextView(this).apply {
        text = title; textSize = 21f; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(android.graphics.Color.WHITE); setPadding(0, dp(4), 0, dp(3))
    })
    copy.addView(TextView(this).apply { text = subtitle; textSize = 12.5f; setTextColor(0xFFE7EDFF.toInt()) })
    banner.addView(copy)
    banner.addView(TextView(this).apply { text = emoji; textSize = 34f; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(54), dp(54)))
    parent.addView(banner)
}

fun Context.sectionLabel(parent: LinearLayout, text: String) {
    parent.addView(TextView(this).apply {
        this.text = text; textSize = 12f; letterSpacing = 0.08f; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(col(R.color.muted)); setPadding(dp(6), dp(16), dp(6), dp(6))
    })
}

fun Context.hintLabel(parent: LinearLayout, text: String) {
    parent.addView(TextView(this).apply { this.text = text; textSize = 13.5f; setTextColor(col(R.color.muted)); setPadding(dp(6), dp(4), dp(6), dp(8)) })
}

/** A white card row: round icon, title, small line, tap. */
fun Context.listRow(parent: LinearLayout, icon: String, title: String, sub: String?, onLong: (() -> Unit)? = null, onRemove: (() -> Unit)? = null, image: String? = null, actionIcon: String = "✕", actionLabel: String = "Togli", onClick: () -> Unit): View {
    val r = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = roundBg(col(R.color.card), 18, col(R.color.stroke))
        setPadding(dp(13), dp(11), dp(12), dp(11))
        elevation = dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        if (onLong != null) setOnLongClickListener { onLong(); true }
    }
    val iconBox = android.widget.FrameLayout(this).apply {
        background = roundBg(col(R.color.icbg), 14)
        clipToOutline = true
    }
    iconBox.addView(TextView(this).apply { text = icon; textSize = 21f; gravity = Gravity.CENTER }, android.widget.FrameLayout.LayoutParams(-1, -1))
    if (!image.isNullOrBlank()) iconBox.addView(android.widget.ImageView(this).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; Img.load(image, this) }, android.widget.FrameLayout.LayoutParams(-1, -1))
    r.addView(iconBox, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(12) })
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
    col.addView(TextView(this).apply { text = title; textSize = 15.5f; setTextColor(col(R.color.text)); setTypeface(typeface, android.graphics.Typeface.BOLD); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
    if (!sub.isNullOrBlank()) col.addView(TextView(this).apply { text = sub; textSize = 12.5f; setTextColor(col(R.color.muted)) })
    r.addView(col)
    if (onRemove != null) r.addView(TextView(this).apply {
        text = actionIcon; textSize = if (actionIcon == "✕") 18f else 22f; gravity = Gravity.CENTER; setTextColor(col(R.color.muted)); contentDescription = actionLabel
        setOnClickListener { onRemove() }
    }, LinearLayout.LayoutParams(dp(44), dp(44)))
    parent.addView(r)
    return r
}

/** The big square buttons of the home page. */
fun Context.bigButton(emoji: String, label: String, primary: Boolean, onClick: () -> Unit): View = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
    background = roundBg(if (primary) col(R.color.accent) else col(R.color.card), 18, if (primary) null else col(R.color.stroke))
    setPadding(dp(8), dp(16), dp(8), dp(16)); isClickable = true; setOnClickListener { onClick() }
    addView(TextView(this@bigButton).apply { text = emoji; textSize = 28f; gravity = Gravity.CENTER })
    addView(TextView(this@bigButton).apply {
        text = label; textSize = 14.5f; gravity = Gravity.CENTER; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(if (primary) android.graphics.Color.WHITE else col(R.color.text))
    })
}

/** A row of rounded chips that scrolls sideways. */
fun Context.chipBar(chips: List<Pair<String, () -> Unit>>): View {
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(6), dp(8), dp(6)) }
    chips.forEach { (t, f) ->
        row.addView(TextView(this).apply {
            text = t; textSize = 13f; setTextColor(col(R.color.text)); setPadding(dp(14), dp(11), dp(14), dp(11))
            background = roundBg(col(R.color.icbg), 18, col(R.color.stroke))
            layoutParams = LinearLayout.LayoutParams(-2, dp(44)).apply { marginEnd = dp(7) }
            isClickable = true; isFocusable = true; setOnClickListener { f() }
        })
    }
    return HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        layoutParams = LinearLayout.LayoutParams(-1, dp(56))
        addView(row)
    }
}

fun Context.primaryButton(text: String, onClick: () -> Unit) = TextView(this).apply {
    this.text = text; textSize = 16f; gravity = Gravity.CENTER; setTextColor(android.graphics.Color.WHITE); setTypeface(typeface, android.graphics.Typeface.BOLD)
    background = roundBg(col(R.color.accent), 16); setPadding(dp(12), dp(14), dp(12), dp(14))
    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
    isClickable = true; setOnClickListener { onClick() }
}

object Calc {
    /** «1,5» o «1.5» → 1.5 */
    fun num(s: String?): Double? = s?.trim()?.replace(',', '.')?.toDoubleOrNull()
}

fun Context.field(hint: String, value: String?, number: Boolean = false, multiline: Boolean = false): android.widget.EditText = android.widget.EditText(this).apply {
    this.hint = hint; if (value != null) setText(value)
    inputType = when {
        number -> android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        multiline -> android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        else -> android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
    if (multiline) { minLines = 4; gravity = Gravity.TOP }
}

fun Context.form(vararg views: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4))
    views.forEach { addView(it, LinearLayout.LayoutParams(-1, -2)) }
}

/** Tre riquadri affiancati: titolo, valore, riga piccola. */
fun Context.statRow(vararg tiles: Triple<String, String, String?>): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4))
    tiles.forEach { (label, value, sub) ->
        addView(LinearLayout(this@statRow).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(6), dp(10), dp(6), dp(10))
            background = roundBg(col(R.color.card), 14, col(R.color.stroke))
            addView(TextView(this@statRow).apply { text = label; textSize = 12f; setTextColor(col(R.color.muted)); gravity = Gravity.CENTER })
            addView(TextView(this@statRow).apply { text = value; textSize = 18f; setTextColor(col(R.color.text)); setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER })
            if (sub != null) addView(TextView(this@statRow).apply { text = sub; textSize = 11.5f; setTextColor(col(R.color.muted)); gravity = Gravity.CENTER })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
    }
}

fun Context.progressBar(frac: Double, color: Int): View = android.widget.FrameLayout(this).apply {
    background = roundBg(col(R.color.stroke), 6)
    val f = frac.coerceIn(0.0, 1.0)
    addView(View(this@progressBar).apply { background = roundBg(color, 6) }, android.widget.FrameLayout.LayoutParams(0, -1).also { it.width = 1 })
    post { (getChildAt(0).layoutParams as android.widget.FrameLayout.LayoutParams).width = (width * f).toInt().coerceAtLeast(if (f > 0) dp(6) else 0); getChildAt(0).requestLayout() }
    layoutParams = LinearLayout.LayoutParams(-1, dp(10)).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }
}

/** Una foto da internet (si scarica da sola e resta in memoria). */
object Img {
    private val cache = object : android.util.LruCache<String, android.graphics.Bitmap>(24) {}
    private val exec = java.util.concurrent.Executors.newFixedThreadPool(3)

    private fun fetch(url: String): android.graphics.Bitmap? = runCatching {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 12000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Ascolta/1.4")
        if (c.responseCode !in 200..299) return@runCatching null
        c.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
    }.getOrNull()

    fun load(url: String, into: android.widget.ImageView) {
        into.tag = url
        into.visibility = android.view.View.VISIBLE
        cache.get(url)?.let { into.setImageBitmap(it); return }
        exec.execute {
            var b = fetch(url)
            // molte icone radio sono .ico (Android non le decodifica) o http: riprova in https e col servizio favicon
            if (b == null && url.startsWith("http://")) b = fetch("https://" + url.removePrefix("http://"))
            if (b == null) {
                val host = runCatching { java.net.URI(url).host }.getOrNull()
                if (!host.isNullOrBlank()) b = fetch("https://www.google.com/s2/favicons?domain=$host&sz=128")
            }
            if (b == null) {
                // niente logo: nascondi l'overlay, sotto resta il monogramma/icona di riserva
                into.post { if (into.tag == url) into.visibility = android.view.View.GONE }
                return@execute
            }
            cache.put(url, b)
            into.post { if (into.tag == url) { into.visibility = android.view.View.VISIBLE; into.setImageBitmap(b) } }
        }
    }
}
