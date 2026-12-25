package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.model.AppSettings
import com.example.model.SubtitleFontSize
import kotlin.math.abs

/**
 * Manages the SYSTEM_ALERT_WINDOW floating subtitle overlay with:
 * - Strictly 2 locked lines (fixed height) & horizontal rolling word accumulation
 * - Double-tap toggle between dark translucent backdrop and full transparency
 * - Close button positioned strictly OUTSIDE above the subtitle frame so it never covers text
 * - Smooth drag positioning persisted locally
 */
class SubtitleOverlayManager(
    context: Context,
    private val onCloseClicked: () -> Unit,
    private val onTransparencyToggled: (Boolean) -> Unit,
    private val onPositionSaved: (Int, Int) -> Unit,
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lineBuffer = SubtitleLineBuffer()

    private var rootView: LinearLayout? = null
    private var subtitleContainer: FrameLayout? = null
    private var subtitleTextView: TextView? = null
    private var closeBadgeView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var isTransparentMode: Boolean = false
    private var currentFontSize: SubtitleFontSize = SubtitleFontSize.MEDIUM

    val isShowing: Boolean get() = rootView != null

    fun canDrawOverlay(): Boolean = Settings.canDrawOverlays(appContext)

    fun show(settings: AppSettings, initialText: String = "") {
        mainHandler.post {
            if (!canDrawOverlay()) return@post
            isTransparentMode = settings.overlayTransparent
            currentFontSize = settings.subtitleFontSize

            if (rootView != null) {
                applyAppearance()
                if (initialText.isNotEmpty()) {
                    lineBuffer.clear()
                    appendTextInternal(initialText)
                }
                return@post
            }

            val displayMetrics = appContext.resources.displayMetrics
            val boxWidthPx = (displayMetrics.widthPixels * 0.90f).toInt()
                .coerceAtMost(dp(520))

            val container = LinearLayout(appContext).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                clipChildren = false
                clipToPadding = false
            }

            // Close button strictly OUTSIDE above the subtitle frame (zero overlap with text)
            val closeTouchWrapper = FrameLayout(appContext).apply {
                contentDescription = appContext.getString(R.string.cd_close_subtitle)
                isClickable = true
                isFocusable = true
                val touchSize = dp(48)
                layoutParams = LinearLayout.LayoutParams(touchSize, touchSize).apply {
                    gravity = Gravity.START // Top-right corner in RTL, outside frame
                    bottomMargin = dp(2)
                    marginStart = dp(2)
                }
                setOnClickListener {
                    hide()
                    onCloseClicked()
                }
            }

            val closeVisual = FrameLayout(appContext).apply {
                val visualSize = dp(32)
                layoutParams = FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#E6141923"))
                    setStroke(dp(1), Color.parseColor("#4DFFFFFF"))
                }
                elevation = dp(4).toFloat()
            }
            val closeIcon = ImageView(appContext).apply {
                setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                setColorFilter(Color.parseColor("#F4F6FA"))
                val pad = dp(6)
                setPadding(pad, pad, pad, pad)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            }
            closeVisual.addView(closeIcon)
            closeTouchWrapper.addView(closeVisual)
            closeBadgeView = closeTouchWrapper

            // Locked 2-line subtitle box
            val box = FrameLayout(appContext).apply {
                layoutParams = LinearLayout.LayoutParams(
                    boxWidthPx,
                    dp(currentFontSize.lineBoxHeightDp),
                )
                setPadding(dp(16), dp(8), dp(16), dp(8))
                isClickable = true
                isFocusable = false
            }

            val arabicTypeface: Typeface = runCatching {
                ResourcesCompat.getFont(appContext, R.font.ibm_plex_sans_arabic)
            }.getOrNull() ?: Typeface.DEFAULT_BOLD

            val textView = TextView(appContext).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                textDirection = View.TEXT_DIRECTION_RTL
                typeface = Typeface.create(arabicTypeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#F8FAFC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, currentFontSize.sizeSp)
                minLines = 2
                maxLines = 2
                setLineSpacing(0f, 1.18f)
                includeFontPadding = false
                ellipsize = TextUtils.TruncateAt.START
                text = if (initialText.isNotEmpty()) initialText else ""
            }

            box.addView(textView)
            container.addView(closeTouchWrapper)
            container.addView(box)

            subtitleContainer = box
            subtitleTextView = textView
            rootView = container

            applyAppearance()
            attachTouchHandlers(box)

            val defaultY = if (settings.overlayY == AppSettings.UNSET_OVERLAY_Y) {
                (displayMetrics.heightPixels * 0.72f).toInt()
            } else {
                settings.overlayY
            }
            val startX = settings.overlayX

            val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = startX
                y = defaultY
            }
            layoutParams = params

            runCatching {
                windowManager.addView(container, params)
                if (initialText.isNotEmpty()) {
                    lineBuffer.clear()
                    appendTextInternal(initialText)
                }
            }.onFailure {
                rootView = null
                subtitleContainer = null
                subtitleTextView = null
            }
        }
    }

    fun appendTranslatedText(phrase: String) {
        mainHandler.post {
            if (subtitleTextView == null) return@post
            appendTextInternal(phrase)
        }
    }

    private fun appendTextInternal(phrase: String) {
        val tv = subtitleTextView ?: return
        lineBuffer.appendPhrase(phrase)

        val displayMetrics = appContext.resources.displayMetrics
        val boxWidthPx = (displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(520))
        val availableWidthPx = (boxWidthPx - dp(32)).coerceAtLeast(120)

        val fitted = lineBuffer.fitToTwoLines(maxLines = 2) { candidate ->
            measureLineCount(tv, candidate, availableWidthPx)
        }
        tv.text = fitted
    }

    private fun measureLineCount(tv: TextView, text: String, widthPx: Int): Int {
        if (text.isEmpty()) return 0
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, tv.paint, widthPx)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(tv.lineSpacingExtra, tv.lineSpacingMultiplier)
            .setIncludePad(false)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .build()
        return layout.lineCount
    }

    fun updateSettings(settings: AppSettings) {
        mainHandler.post {
            isTransparentMode = settings.overlayTransparent
            currentFontSize = settings.subtitleFontSize
            applyAppearance()
        }
    }

    fun resetPosition() {
        mainHandler.post {
            val container = rootView ?: return@post
            val params = layoutParams ?: return@post
            val displayMetrics = appContext.resources.displayMetrics
            params.x = 0
            params.y = (displayMetrics.heightPixels * 0.72f).toInt()
            runCatching { windowManager.updateViewLayout(container, params) }
        }
    }

    fun clearText() {
        mainHandler.post {
            lineBuffer.clear()
            subtitleTextView?.text = ""
        }
    }

    fun hide() {
        mainHandler.post {
            val view = rootView ?: return@post
            runCatching { windowManager.removeView(view) }
            rootView = null
            subtitleContainer = null
            subtitleTextView = null
            closeBadgeView = null
            layoutParams = null
        }
    }

    private fun applyAppearance() {
        val box = subtitleContainer ?: return
        val tv = subtitleTextView ?: return

        // Update locked 2-line height strictly matching chosen font scale
        box.layoutParams = (box.layoutParams as LinearLayout.LayoutParams).apply {
            height = dp(currentFontSize.lineBoxHeightDp)
        }
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, currentFontSize.sizeSp)

        if (isTransparentMode) {
            box.background = null
            // Crisp dark outline shadow keeps Arabic text highly legible even over bright scenes
            tv.setShadowLayer(8f, 0f, 2f, Color.BLACK)
        } else {
            box.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#CC0B0E14"))
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
            tv.setShadowLayer(3f, 0f, 1f, Color.parseColor("#AA000000"))
        }

        // Re-fit current text in case font size changed
        val rawText = lineBuffer.currentText()
        if (rawText.isNotEmpty()) {
            val displayMetrics = appContext.resources.displayMetrics
            val boxWidthPx = (displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(520))
            val availableWidthPx = (boxWidthPx - dp(32)).coerceAtLeast(120)
            tv.text = lineBuffer.fitToTwoLines(maxLines = 2) { candidate ->
                measureLineCount(tv, candidate, availableWidthPx)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouchHandlers(target: View) {
        val gestureDetector = GestureDetector(
            appContext,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    isTransparentMode = !isTransparentMode
                    applyAppearance()
                    onTransparencyToggled(isTransparentMode)
                    return true
                }
            },
        )

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var dragging = false
        val touchSlopPx = dp(8)

        target.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            val params = layoutParams ?: return@setOnTouchListener false
            val container = rootView ?: return@setOnTouchListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (!dragging && (abs(dx) > touchSlopPx || abs(dy) > touchSlopPx)) {
                        dragging = true
                    }
                    if (dragging) {
                        val dm = appContext.resources.displayMetrics
                        // Gravity.TOP | CENTER_HORIZONTAL: positive x shifts right
                        params.x = (initialX + dx).coerceIn(-dm.widthPixels / 2, dm.widthPixels / 2)
                        params.y = (initialY + dy).coerceIn(dp(24), dm.heightPixels - dp(120))
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        onPositionSaved(params.x, params.y)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            appContext.resources.displayMetrics,
        ).toInt()
}
