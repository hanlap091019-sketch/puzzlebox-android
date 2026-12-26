package com.hanlap.puzzlebox.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Shared base View providing smooth two-finger pinch-to-zoom and pan
 * with accurate focal-point zooming and safe tap / long-press detection.
 *
 * Subclasses work in "world coordinates" of size (worldWidth x worldHeight).
 */
abstract class ZoomableBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    protected var worldWidth: Float = 1000f
    protected var worldHeight: Float = 1000f

    protected var scaleFactor: Float = 1f
    protected var minScale: Float = 0.5f
    protected var maxScale: Float = 5.0f

    protected var translateX: Float = 0f
    protected var translateY: Float = 0f

    private var fitCalculated = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longPressTimeout = 380L
    private val handler = Handler(Looper.getMainLooper())

    private var downX = 0f
    private var downY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var multiFocusX = 0f
    private var multiFocusY = 0f
    private var hasMultiFocus = false

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var isDragging = false
    private var isScaling = false
    private var isBrushDragging = false
    private var hadMultiTouch = false
    private var longPressTriggered = false

    private val tempPoint = PointF()

    private val longPressRunnable = Runnable {
        if (!isDragging && !isScaling && !isBrushDragging && !hadMultiTouch && activePointerId != MotionEvent.INVALID_POINTER_ID) {
            longPressTriggered = true
            screenToWorld(downX, downY, tempPoint)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onBoardLongPress(tempPoint.x, tempPoint.y)
        }
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                isScaling = true
                hadMultiTouch = true
                if (isBrushDragging) {
                    isBrushDragging = false
                    onBrushDragEnd()
                }
                cancelPendingLongPress()
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val prevScale = scaleFactor
                val factor = detector.scaleFactor
                val newScale = (scaleFactor * factor).coerceIn(minScale, maxScale)
                val appliedFactor = newScale / prevScale

                val focusX = detector.focusX
                val focusY = detector.focusY

                // Zoom anchored at focal point (2-finger pan is handled directly in onTouchEvent)
                translateX = focusX - (focusX - translateX) * appliedFactor
                translateY = focusY - (focusY - translateY) * appliedFactor
                scaleFactor = newScale

                clampTranslation()
                onTransformChanged()
                invalidate()
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                isScaling = false
                clampTranslation()
                invalidate()
            }
        }
    )

    protected open fun onTransformChanged() {}
    protected abstract fun onDrawBoard(canvas: Canvas)
    protected open fun onDrawOverlay(canvas: Canvas) {}
    protected abstract fun onBoardTap(worldX: Float, worldY: Float)
    protected open fun onBoardLongPress(worldX: Float, worldY: Float) {}

    /**
     * Subclasses can override these to capture 1-finger drag inside the board
     * for bulk painting (e.g. Nonogram). Two-finger pinch/pan always works regardless.
     */
    protected open fun canStartBrushDrag(worldX: Float, worldY: Float): Boolean = false
    protected open fun onBrushDragStart(worldX: Float, worldY: Float) {}
    protected open fun onBrushDragMove(worldX: Float, worldY: Float) {}
    protected open fun onBrushDragEnd() {}

    protected fun setWorldSize(width: Float, height: Float, resetCamera: Boolean = true) {
        worldWidth = max(1f, width)
        worldHeight = max(1f, height)
        if (resetCamera && this.width > 0 && this.height > 0) {
            fitToScreen()
        } else {
            fitCalculated = false
            invalidate()
        }
    }

    /**
     * Updates world dimensions while preserving the current visible camera position
     * by shifting translation by (shiftX, shiftY) in world units.
     */
    protected fun expandWorldSize(newWidth: Float, newHeight: Float, shiftWorldX: Float, shiftWorldY: Float) {
        worldWidth = max(1f, newWidth)
        worldHeight = max(1f, newHeight)
        translateX -= shiftWorldX * scaleFactor
        translateY -= shiftWorldY * scaleFactor
        clampTranslation()
        onTransformChanged()
        invalidate()
    }

    fun resetZoom() {
        if (width > 0 && height > 0) {
            fitToScreen()
            invalidate()
        }
    }

    fun zoomBy(factor: Float) {
        if (width <= 0 || height <= 0) return
        val prevScale = scaleFactor
        val newScale = (scaleFactor * factor).coerceIn(minScale, maxScale)
        val applied = newScale / prevScale
        val cx = width * 0.5f
        val cy = height * 0.5f
        translateX = cx - (cx - translateX) * applied
        translateY = cy - (cy - translateY) * applied
        scaleFactor = newScale
        clampTranslation()
        onTransformChanged()
        invalidate()
    }

    protected open fun getFitPaddingDp(): Float = 12f

    protected fun fitToScreen() {
        val pad = getFitPaddingDp() * resources.displayMetrics.density
        val availW = max(1f, width - pad * 2f)
        val availH = max(1f, height - pad * 2f)
        val fitScale = min(availW / worldWidth, availH / worldHeight)
        minScale = fitScale * 0.85f
        maxScale = max(fitScale * 5.5f, 3.0f)
        scaleFactor = fitScale
        translateX = (width - worldWidth * scaleFactor) * 0.5f
        translateY = (height - worldHeight * scaleFactor) * 0.5f
        fitCalculated = true
        clampTranslation()
        onTransformChanged()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            if (!fitCalculated) {
                fitToScreen()
            } else {
                clampTranslation()
            }
        }
    }

    protected fun screenToWorld(sx: Float, sy: Float, out: PointF) {
        out.x = (sx - translateX) / scaleFactor
        out.y = (sy - translateY) / scaleFactor
    }

    protected open fun clampTranslation() {
        val contentW = worldWidth * scaleFactor
        val contentH = worldHeight * scaleFactor
        val marginX = min(width * 0.28f, 140f * resources.displayMetrics.density)
        val marginY = min(height * 0.28f, 140f * resources.displayMetrics.density)

        translateX = if (contentW <= width) {
            (width - contentW) * 0.5f
        } else {
            translateX.coerceIn(width - contentW - marginX, marginX)
        }

        translateY = if (contentH <= height) {
            (height - contentH) * 0.5f
        } else {
            translateY.coerceIn(height - contentH - marginY, marginY)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!fitCalculated && width > 0 && height > 0) {
            fitToScreen()
        }
        canvas.save()
        canvas.translate(translateX, translateY)
        canvas.scale(scaleFactor, scaleFactor)
        onDrawBoard(canvas)
        canvas.restore()

        onDrawOverlay(canvas)
    }

    private fun cancelPendingLongPress() {
        handler.removeCallbacks(longPressRunnable)
    }

    private fun updateMultiFocus(event: MotionEvent, skipIndex: Int = -1): Boolean {
        var sumX = 0f
        var sumY = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == skipIndex) continue
            sumX += event.getX(i)
            sumY += event.getY(i)
            count++
        }
        return if (count >= 2) {
            multiFocusX = sumX / count
            multiFocusY = sumY / count
            hasMultiFocus = true
            true
        } else {
            hasMultiFocus = false
            false
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                lastTouchX = event.x
                lastTouchY = event.y
                isDragging = false
                hadMultiTouch = false
                hasMultiFocus = false
                longPressTriggered = false
                parent?.requestDisallowInterceptTouchEvent(true)
                handler.postDelayed(longPressRunnable, longPressTimeout)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                hadMultiTouch = true
                if (isBrushDragging) {
                    isBrushDragging = false
                    onBrushDragEnd()
                }
                cancelPendingLongPress()
                updateMultiFocus(event)
                parent?.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount > 1) {
                    hadMultiTouch = true
                    if (isBrushDragging) {
                        isBrushDragging = false
                        onBrushDragEnd()
                    }
                    cancelPendingLongPress()

                    val prevX = multiFocusX
                    val prevY = multiFocusY
                    val hadPrev = hasMultiFocus
                    if (updateMultiFocus(event) && hadPrev) {
                        val dx = multiFocusX - prevX
                        val dy = multiFocusY - prevY
                        if (dx != 0f || dy != 0f) {
                            translateX += dx
                            translateY += dy
                            clampTranslation()
                            onTransformChanged()
                            invalidate()
                        }
                    }
                } else if (!isScaling && !hadMultiTouch) {
                    val index = event.findPointerIndex(activePointerId)
                    if (index >= 0) {
                        val x = event.getX(index)
                        val y = event.getY(index)
                        val dx = x - lastTouchX
                        val dy = y - lastTouchY
                        if (!isDragging && !isBrushDragging && hypot(x - downX, y - downY) > touchSlop) {
                            cancelPendingLongPress()
                            screenToWorld(downX, downY, tempPoint)
                            if (canStartBrushDrag(tempPoint.x, tempPoint.y)) {
                                isBrushDragging = true
                                onBrushDragStart(tempPoint.x, tempPoint.y)
                            } else {
                                isDragging = true
                            }
                        }
                        if (isBrushDragging) {
                            screenToWorld(x, y, tempPoint)
                            onBrushDragMove(tempPoint.x, tempPoint.y)
                        } else if (isDragging) {
                            translateX += dx
                            translateY += dy
                            clampTranslation()
                            onTransformChanged()
                            invalidate()
                        }
                        lastTouchX = x
                        lastTouchY = y
                    }
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                updateMultiFocus(event, skipIndex = pointerIndex)
                if (pointerId == activePointerId) {
                    val newIndex = if (pointerIndex == 0) 1 else 0
                    if (newIndex < event.pointerCount) {
                        activePointerId = event.getPointerId(newIndex)
                        lastTouchX = event.getX(newIndex)
                        lastTouchY = event.getY(newIndex)
                    }
                }
            }

            MotionEvent.ACTION_UP -> {
                cancelPendingLongPress()
                if (isBrushDragging) {
                    isBrushDragging = false
                    onBrushDragEnd()
                } else if (!isDragging && !isScaling && !hadMultiTouch && !longPressTriggered) {
                    screenToWorld(event.x, event.y, tempPoint)
                    onBoardTap(tempPoint.x, tempPoint.y)
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isDragging = false
                hadMultiTouch = false
                hasMultiFocus = false
                longPressTriggered = false
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelPendingLongPress()
                if (isBrushDragging) {
                    isBrushDragging = false
                    onBrushDragEnd()
                }
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isDragging = false
                isScaling = false
                hadMultiTouch = false
                hasMultiFocus = false
                longPressTriggered = false
            }
        }
        scaleDetector.onTouchEvent(event)
        return true
    }

    override fun onDetachedFromWindow() {
        cancelPendingLongPress()
        super.onDetachedFromWindow()
    }
}
