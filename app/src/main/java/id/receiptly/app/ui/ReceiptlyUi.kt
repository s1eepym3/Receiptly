package id.receiptly.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import id.receiptly.app.R
import id.receiptly.app.data.ReceiptImages
import java.io.File

object ReceiptlyUi {

    data class FormField(
        val layout: TextInputLayout,
        val edit: TextInputEditText
    ) {
        fun text(): String = edit.text?.toString()?.trim().orEmpty()
        fun rawText(): String = edit.text?.toString().orEmpty()
        fun setError(message: String?) {
            if (message.isNullOrBlank()) {
                layout.error = null
                layout.isErrorEnabled = false
            } else {
                layout.isErrorEnabled = true
                layout.error = message
            }
        }

        fun setInteractive(enabled: Boolean) {
            layout.isEnabled = enabled
            edit.isEnabled = enabled
        }
    }

    fun Context.dp(n: Int): Int = (n * resources.displayMetrics.density + 0.5f).toInt()

    fun Context.color(id: Int): Int = ContextCompat.getColor(this, id)

    fun Context.tinted(id: Int, alpha: Int): Int = ColorUtils.setAlphaComponent(color(id), alpha)

    fun Context.surfaceDrawable(
        colorRes: Int,
        radiusDp: Int = 18,
        strokeColorRes: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        setColor(color(colorRes))
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColorRes != null) {
            setStroke(dp(strokeWidthDp), color(strokeColorRes))
        }
    }

    fun Context.rippleSurface(
        colorRes: Int?,
        radiusDp: Int,
        strokeColorRes: Int? = null,
        insetDp: Int = 0,
        rippleBaseRes: Int = R.color.text
    ): Drawable {
        val shape = GradientDrawable().apply {
            setColor(if (colorRes != null) color(colorRes) else Color.TRANSPARENT)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColorRes != null) {
                setStroke(dp(1), color(strokeColorRes))
            }
        }
        val mask = GradientDrawable().apply {
            setColor(Color.BLACK)
            cornerRadius = dp(radiusDp).toFloat()
        }
        return RippleDrawable(
            ColorStateList.valueOf(tinted(rippleBaseRes, 48)),
            InsetDrawable(shape, dp(insetDp)),
            InsetDrawable(mask, dp(insetDp))
        )
    }

    fun Context.wordmarkView(title: String, sizeSp: Float = 24f): TextView = TextView(this).apply {
        textSize = sizeSp
        setTypeface(typeface, Typeface.BOLD)
        letterSpacing = -0.05f
        val txt = SpannableString(title)
        if (title.isNotEmpty()) {
            txt.setSpan(
                ForegroundColorSpan(color(R.color.gold)),
                title.length - 1,
                title.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            txt.setSpan(
                ForegroundColorSpan(color(R.color.text)),
                0,
                title.length - 1,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        text = txt
        setPadding(0, dp(2), 0, dp(2))
    }

    fun Context.eyebrowText(text: String, colorRes: Int = R.color.muted): TextView = TextView(this).apply {
        this.text = text
        textSize = 11f
        isAllCaps = true
        letterSpacing = 0.1f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(color(colorRes))
        setPadding(0, dp(2), 0, dp(2))
    }

    fun Context.labelText(
        text: String,
        sizeSp: Int = 14,
        bold: Boolean = false,
        colorRes: Int = R.color.text
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = sizeSp.toFloat()
        setTextColor(color(colorRes))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        if (sizeSp <= 15 && !bold) setLineSpacing(0f, 1.2f)
        setPadding(0, dp(3), 0, dp(3))
    }

    fun Context.sectionHeading(text: String, colorRes: Int = R.color.text): TextView =
        labelText(text, 18, true, colorRes).apply { letterSpacing = -0.02f }

    fun Context.pillBadge(
        text: String,
        textColorRes: Int,
        fillColorRes: Int,
        contentDesc: String? = null
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = 10f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(color(textColorRes))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        if (contentDesc != null) contentDescription = contentDesc
        setPadding(dp(8), dp(3), dp(8), dp(3))
        background = GradientDrawable().apply {
            setColor(tinted(fillColorRes, 36))
            cornerRadius = dp(10).toFloat()
        }
    }

    fun Context.column(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
    }

    fun Context.horizontal(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun Context.addTo(box: LinearLayout, view: View, gapDp: Int = 10) {
        box.addView(
            view,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(gapDp) }
        )
    }

    fun Context.surfaceCard(
        box: LinearLayout,
        colorRes: Int = R.color.card,
        strokeRes: Int? = if (colorRes == R.color.card || colorRes == R.color.surface) R.color.outline else null,
        radiusDp: Int = 20,
        padH: Int = 16,
        padV: Int = 14,
        gapDp: Int = 12,
        block: (LinearLayout) -> Unit
    ): LinearLayout {
        val v = column()
        v.background = surfaceDrawable(colorRes, radiusDp, strokeRes)
        v.setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
        block(v)
        addTo(box, v, gapDp)
        return v
    }

    fun Context.tappableCard(
        radiusDp: Int = 20,
        colorRes: Int = R.color.surface,
        strokeRes: Int = R.color.outline,
        strokeWidthDp: Int = 1,
        onClick: () -> Unit
    ): MaterialCardView = MaterialCardView(this).apply {
        radius = dp(radiusDp).toFloat()
        setCardBackgroundColor(color(colorRes))
        strokeColor = color(strokeRes)
        strokeWidth = dp(strokeWidthDp)
        cardElevation = 0f
        isClickable = true
        isFocusable = true
        rippleColor = ColorStateList.valueOf(tinted(R.color.text, 32))
        setOnClickListener { onClick() }
    }

    fun Context.iconTile(
        iconRes: Int,
        tintRes: Int,
        fillRes: Int,
        sizeDp: Int = 36,
        iconSizeDp: Int = 20
    ): ImageView = ImageView(this).apply {
        setImageResource(iconRes)
        imageTintList = ColorStateList.valueOf(color(tintRes))
        scaleType = ImageView.ScaleType.FIT_CENTER
        val pad = dp((sizeDp - iconSizeDp) / 2)
        setPadding(pad, pad, pad, pad)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = GradientDrawable().apply {
            setColor(tinted(fillRes, 41))
            cornerRadius = dp(12).toFloat()
        }
    }

    fun Context.dividerLine(box: LinearLayout, verticalGapDp: Int = 14) {
        val line = View(this).apply {
            setBackgroundColor(color(R.color.outline))
            alpha = 0.7f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        box.addView(
            line,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(verticalGapDp / 2)
                bottomMargin = dp(verticalGapDp)
            }
        )
    }

    fun Context.headerIconButton(
        iconRes: Int,
        contentDesc: String,
        onClick: () -> Unit
    ): ImageButton = ImageButton(this).apply {
        setImageResource(iconRes)
        imageTintList = ColorStateList.valueOf(color(R.color.text))
        background = rippleSurface(R.color.surface, 14, R.color.outline, 4)
        setPadding(dp(14), dp(14), dp(14), dp(14))
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = contentDesc
        setOnClickListener { onClick() }
    }

    fun Context.primaryButton(
        text: String,
        colorRes: Int = R.color.gold,
        iconRes: Int? = null,
        onClick: () -> Unit
    ): MaterialButton = MaterialButton(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(52)
        minimumHeight = dp(52)
        cornerRadius = dp(14)
        backgroundTintList = ColorStateList.valueOf(color(colorRes))
        val useTextOnSurface = colorRes == R.color.elevated || colorRes == R.color.card || colorRes == R.color.surface
        val fg = color(if (useTextOnSurface) R.color.text else R.color.ink)
        setTextColor(fg)
        rippleColor = ColorStateList.valueOf(tinted(if (useTextOnSurface) R.color.text else R.color.ink, 40))
        if (iconRes != null) {
            icon = ContextCompat.getDrawable(this@primaryButton, iconRes)
            iconTint = ColorStateList.valueOf(fg)
            iconSize = dp(18)
            iconPadding = dp(8)
        }
        setOnClickListener { onClick() }
    }

    fun Context.secondaryButton(
        text: String,
        iconRes: Int? = null,
        onClick: () -> Unit
    ): MaterialButton = MaterialButton(
        this,
        null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle
    ).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(48)
        minimumHeight = dp(48)
        cornerRadius = dp(14)
        backgroundTintList = ColorStateList.valueOf(color(R.color.elevated))
        strokeColor = ColorStateList.valueOf(color(R.color.outline))
        strokeWidth = dp(1)
        setTextColor(color(R.color.text))
        rippleColor = ColorStateList.valueOf(tinted(R.color.text, 36))
        if (iconRes != null) {
            icon = ContextCompat.getDrawable(this@secondaryButton, iconRes)
            iconTint = ColorStateList.valueOf(color(R.color.text))
            iconSize = dp(18)
            iconPadding = dp(8)
        }
        setOnClickListener { onClick() }
    }

    fun Context.outlinedButton(
        text: String,
        strokeColorRes: Int = R.color.outline,
        textColorRes: Int = R.color.text,
        iconRes: Int? = null,
        onClick: () -> Unit
    ): MaterialButton = MaterialButton(
        this,
        null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle
    ).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(48)
        minimumHeight = dp(48)
        cornerRadius = dp(14)
        strokeColor = ColorStateList.valueOf(color(strokeColorRes))
        strokeWidth = dp(1)
        setTextColor(color(textColorRes))
        rippleColor = ColorStateList.valueOf(tinted(textColorRes, 40))
        if (iconRes != null) {
            icon = ContextCompat.getDrawable(this@outlinedButton, iconRes)
            iconTint = ColorStateList.valueOf(color(textColorRes))
            iconSize = dp(18)
            iconPadding = dp(8)
        }
        setOnClickListener { onClick() }
    }

    fun Context.textActionButton(
        text: String,
        textColorRes: Int = R.color.accent_gold,
        onClick: () -> Unit
    ): MaterialButton = MaterialButton(
        this,
        null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle
    ).apply {
        this.text = text
        isAllCaps = false
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(48)
        minimumHeight = dp(48)
        insetTop = dp(2)
        insetBottom = dp(2)
        cornerRadius = dp(12)
        strokeWidth = 0
        backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
        setPadding(dp(10), 0, dp(10), 0)
        setTextColor(color(textColorRes))
        rippleColor = ColorStateList.valueOf(tinted(textColorRes, 40))
        setOnClickListener { onClick() }
    }

    fun Context.destructiveButton(
        text: String,
        iconRes: Int? = null,
        onClick: () -> Unit
    ): MaterialButton = MaterialButton(
        this,
        null,
        com.google.android.material.R.attr.materialButtonOutlinedStyle
    ).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(50)
        minimumHeight = dp(50)
        cornerRadius = dp(14)
        backgroundTintList = ColorStateList.valueOf(tinted(R.color.coral, 20))
        strokeColor = ColorStateList.valueOf(color(R.color.coral))
        strokeWidth = dp(1)
        setTextColor(color(R.color.accent_coral))
        rippleColor = ColorStateList.valueOf(tinted(R.color.coral, 48))
        if (iconRes != null) {
            icon = ContextCompat.getDrawable(this@destructiveButton, iconRes)
            iconTint = ColorStateList.valueOf(color(R.color.accent_coral))
            iconSize = dp(18)
            iconPadding = dp(8)
        }
        setOnClickListener { onClick() }
    }

    fun Context.formField(
        box: LinearLayout,
        hint: String,
        value: String = "",
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        isPassword: Boolean = false,
        helperText: String? = null,
        imeOptions: Int = EditorInfo.IME_ACTION_NEXT,
        autofillHint: String? = null,
        boxBgColorRes: Int = R.color.surface,
        gapDp: Int = 12,
        leadingIconRes: Int? = null,
        clearable: Boolean = false,
        addToContainer: Boolean = true,
        onImeDone: (() -> Unit)? = null
    ): FormField {
        val radius = dp(14).toFloat()
        val strokeStates = ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_focused),
                intArrayOf()
            ),
            intArrayOf(color(R.color.accent_gold), color(R.color.outline))
        )
        val layout = TextInputLayout(this).apply {
            this.hint = hint
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            boxBackgroundColor = color(boxBgColorRes)
            setBoxCornerRadii(radius, radius, radius, radius)
            setBoxStrokeColorStateList(strokeStates)
            defaultHintTextColor = ColorStateList.valueOf(color(R.color.muted))
            hintTextColor = ColorStateList.valueOf(color(R.color.accent_gold))
            setErrorTextColor(ColorStateList.valueOf(color(R.color.accent_coral)))
            boxStrokeErrorColor = ColorStateList.valueOf(color(R.color.accent_coral))
            isErrorEnabled = false
            if (leadingIconRes != null) {
                startIconDrawable = ContextCompat.getDrawable(this@formField, leadingIconRes)
                setStartIconTintList(ColorStateList.valueOf(color(R.color.muted)))
            }
            if (!helperText.isNullOrBlank()) {
                isHelperTextEnabled = true
                this.helperText = helperText
                setHelperTextColor(ColorStateList.valueOf(color(R.color.muted)))
            }
            if (isPassword) {
                endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
                setEndIconTintList(ColorStateList.valueOf(color(R.color.muted)))
                endIconContentDescription = getString(R.string.auth_password_toggle_desc)
            } else if (clearable) {
                endIconMode = TextInputLayout.END_ICON_CLEAR_TEXT
                setEndIconTintList(ColorStateList.valueOf(color(R.color.muted)))
                endIconContentDescription = getString(R.string.archive_search_clear)
            }
        }
        val edit = TextInputEditText(layout.context).apply {
            setText(value)
            this.inputType = if (isPassword) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                inputType
            }
            typeface = Typeface.SANS_SERIF
            setTextColor(color(R.color.text))
            setSingleLine(true)
            minHeight = dp(52)
            this.imeOptions = imeOptions
            if (autofillHint != null) {
                setAutofillHints(autofillHint)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (layout.error != null) {
                        layout.error = null
                        layout.isErrorEnabled = false
                    }
                }
                override fun afterTextChanged(s: Editable?) {}
            })
            if (onImeDone != null) {
                setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                        onImeDone()
                        true
                    } else {
                        false
                    }
                }
            }
        }
        layout.addView(edit)
        if (addToContainer) {
            addTo(box, layout, gapDp)
        }
        return FormField(layout, edit)
    }

    fun Context.compactIconButton(
        iconRes: Int,
        tintRes: Int = R.color.text,
        fillRes: Int = R.color.elevated,
        strokeRes: Int? = R.color.outline,
        contentDesc: String,
        onClick: () -> Unit
    ): ImageButton = ImageButton(this).apply {
        setImageResource(iconRes)
        imageTintList = ColorStateList.valueOf(color(tintRes))
        background = rippleSurface(fillRes, 12, strokeRes, 2, tintRes)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = contentDesc
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        setOnClickListener { onClick() }
    }

    fun Context.showPhotoDialog(
        photo: File,
        title: String = getString(R.string.receipt_photo_attached),
        onExternalOpen: (() -> Unit)? = null
    ) {
        val bmp = ReceiptImages.decodeBoundedBitmap(photo, 1440)
        if (bmp == null) {
            MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(getString(R.string.receipt_photo_missing))
                .setPositiveButton(getString(R.string.ui_text_66), null)
                .show()
            return
        }
        val wrap = column().apply {
            setPadding(dp(16), dp(12), dp(16), dp(4))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val img = ImageView(this).apply {
            setImageBitmap(bmp)
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = title
            background = surfaceDrawable(R.color.ink, 14, R.color.outline)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        wrap.addView(img, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(420)))
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(wrap)
            .setPositiveButton(getString(R.string.ui_text_66), null)
        if (onExternalOpen != null) {
            builder.setNeutralButton(getString(R.string.receipt_open_external)) { _, _ -> onExternalOpen() }
        }
        val dialog = builder.create()
        dialog.setOnDismissListener { if (!bmp.isRecycled) bmp.recycle() }
        dialog.show()
    }

    fun Context.showRawTextDialog(title: String, raw: String) {
        val scroll = ScrollView(this).apply {
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val tv = TextView(this).apply {
            text = raw
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(color(R.color.text))
            setTextIsSelectable(true)
            setLineSpacing(0f, 1.25f)
        }
        scroll.addView(tv)
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton(getString(R.string.ui_text_66), null)
            .show()
    }

    fun Context.statusBanner(
        box: LinearLayout,
        iconRes: Int,
        tintRes: Int,
        fillRes: Int,
        title: String,
        message: String,
        gapDp: Int = 12
    ): LinearLayout {
        val banner = column().apply {
            background = GradientDrawable().apply {
                setColor(tinted(fillRes, 24))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), tinted(fillRes, 100))
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val row = horizontal().apply { gravity = Gravity.TOP }
        row.addView(
            iconTile(iconRes, tintRes, fillRes, 32, 18),
            LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(10) }
        )
        val col = column()
        col.addView(labelText(title, 13, true, tintRes).apply { setPadding(0, 0, 0, dp(2)) })
        col.addView(labelText(message, 12, false, R.color.text).apply { setPadding(0, 0, 0, 0) })
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        banner.addView(row)
        addTo(box, banner, gapDp)
        return banner
    }

    fun Context.loadingBanner(
        box: LinearLayout,
        message: String,
        gapDp: Int = 12
    ): LinearLayout {
        val row = horizontal().apply {
            background = surfaceDrawable(R.color.surface, 14, R.color.outline)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val spinner = ProgressBar(this).apply {
            indeterminateTintList = ColorStateList.valueOf(color(R.color.accent_gold))
        }
        row.addView(spinner, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
        row.addView(labelText(message, 13, false, R.color.muted))
        addTo(box, row, gapDp)
        return row
    }
}
