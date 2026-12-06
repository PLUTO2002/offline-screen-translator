package com.offline.translator.ui.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.*
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.offline.translator.data.prefs.TranslatorSettings
import com.offline.translator.domain.model.OverlayDisplayStyle
import com.offline.translator.domain.model.TranslatedBlock
import com.offline.translator.domain.model.TranslationMode
import kotlin.math.abs

class OverlayWindowController(
    private val context: Context,
    private val onTapTranslateFullScreen: () -> Unit,
    private val onTapTranslateArea: (Rect) -> Unit,
    private val onToggleLiveMode: () -> Unit,
    private val onStopServiceRequested: () -> Unit,
    private val onButtonPositionChanged: (Int, Int) -> Unit,
    private val onAreaChanged: (Rect) -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var floatingBtnView: View? = null
    private var floatingBtnParams: WindowManager.LayoutParams? = null

    private var areaSelectorView: AreaSelectionOverlayView? = null
    private var areaSelectorParams: WindowManager.LayoutParams? = null

    private var translationContainerView: FrameLayout? = null
    private var translationContainerParams: WindowManager.LayoutParams? = null

    private var currentSettings = TranslatorSettings()
    private var isAreaVisible = false
    private var isMenuExpanded = false

    private fun dpToPx(dp: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, context.resources.displayMetrics).toInt()

    @SuppressLint("ClickableViewAccessibility")
    fun showFloatingButton(settings: TranslatorSettings) {
        currentSettings = settings
        if (floatingBtnView != null) {
            updateFloatingButtonAppearance(settings)
            return
        }

        val sizePx = dpToPx(settings.floatingButtonSizeDp)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val mainCircle = TextView(context).apply {
            text = "แปล"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#238636"))
                setStroke(dpToPx(2f), Color.parseColor("#58A6FF"))
            }
            alpha = settings.floatingButtonAlpha
        }

        val quickPanel = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(dpToPx(6f), dpToPx(4f), dpToPx(6f), dpToPx(4f))
            background = GradientDrawable().apply {
                cornerRadius = dpToPx(16f).toFloat()
                setColor(Color.parseColor("#EE161B22"))
                setStroke(dpToPx(1f), Color.parseColor("#30363D"))
            }
        }

        fun makeChip(label: String, bgHex: String, onClick: () -> Unit): TextView {
            return TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dpToPx(8f), dpToPx(5f), dpToPx(8f), dpToPx(5f))
                background = GradientDrawable().apply {
                    cornerRadius = dpToPx(10f).toFloat()
                    setColor(Color.parseColor(bgHex))
                }
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dpToPx(4f) }
                layoutParams = lp
                setOnClickListener { onClick() }
            }
        }

        quickPanel.addView(makeChip("ทั้งจอ", "#1F6FEB") { onTapTranslateFullScreen() })
        quickPanel.addView(makeChip("เลือกกรอบ", "#8957E5") { toggleAreaSelector() })
        quickPanel.addView(makeChip("Live", "#D29922") { onToggleLiveMode() })
        quickPanel.addView(makeChip("ล้าง", "#484F58") { clearTranslations() })
        quickPanel.addView(makeChip("ปิด", "#DA3633") { onStopServiceRequested() })

        root.addView(mainCircle, LinearLayout.LayoutParams(sizePx, sizePx))
        root.addView(quickPanel)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = settings.floatingButtonX
            y = settings.floatingButtonY
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        mainCircle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        onButtonPositionChanged(params.x, params.y)
                    } else {
                        if (isAreaVisible && areaSelectorView != null) {
                            onTapTranslateArea(areaSelectorView!!.getSelectionRect())
                        } else {
                            onTapTranslateFullScreen()
                        }
                    }
                    true
                }
                else -> false
            }
        }

        mainCircle.setOnLongClickListener {
            isMenuExpanded = !isMenuExpanded
            quickPanel.visibility = if (isMenuExpanded) View.VISIBLE else View.GONE
            runCatching { windowManager.updateViewLayout(root, params) }
            true
        }

        floatingBtnView = root
        floatingBtnParams = params
        windowManager.addView(root, params)

        if (settings.translationMode == TranslationMode.AREA && !isAreaVisible) {
            toggleAreaSelector()
        }
    }

    fun updateFloatingButtonAppearance(settings: TranslatorSettings) {
        currentSettings = settings
        val root = floatingBtnView as? LinearLayout ?: return
        val params = floatingBtnParams ?: return
        val circle = root.getChildAt(0) ?: return
        val sizePx = dpToPx(settings.floatingButtonSizeDp)
        circle.layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
        circle.alpha = settings.floatingButtonAlpha
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    fun toggleAreaSelector() {
        if (isAreaVisible) {
            hideAreaSelector()
            return
        }
        val initialRect = Rect(
            currentSettings.selectAreaLeft,
            currentSettings.selectAreaTop,
            currentSettings.selectAreaRight,
            currentSettings.selectAreaBottom
        )
        val view = AreaSelectionOverlayView(context, initialRect) { updatedRect ->
            onAreaChanged(updatedRect)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        areaSelectorView = view
        areaSelectorParams = params
        isAreaVisible = true
        windowManager.addView(view, params)
    }

    fun hideAreaSelector() {
        areaSelectorView?.let { runCatching { windowManager.removeView(it) } }
        areaSelectorView = null
        areaSelectorParams = null
        isAreaVisible = false
    }

    fun getActiveAreaRect(): Rect? {
        return if (isAreaVisible) areaSelectorView?.getSelectionRect() else null
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showTranslations(blocks: List<TranslatedBlock>, settings: TranslatorSettings) {
        currentSettings = settings
        clearTranslations()
        if (blocks.isEmpty()) return

        val screenHeight = context.resources.displayMetrics.heightPixels
        val safeBottomLimit = if (settings.avoidGameControlsBottomZone) (screenHeight * 0.84).toInt() else screenHeight

        val container = FrameLayout(context)
        blocks.forEach { block ->
            val card = TextView(context).apply {
                text = when (settings.overlayDisplayStyle) {
                    OverlayDisplayStyle.TRANSLATION_ONLY -> block.translatedText
                    OverlayDisplayStyle.ORIGINAL_AND_TRANSLATION -> "${block.originalText}\n→ ${block.translatedText}"
                }
                setTextColor(settings.overlayTextColorHex.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.overlayFontSizeSp)
                setPadding(dpToPx(8f), dpToPx(5f), dpToPx(8f), dpToPx(5f))

                val baseColor = settings.overlayBgColorHex.toInt()
                val alphaByte = (settings.overlayBgAlpha.coerceIn(0.2f, 1.0f) * 255).toInt()
                val colorWithAlpha = Color.argb(
                    alphaByte,
                    Color.red(baseColor),
                    Color.green(baseColor),
                    Color.blue(baseColor)
                )
                background = GradientDrawable().apply {
                    cornerRadius = dpToPx(8f).toFloat()
                    setColor(colorWithAlpha)
                    setStroke(dpToPx(1f), if (block.isFallbackNotice) Color.parseColor("#D29922") else Color.parseColor("#58A6FF"))
                }
            }

            val lp = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = block.boundingBox.left.coerceAtLeast(12)
                topMargin = block.boundingBox.top.coerceIn(48, safeBottomLimit.coerceAtLeast(120))
            }

            var dX = 0f
            var dY = 0f
            card.setOnTouchListener { v, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        dX = v.x - event.rawX
                        dY = v.y - event.rawY
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        v.x = event.rawX + dX
                        v.y = event.rawY + dY
                        true
                    }
                    else -> false
                }
            }

            container.addView(card, lp)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        translationContainerView = container
        translationContainerParams = params
        windowManager.addView(container, params)
    }

    fun clearTranslations() {
        translationContainerView?.let { runCatching { windowManager.removeView(it) } }
        translationContainerView = null
        translationContainerParams = null
    }

    fun destroyAll() {
        clearTranslations()
        hideAreaSelector()
        floatingBtnView?.let { runCatching { windowManager.removeView(it) } }
        floatingBtnView = null
        floatingBtnParams = null
    }
}

