package com.localcaption.app.service

import com.localcaption.app.localText

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.localcaption.app.R
import com.localcaption.app.asr.LiveCaption
import com.localcaption.app.data.model.TranslationLanguage
import com.localcaption.app.data.prefs.AppSettings
import com.localcaption.app.data.prefs.sanitized
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Floating caption card shown above other apps while a caption session runs.
 *
 * The overlay uses a fixed-size, user-resizable window (4 corner drag handles) with an
 * internal [ScrollView] so the window height never jumps as new captions arrive and the
 * user can scroll up/down through recent captions at any time.
 *
 * All public methods are safe to call from any thread; view work is always posted to
 * the main looper.
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onTogglePause: () -> Unit,
    private val onStop: () -> Unit,
    private val onOpenMainApp: () -> Unit = {},
    private val onLockChange: (Boolean) -> Unit = {},
    private val onTranslationEnabledChange: (Boolean) -> Unit = {},
    private val onTranslationTargetChange: (String) -> Unit = {},
    private val onOpenTranslationSettings: () -> Unit = {},
) {

    private enum class ResizeCorner {
        TOP_LEFT,
        TOP_RIGHT,
        BOTTOM_LEFT,
        BOTTOM_RIGHT,
    }

    private val windowManager: WindowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootView: FrameLayout? = null
    private var cardView: LinearLayout? = null
    private var bubbleView: FrameLayout? = null
    private var bubbleDotView: View? = null
    private var headerView: LinearLayout? = null
    private var titleView: TextView? = null
    private var audioLevelView: MiniAudioBarsView? = null
    private var fullscreenButton: ImageView? = null
    private var minimizeButton: ImageView? = null
    private var lockButton: ImageView? = null
    private var pauseButton: ImageView? = null
    private var stopButton: ImageView? = null
    private var captionsScrollView: ScrollView? = null
    private var captionsContainer: LinearLayout? = null
    private var emptyView: TextView? = null
    private var bodyContainer: FrameLayout? = null
    private var translationBar: LinearLayout? = null
    private var translationTargetView: TextView? = null
    private var translationStatusView: TextView? = null
    private var translationSwitch: Switch? = null
    private var translationSwitchBox: LinearLayout? = null
    private var languagePanel: ScrollView? = null
    private var languagePanelContainer: LinearLayout? = null
    private val cornerHandles = mutableListOf<View>()

    private var layoutParams: WindowManager.LayoutParams? = null
    private var savedCardX: Int = 0
    private var savedCardY: Int = 0
    private var savedCardW: Int = 0
    private var savedCardH: Int = 0
    private var savedBubbleX: Int = -1
    private var savedBubbleY: Int = -1

    private var settings: AppSettings = AppSettings.DEFAULTS
    private var captions: List<LiveCaption> = emptyList()
    private var renderedIds: Set<Long> = emptySet()

    private var minimized = false
    private var locked = false
    private var paused = false
    private var showing = false

    private var translationEnabled = false
    private var translationTargetLabel = localText(R.string.lang_chinese)
    private var translationSourceLabel: String? = null
    private var translationReady = false
    private var translationStatusText = ""
    private var languagePanelVisible = false
    private var suppressSwitchCallback = false

    /** `true` while the card is attached to the window manager. */
    val isShowing: Boolean
        get() = showing

    /** `true` while dragging/resizing is disabled through the lock button. */
    val isLocked: Boolean
        get() = locked

    /**
     * Attaches the overlay.
     *
     * @return `true` when the overlay is (or already was) visible; `false` when the
     * "display over other apps" permission is missing or the window could not be added
     */
    fun show(): Boolean {
        if (showing) return true
        if (!Settings.canDrawOverlays(context)) {
            Log.w(TAG, "Overlay permission is not granted")
            return false
        }
        if (isMainThread()) {
            return addOverlay()
        }
        mainHandler.post { addOverlay() }
        return true
    }

    /** Detaches the overlay and releases its views. */
    fun hide() {
        if (isMainThread()) {
            removeOverlay()
        } else {
            mainHandler.post { removeOverlay() }
        }
    }

    /** Alias for [hide] used when the owning service is destroyed. */
    fun release() = hide()

    /** Applies new preferences (font size, opacity, timestamps). */
    fun updateSettings(newSettings: AppSettings) {
        val sanitized = newSettings.sanitized()
        onMain {
            if (settings == sanitized) return@onMain
            settings = sanitized
            translationEnabled = sanitized.translationEnabled
            translationTargetLabel = TranslationLanguage.fromCode(
                sanitized.translationTargetLanguage,
            )?.displayName ?: localText(R.string.lang_chinese)
            applyCardBackground()
            renderCaptions()
            renderTranslationBar()
        }
    }

    /** Updates the rendered captions (up to [MAX_OVERLAY_CAPTIONS] scrollable items). */
    fun updateCaptions(newCaptions: List<LiveCaption>) {
        onMain {
            if (captions == newCaptions) return@onMain
            captions = newCaptions
            renderCaptions()
        }
    }

    /** Updates the translation bar (readiness, target, detected source, status/error). */
    fun updateTranslationUi(
        enabled: Boolean,
        targetLabel: String,
        sourceLabel: String?,
        ready: Boolean,
        statusText: String,
    ) {
        onMain {
            if (translationEnabled == enabled &&
                translationTargetLabel == targetLabel &&
                translationSourceLabel == sourceLabel &&
                translationReady == ready &&
                translationStatusText == statusText
            ) {
                return@onMain
            }
            translationEnabled = enabled
            translationTargetLabel = targetLabel
            translationSourceLabel = sourceLabel
            translationReady = ready
            translationStatusText = statusText
            renderTranslationBar()
        }
    }

    /** Updates the pause button icon after the service paused or resumed capture. */
    fun updatePlaybackState(isPaused: Boolean) {
        onMain {
            if (paused == isPaused) return@onMain
            paused = isPaused
            updatePauseButton()
        }
    }

    /** Updates the header title (for example with the current status message). */
    fun updateTitle(title: String) {
        onMain { titleView?.text = title }
    }

    /** Updates the compact 3-bar audio input level meter in the overlay header & bubble dot. */
    fun updateAudioLevel(level: Float) {
        onMain {
            audioLevelView?.setLevel(level)
            bubbleDotView?.alpha = if (level > 0.04f) 1f else 0.35f
        }
    }

    // region Window management

    private fun addOverlay(): Boolean {
        if (showing) return true
        if (!Settings.canDrawOverlays(context)) return false

        return runCatching {
            val view = rootView ?: buildOverlayView().also { rootView = it }
            val params = layoutParams ?: createLayoutParams().also { layoutParams = it }
            windowManager.addView(view, params)
            showing = true
            renderCaptions(forceScrollToBottom = true)
            true
        }.onFailure { throwable ->
            Log.e(TAG, "Unable to add the caption overlay", throwable)
            clearViewRefs()
            layoutParams = null
            showing = false
        }.getOrDefault(false)
    }

    private fun removeOverlay() {
        val view = rootView ?: return
        runCatching { windowManager.removeView(view) }
            .onFailure { Log.w(TAG, "Unable to remove the caption overlay", it) }
        clearViewRefs()
        layoutParams = null
        renderedIds = emptySet()
        showing = false
    }

    private fun clearViewRefs() {
        rootView = null
        cardView = null
        bubbleView = null
        bubbleDotView = null
        headerView = null
        titleView = null
        audioLevelView = null
        fullscreenButton = null
        minimizeButton = null
        lockButton = null
        pauseButton = null
        stopButton = null
        captionsScrollView = null
        captionsContainer = null
        emptyView = null
        bodyContainer = null
        translationBar = null
        translationTargetView = null
        translationStatusView = null
        translationSwitch = null
        translationSwitchBox = null
        languagePanel = null
        languagePanelContainer = null
        cornerHandles.clear()
        languagePanelVisible = false
        minimized = false
    }

    private fun createLayoutParams(): WindowManager.LayoutParams {
        val (screenWidth, screenHeight) = screenSize()
        val isLandscape = screenWidth > screenHeight
        val widthFraction = if (isLandscape) LANDSCAPE_WIDTH_FRACTION else PORTRAIT_WIDTH_FRACTION
        val maxInitialWidth = if (isLandscape) dp(MAX_LANDSCAPE_INIT_WIDTH_DP) else screenWidth
        val cardWidth = (screenWidth * widthFraction).roundToInt()
            .coerceIn(dp(MIN_CARD_WIDTH_DP), maxInitialWidth.coerceAtLeast(dp(MIN_CARD_WIDTH_DP)))

        val maxInitialHeight = (screenHeight * MAX_INIT_HEIGHT_FRACTION).roundToInt()
            .coerceAtLeast(dp(MIN_CARD_HEIGHT_DP))
        val cardHeight = dp(DEFAULT_CARD_HEIGHT_DP).coerceIn(dp(MIN_CARD_HEIGHT_DP), maxInitialHeight)

        return WindowManager.LayoutParams(
            cardWidth,
            cardHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((screenWidth - cardWidth) / 2).coerceAtLeast(dp(4))
            y = (screenHeight - cardHeight - dp(INITIAL_BOTTOM_MARGIN_DP))
                .coerceIn(dp(24), (screenHeight - cardHeight).coerceAtLeast(0))
        }
    }

    // endregion

    // region View construction

    private fun buildOverlayView(): FrameLayout {
        val root = FrameLayout(context)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = cardBackground()
            isClickable = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        cardView = card

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(6), dp(4))
        }
        headerView = header
        attachDragHandler(header)

        audioLevelView = MiniAudioBarsView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(14)).apply {
                marginEnd = dp(6)
            }
        }
        header.addView(audioLevelView)

        titleView = TextView(context).apply {
            text = DEFAULT_TITLE
            setTextColor(TEXT_COLOR)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, TITLE_TEXT_SP)
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), SHADOW_COLOR)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(titleView)

        fullscreenButton = createHeaderButton(R.drawable.ic_overlay_fullscreen).apply {
            contentDescription = CONTENT_DESC_FULLSCREEN
            setOnClickListener { onOpenMainApp() }
        }
        header.addView(fullscreenButton)

        minimizeButton = createHeaderButton(R.drawable.ic_overlay_minimize).apply {
            contentDescription = CONTENT_DESC_MINIMIZE
            setOnClickListener { setMinimized(true) }
        }
        header.addView(minimizeButton)

        lockButton = createHeaderButton(
            if (locked) R.drawable.ic_overlay_lock else R.drawable.ic_overlay_unlock,
        ).apply {
            contentDescription = CONTENT_DESC_LOCK
            setOnClickListener {
                locked = !locked
                setImageResource(
                    if (locked) R.drawable.ic_overlay_lock else R.drawable.ic_overlay_unlock,
                )
                updateCornerHandlesVisibility()
                onLockChange(locked)
            }
        }
        header.addView(lockButton)

        pauseButton = createHeaderButton(R.drawable.ic_overlay_pause).apply {
            contentDescription = CONTENT_DESC_PAUSE
            setOnClickListener { onTogglePause() }
        }
        header.addView(pauseButton)

        stopButton = createHeaderButton(R.drawable.ic_overlay_close).apply {
            contentDescription = CONTENT_DESC_STOP
            setOnClickListener { onStop() }
        }
        header.addView(stopButton)

        card.addView(header)

        translationBar = buildTranslationBar()
        card.addView(translationBar)

        val scrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        captionsScrollView = scrollView

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(2), dp(2), dp(6))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        captionsContainer = container
        scrollView.addView(container)

        val body = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        bodyContainer = body
        scrollView.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
        body.addView(scrollView)

        languagePanel = buildLanguagePanel()
        languagePanel?.let { panel ->
            panel.visibility = View.GONE
            body.addView(panel)
        }
        card.addView(body)

        emptyView = TextView(context).apply {
            text = EMPTY_TEXT
            setTextColor(DIM_TEXT_COLOR)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (settings.fontSizeSp * 0.8f).coerceIn(11f, 18f))
            setPadding(0, dp(4), 0, dp(4))
        }
        container.addView(emptyView)

        root.addView(card)

        // Add 4 corner resize handles on top of the card.
        cornerHandles.clear()
        ResizeCorner.entries.forEach { corner ->
            val handle = createCornerHandle(corner)
            cornerHandles.add(handle)
            root.addView(handle)
        }
        updateCornerHandlesVisibility()

        // Minimized floating bubble (hidden until user taps minimize).
        val bubble = buildBubbleView()
        bubbleView = bubble
        root.addView(bubble)

        applyCardBackground()
        updatePauseButton()
        updateTitle(DEFAULT_TITLE)
        return root
    }

    private fun buildTranslationBar(): LinearLayout {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(2), dp(2), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        translationTargetView = TextView(context).apply {
            text = localText(R.string.service_to, translationTargetLabel)
            setTextColor(TEXT_COLOR)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = roundedBackground(HEADER_BUTTON_COLOR, 10f)
            isClickable = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(6) }
            setOnClickListener { showLanguagePanel(!languagePanelVisible) }
        }
        bar.addView(translationTargetView)

        translationStatusView = TextView(context).apply {
            setTextColor(DIM_TEXT_COLOR)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(2), 0, dp(4), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onOpenTranslationSettings() }
        }
        bar.addView(translationStatusView)

        translationSwitch = Switch(context).apply {
            setShowText(false)
            contentDescription = CONTENT_DESC_TRANSLATE
            isFocusable = false
            isClickable = true
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.WHITE, DIM_TEXT_COLOR),
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(0x55FFFFFF, 0x33FFFFFF),
            )
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(30))
            setOnCheckedChangeListener { button, checked ->
                if (suppressSwitchCallback) return@setOnCheckedChangeListener
                if (checked && !translationReady) {
                    // The switch stays off until a model/language pack is installed, but the
                    // tap should still do something useful instead of feeling dead.
                    suppressSwitchCallback = true
                    button.isChecked = false
                    suppressSwitchCallback = false
                    onOpenTranslationSettings()
                } else {
                    onTranslationEnabledChange(checked)
                }
            }
        }
        val switchBox = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(1), dp(4), dp(1))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(0x1FFFFFFF)
                setStroke(dp(1.5f), TEXT_COLOR)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(4) }
        }
        translationSwitchBox = switchBox
        switchBox.addView(
            TextView(context).apply {
                text = localText(R.string.oss_translation)
                setTextColor(TEXT_COLOR)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setPadding(0, 0, dp(4), 0)
            },
        )
        switchBox.addView(translationSwitch)
        bar.addView(switchBox)
        renderTranslationBar()
        return bar
    }

    private fun buildLanguagePanel(): ScrollView {
        val scroll = ScrollView(context).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            background = roundedBackground(cardColor(settings.overlayBgAlpha), 12f)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            visibility = View.GONE
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(6))
        }
        languagePanelContainer = list
        scroll.addView(list)
        renderLanguagePanel()
        return scroll
    }

    private fun renderLanguagePanel() {
        val list = languagePanelContainer ?: return
        list.removeAllViews()
        list.addView(
            TextView(context).apply {
                text = localText(R.string.service_translate_to)
                setTextColor(DIM_TEXT_COLOR)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setPadding(dp(8), dp(4), dp(8), dp(4))
            },
        )
        TranslationLanguage.targets.forEach { language ->
            val selected = language.code == settings.translationTargetLanguage
            list.addView(
                TextView(context).apply {
                    text = if (selected) "✓ ${language.displayName}" else language.displayName
                    setTextColor(TEXT_COLOR)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setPadding(dp(8), dp(5), dp(8), dp(5))
                    isClickable = true
                    setOnClickListener {
                        translationTargetLabel = language.displayName
                        onTranslationTargetChange(language.code)
                        renderTranslationBar()
                        showLanguagePanel(false)
                    }
                },
            )
        }
        list.addView(
            TextView(context).apply {
                text = localText(R.string.service_cancel)
                setTextColor(DIM_TEXT_COLOR)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dp(8), dp(6), dp(8), dp(4))
                isClickable = true
                setOnClickListener { showLanguagePanel(false) }
            },
        )
    }

    private fun showLanguagePanel(show: Boolean) {
        if (languagePanelVisible == show) return
        languagePanelVisible = show
        captionsScrollView?.visibility = if (show) View.GONE else View.VISIBLE
        languagePanel?.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            renderLanguagePanel()
            languagePanel?.scrollTo(0, 0)
        } else {
            captionsScrollView?.post { captionsScrollView?.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun renderTranslationBar() {
        translationTargetView?.text = localText(R.string.service_to, translationTargetLabel)
        translationStatusView?.text = translationStatusText.ifBlank {
            localText(R.string.service_auto, translationTargetLabel)
        }
        translationStatusView?.setTextColor(
            if (translationReady) TEXT_COLOR else DIM_TEXT_COLOR,
        )
        translationSwitch?.let { switch ->
            switch.isEnabled = true
            if (switch.isChecked != translationEnabled) {
                suppressSwitchCallback = true
                switch.isChecked = translationEnabled
                suppressSwitchCallback = false
            }
            switch.alpha = 1f
        }
        translationSwitchBox?.alpha = 1f
    }

    private fun buildBubbleView(): FrameLayout {
        val bubbleSize = dp(BUBBLE_SIZE_DP)
        val container = FrameLayout(context).apply {
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(cardColor(settings.overlayBgAlpha.coerceAtLeast(0.82f)))
                setStroke(dp(1.5f), CARD_STROKE_COLOR)
            }
            contentDescription = CONTENT_DESC_EXPAND_BUBBLE
            layoutParams = FrameLayout.LayoutParams(bubbleSize, bubbleSize)
        }

        val icon = ImageView(context).apply {
            setImageResource(R.drawable.ic_tile_caption)
            setColorFilter(TEXT_COLOR)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val pad = dp(12)
            setPadding(pad, pad, pad, pad)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        container.addView(icon)

        val dotSize = dp(8)
        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#2FBF8F"))
            }
            alpha = 0.35f
            layoutParams = FrameLayout.LayoutParams(dotSize, dotSize, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(6)
                marginEnd = dp(6)
            }
        }
        bubbleDotView = dot
        container.addView(dot)

        attachBubbleTouchHandler(container)
        return container
    }

    private fun attachBubbleTouchHandler(bubble: View) {
        val touchSlop = dp(6)
        bubble.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var downX = 0f
            private var downY = 0f
            private var dragged = false

            override fun onTouch(view: View, event: MotionEvent): Boolean {
                val params = layoutParams ?: return false
                val root = rootView ?: return false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        downX = event.rawX
                        downY = event.rawY
                        dragged = false
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        if (!dragged && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                            dragged = true
                        }
                        if (dragged) {
                            params.x = (startX + dx).roundToInt()
                            params.y = (startY + dy).roundToInt()
                            clampPositionToScreen(params)
                            savedBubbleX = params.x
                            savedBubbleY = params.y
                            runCatching { windowManager.updateViewLayout(root, params) }
                        }
                        return true
                    }

                    MotionEvent.ACTION_UP -> {
                        if (!dragged) {
                            setMinimized(false)
                        }
                        return true
                    }

                    MotionEvent.ACTION_CANCEL -> return true
                }
                return false
            }
        })
    }

    private fun setMinimized(minimize: Boolean) {
        if (minimized == minimize) return
        val params = layoutParams ?: return
        val root = rootView ?: return
        minimized = minimize

        if (minimize) {
            savedCardX = params.x
            savedCardY = params.y
            savedCardW = if (params.width > 0) params.width else root.width
            savedCardH = if (params.height > 0) params.height else root.height

            val bubbleSize = dp(BUBBLE_SIZE_DP)
            cardView?.visibility = View.GONE
            cornerHandles.forEach { it.visibility = View.GONE }
            bubbleView?.visibility = View.VISIBLE

            params.width = bubbleSize
            params.height = bubbleSize
            if (savedBubbleX >= 0 && savedBubbleY >= 0) {
                params.x = savedBubbleX
                params.y = savedBubbleY
            } else {
                val (screenW, _) = screenSize()
                params.x = (screenW - bubbleSize - dp(12)).coerceAtLeast(0)
                params.y = savedCardY
            }
            clampPositionToScreen(params)
            runCatching { windowManager.updateViewLayout(root, params) }
        } else {
            savedBubbleX = params.x
            savedBubbleY = params.y

            bubbleView?.visibility = View.GONE
            cardView?.visibility = View.VISIBLE
            updateCornerHandlesVisibility()

            params.width = savedCardW.coerceAtLeast(dp(MIN_CARD_WIDTH_DP))
            params.height = savedCardH.coerceAtLeast(dp(MIN_CARD_HEIGHT_DP))
            params.x = savedCardX
            params.y = savedCardY
            clampPositionToScreen(params)
            runCatching { windowManager.updateViewLayout(root, params) }
            captionsScrollView?.post { captionsScrollView?.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun createHeaderButton(iconRes: Int): ImageView = ImageView(context).apply {
        setImageResource(iconRes)
        setColorFilter(TEXT_COLOR)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(5)
        setPadding(pad, pad, pad, pad)
        background = roundedBackground(HEADER_BUTTON_COLOR, 10f)
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply {
            marginStart = dp(6)
        }
    }

    private fun createCornerHandle(corner: ResizeCorner): View {
        val handleSize = dp(CORNER_HANDLE_TOUCH_DP)
        val gravity = when (corner) {
            ResizeCorner.TOP_LEFT -> Gravity.TOP or Gravity.START
            ResizeCorner.TOP_RIGHT -> Gravity.TOP or Gravity.END
            ResizeCorner.BOTTOM_LEFT -> Gravity.BOTTOM or Gravity.START
            ResizeCorner.BOTTOM_RIGHT -> Gravity.BOTTOM or Gravity.END
        }
        return View(context).apply {
            layoutParams = FrameLayout.LayoutParams(handleSize, handleSize, gravity)
            contentDescription = CONTENT_DESC_RESIZE
            attachResizeHandler(this, corner)
        }
    }

    private fun updateCornerHandlesVisibility() {
        val visibility = if (locked || minimized) View.GONE else View.VISIBLE
        cornerHandles.forEach { it.visibility = visibility }
    }

    private fun attachDragHandler(header: View) {
        header.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f

            override fun onTouch(view: View, event: MotionEvent): Boolean {
                if (locked) return false
                val params = layoutParams ?: return false
                val root = rootView ?: return false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        params.x = (startX + (event.rawX - touchX)).roundToInt()
                        params.y = (startY + (event.rawY - touchY)).roundToInt()
                        clampPositionToScreen(params)
                        runCatching { windowManager.updateViewLayout(root, params) }
                        return true
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
                }
                return false
            }
        })
    }

    private fun attachResizeHandler(handle: View, corner: ResizeCorner) {
        handle.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var startW = 0
            private var startH = 0
            private var touchX = 0f
            private var touchY = 0f

            override fun onTouch(view: View, event: MotionEvent): Boolean {
                if (locked) return false
                val params = layoutParams ?: return false
                val root = rootView ?: return false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        startW = if (params.width > 0) params.width else root.width
                        startH = if (params.height > 0) params.height else root.height
                        touchX = event.rawX
                        touchY = event.rawY
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val (screenW, screenH) = screenSize()
                        val minW = dp(MIN_CARD_WIDTH_DP)
                        val maxW = (screenW * MAX_CARD_WIDTH_FRACTION).roundToInt().coerceAtLeast(minW)
                        val minH = dp(MIN_CARD_HEIGHT_DP)
                        val maxH = (screenH * MAX_CARD_HEIGHT_FRACTION).roundToInt().coerceAtLeast(minH)

                        val dx = (event.rawX - touchX).roundToInt()
                        val dy = (event.rawY - touchY).roundToInt()

                        var newX = startX
                        var newY = startY
                        var newW = startW
                        var newH = startH

                        when (corner) {
                            ResizeCorner.TOP_LEFT -> {
                                val rightEdge = startX + startW
                                val bottomEdge = startY + startH
                                newW = (startW - dx).coerceIn(minW, minOf(maxW, rightEdge))
                                newH = (startH - dy).coerceIn(minH, minOf(maxH, bottomEdge))
                                newX = rightEdge - newW
                                newY = bottomEdge - newH
                            }

                            ResizeCorner.TOP_RIGHT -> {
                                val bottomEdge = startY + startH
                                newW = (startW + dx).coerceIn(minW, minOf(maxW, screenW - startX))
                                newH = (startH - dy).coerceIn(minH, minOf(maxH, bottomEdge))
                                newY = bottomEdge - newH
                            }

                            ResizeCorner.BOTTOM_LEFT -> {
                                val rightEdge = startX + startW
                                newW = (startW - dx).coerceIn(minW, minOf(maxW, rightEdge))
                                newH = (startH + dy).coerceIn(minH, minOf(maxH, screenH - startY))
                                newX = rightEdge - newW
                            }

                            ResizeCorner.BOTTOM_RIGHT -> {
                                newW = (startW + dx).coerceIn(minW, minOf(maxW, screenW - startX))
                                newH = (startH + dy).coerceIn(minH, minOf(maxH, screenH - startY))
                            }
                        }

                        params.x = newX
                        params.y = newY
                        params.width = newW
                        params.height = newH
                        clampPositionToScreen(params)
                        runCatching { windowManager.updateViewLayout(root, params) }
                        return true
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
                }
                return false
            }
        })
    }

    private fun clampPositionToScreen(params: WindowManager.LayoutParams) {
        val (screenWidth, screenHeight) = screenSize()
        val width = if (params.width > 0) params.width else (rootView?.width ?: 0)
        val height = if (params.height > 0) params.height else (rootView?.height ?: 0)
        val maxX = (screenWidth - width).coerceAtLeast(0)
        val maxY = (screenHeight - height).coerceAtLeast(0)
        params.x = params.x.coerceIn(0, maxX)
        params.y = params.y.coerceIn(0, maxY)
    }

    // endregion

    // region Rendering

    private fun renderCaptions(forceScrollToBottom: Boolean = false) {
        val container = captionsContainer ?: return
        val scrollView = captionsScrollView
        val shouldAutoScroll = forceScrollToBottom || isNearBottom(scrollView, container)

        val visible = captions.takeLast(MAX_OVERLAY_CAPTIONS)
        val previousIds = renderedIds

        container.removeAllViews()
        emptyView?.let { placeholder ->
            placeholder.setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                (settings.fontSizeSp * SECONDARY_TEXT_SCALE).coerceIn(10f, 18f),
            )
            placeholder.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
            container.addView(placeholder)
        }

        visible.forEach { caption ->
            val row = createCaptionRow(caption)
            container.addView(row)
            if (caption.segmentId !in previousIds) {
                animateIn(row)
            }
        }
        renderedIds = visible.map { it.segmentId }.toSet()

        if (shouldAutoScroll && scrollView != null) {
            scrollView.post {
                scrollView.fullScroll(View.FOCUS_DOWN)
            }
        }
    }

    private fun isNearBottom(scrollView: ScrollView?, container: LinearLayout): Boolean {
        if (scrollView == null) return true
        val contentHeight = container.height
        val viewportHeight = scrollView.height
        if (contentHeight <= viewportHeight || viewportHeight == 0) return true
        val distanceFromBottom = contentHeight - (scrollView.scrollY + viewportHeight)
        return distanceFromBottom <= dp(AUTO_SCROLL_THRESHOLD_DP)
    }

    private fun createCaptionRow(caption: LiveCaption): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(2), 0, dp(2))
        }

        if (settings.showTimestamps) {
            row.addView(
                TextView(context).apply {
                    text = caption.timestamp
                    setTextColor(DIM_TEXT_COLOR)
                    setTextSize(
                        TypedValue.COMPLEX_UNIT_SP,
                        (settings.fontSizeSp * SECONDARY_TEXT_SCALE).coerceIn(9f, 18f),
                    )
                    setPadding(0, dp(2), dp(6), 0)
                },
            )
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            )
        }

        val speakerLabel = caption.speakerLabel?.takeIf { it.isNotBlank() }
        if (speakerLabel != null) {
            content.addView(createSpeakerBadge(com.localcaption.app.speakerName(speakerLabel)))
        }

        val translated = caption.translatedText?.takeIf { it.isNotBlank() }
        if (translated != null) {
            content.addView(
                TextView(context).apply {
                    text = translated
                    setTextColor(TEXT_COLOR)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.fontSizeSp)
                    setLineSpacing(0f, LINE_SPACING_MULTIPLIER)
                    setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), SHADOW_COLOR)
                },
            )
            val sourceLabel = TranslationLanguage.fromCode(caption.sourceLanguage)?.displayName
                ?: localText(R.string.service_original)
            content.addView(
                TextView(context).apply {
                    text = "$sourceLabel：${caption.text}"
                    setTextColor(DIM_TEXT_COLOR)
                    setTextSize(
                        TypedValue.COMPLEX_UNIT_SP,
                        (settings.fontSizeSp * 0.68f).coerceIn(10f, 20f),
                    )
                    setLineSpacing(0f, LINE_SPACING_MULTIPLIER)
                    setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), SHADOW_COLOR)
                },
            )
        } else {
            content.addView(
                TextView(context).apply {
                    text = caption.text
                    setTextColor(TEXT_COLOR)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.fontSizeSp)
                    setLineSpacing(0f, LINE_SPACING_MULTIPLIER)
                    setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), SHADOW_COLOR)
                },
            )
            if (settings.translationEnabled &&
                translationReady &&
                caption.isFinal &&
                !translationStatusText.startsWith(localText(R.string.service_translation_failed))
            ) {
                content.addView(
                    TextView(context).apply {
                        text = localText(R.string.service_translating)
                        setTextColor(DIM_TEXT_COLOR)
                        setTextSize(
                            TypedValue.COMPLEX_UNIT_SP,
                            (settings.fontSizeSp * 0.55f).coerceIn(9f, 16f),
                        )
                    },
                )
            }
        }

        row.addView(content)
        return row
    }

    private fun createSpeakerBadge(label: String): TextView = TextView(context).apply {
        text = label
        setTextColor(Color.WHITE)
        setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            (settings.fontSizeSp * BADGE_TEXT_SCALE).coerceIn(9f, 16f),
        )
        setPadding(dp(6), dp(1), dp(6), dp(1))
        background = roundedBackground(badgeColor(label), 8f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            marginEnd = dp(6)
            topMargin = dp(2)
        }
    }

    private fun animateIn(row: View) {
        row.alpha = 0f
        row.translationY = dp(6).toFloat()
        row.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(POP_IN_DURATION_MS)
            .start()
    }

    private fun applyCardBackground() {
        cardView?.background = cardBackground()
    }

    private fun updatePauseButton() {
        pauseButton?.setImageResource(
            if (paused) R.drawable.ic_overlay_play else R.drawable.ic_overlay_pause,
        )
        pauseButton?.contentDescription = if (paused) CONTENT_DESC_RESUME else CONTENT_DESC_PAUSE
    }

    private fun cardBackground(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(cardColor(settings.overlayBgAlpha))
        cornerRadius = dp(CARD_CORNER_RADIUS_DP).toFloat()
        setStroke(dp(1), CARD_STROKE_COLOR)
    }

    private fun roundedBackground(color: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun badgeColor(label: String): Int =
        BADGE_COLORS[abs(label.hashCode()) % BADGE_COLORS.size]

    private fun cardColor(alpha: Float): Int {
        val clamped = alpha.coerceIn(0f, 1f)
        return Color.argb(
            (clamped * 255f).roundToInt(),
            Color.red(CARD_COLOR),
            Color.green(CARD_COLOR),
            Color.blue(CARD_COLOR),
        )
    }

    // endregion

    // region Mini audio indicator view

    private inner class MiniAudioBarsView(context: Context) : View(context) {
        private var level = 0f
        private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2FBF8F")
            style = Paint.Style.FILL
        }
        private val idlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55FFFFFF
            style = Paint.Style.FILL
        }

        fun setLevel(newLevel: Float) {
            val clamped = newLevel.coerceIn(0f, 1f)
            if (abs(clamped - level) < 0.02f && (clamped > 0f || level == 0f)) return
            level = clamped
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val barCount = 3
            val gap = dp(2).toFloat()
            val barW = ((width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
            val factors = floatArrayOf(0.65f, 1.0f, 0.78f)
            val paint = if (level > 0.04f) activePaint else idlePaint
            val radius = barW / 2f

            for (i in 0 until barCount) {
                val minH = height * 0.22f
                val barH = (minH + (height - minH) * (level * factors[i]).coerceIn(0f, 1f))
                val left = i * (barW + gap)
                val top = (height - barH) / 2f
                canvas.drawRoundRect(left, top, left + barW, top + barH, radius, radius, paint)
            }
        }
    }

    // endregion

    // region Helpers

    private fun onMain(block: () -> Unit) {
        if (isMainThread()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun isMainThread(): Boolean = Looper.myLooper() == Looper.getMainLooper()

    private fun screenSize(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        @Suppress("DEPRECATION")
        val metrics = android.util.DisplayMetrics().also {
            windowManager.defaultDisplay.getRealMetrics(it)
        }
        return metrics.widthPixels to metrics.heightPixels
    }

    private fun dp(value: Int): Int = dp(value.toFloat())

    private fun dp(value: Float): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    // endregion

    private companion object {
        const val TAG = "FloatingOverlay"

        val DEFAULT_TITLE: String get() = localText(R.string.service_live_captions)
        val EMPTY_TEXT: String get() = localText(R.string.service_waiting_for_captions)

        val CONTENT_DESC_FULLSCREEN: String get() = localText(R.string.service_back_to_app)
        val CONTENT_DESC_MINIMIZE: String get() = localText(R.string.service_minimize_to_bubble)
        val CONTENT_DESC_EXPAND_BUBBLE: String get() = localText(R.string.service_expand_captions)
        val CONTENT_DESC_LOCK: String get() = localText(R.string.service_lock_overlay)
        val CONTENT_DESC_PAUSE: String get() = localText(R.string.service_pause_captions)
        val CONTENT_DESC_RESUME: String get() = localText(R.string.service_resume_captions)
        val CONTENT_DESC_STOP: String get() = localText(R.string.service_stop_captions)
        val CONTENT_DESC_RESIZE: String get() = localText(R.string.service_drag_to_resize)
        val CONTENT_DESC_TRANSLATE: String get() = localText(R.string.service_live_translation)

        const val BUBBLE_SIZE_DP = 48

        const val TITLE_TEXT_SP = 12f
        const val SECONDARY_TEXT_SCALE = 0.6f
        const val BADGE_TEXT_SCALE = 0.55f
        const val LINE_SPACING_MULTIPLIER = 1.15f

        const val CARD_CORNER_RADIUS_DP = 16f
        const val MIN_CARD_WIDTH_DP = 200
        const val MAX_LANDSCAPE_INIT_WIDTH_DP = 580
        const val MIN_CARD_HEIGHT_DP = 128
        const val DEFAULT_CARD_HEIGHT_DP = 176
        const val INITIAL_BOTTOM_MARGIN_DP = 32
        const val CORNER_HANDLE_TOUCH_DP = 24
        const val AUTO_SCROLL_THRESHOLD_DP = 36

        const val PORTRAIT_WIDTH_FRACTION = 0.88f
        const val LANDSCAPE_WIDTH_FRACTION = 0.68f
        const val MAX_INIT_HEIGHT_FRACTION = 0.42f
        const val MAX_CARD_WIDTH_FRACTION = 0.98f
        const val MAX_CARD_HEIGHT_FRACTION = 0.72f

        const val MAX_OVERLAY_CAPTIONS = 50
        const val POP_IN_DURATION_MS = 160L

        val CARD_COLOR = 0xFF12151C.toInt()
        val TEXT_COLOR = 0xFFFFFFFF.toInt()
        val DIM_TEXT_COLOR = 0xFFB4BECC.toInt()
        val SHADOW_COLOR = 0xAA000000.toInt()
        val CARD_STROKE_COLOR = 0x33FFFFFF
        val HEADER_BUTTON_COLOR = 0x33FFFFFF

        val BADGE_COLORS = intArrayOf(
            Color.parseColor("#4C8DFF"),
            Color.parseColor("#2FBF8F"),
            Color.parseColor("#F2A33A"),
            Color.parseColor("#B075FF"),
            Color.parseColor("#F2617A"),
            Color.parseColor("#25B9D6"),
        )
    }
}