class AreaSelectionOverlayView(
    context: Context,
    initialRect: Rect,
    private val onRectUpdated: (Rect) -> Unit
) : View(context) {

    private val selectionRect = Rect(initialRect)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#58A6FF")
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val fillPaint = Paint().apply {
        color = Color.parseColor("#2258A6FF")
        style = Paint.Style.FILL
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#238636")
        style = Paint.Style.FILL
    }

    private enum class DragMode { NONE, MOVE, RESIZE_BR }
    private var dragMode = DragMode.NONE
    private var lastX = 0f
    private var lastY = 0f

    fun getSelectionRect(): Rect = Rect(selectionRect)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(selectionRect, fillPaint)
        canvas.drawRect(selectionRect, borderPaint)
        canvas.drawCircle(selectionRect.right.toFloat(), selectionRect.bottom.toFloat(), 28f, handlePaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                val distCorner = Math.hypot((x - selectionRect.right).toDouble(), (y - selectionRect.bottom).toDouble())
                dragMode = when {
                    distCorner < 65.0 -> DragMode.RESIZE_BR
                    selectionRect.contains(x.toInt(), y.toInt()) -> DragMode.MOVE
                    else -> DragMode.NONE
                }
                lastX = x
                lastY = y
                return dragMode != DragMode.NONE
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (x - lastX).toInt()
                val dy = (y - lastY).toInt()
                when (dragMode) {
                    DragMode.MOVE -> selectionRect.offset(dx, dy)
                    DragMode.RESIZE_BR -> {
                        selectionRect.right = (selectionRect.right + dx).coerceAtLeast(selectionRect.left + 120)
                        selectionRect.bottom = (selectionRect.bottom + dy).coerceAtLeast(selectionRect.top + 80)
                    }
                    DragMode.NONE -> return false
                }
                lastX = x
                lastY = y
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragMode != DragMode.NONE) {
                    onRectUpdated(Rect(selectionRect))
                    dragMode = DragMode.NONE
                    return true
                }
            }
        }
        return false
    }
}
