package com.example.ui.components

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.annotation.RequiresApi

/**
 * A non-touchable overlay window placed below the interactive HUD. Its Window background owns
 * the native backdrop blur and a dynamic outline; the normal HUD view remains the sharp layer.
 */
class LiveHudBackdropWindow(context: Context, cutoutMode: Int? = null) : Dialog(context, android.R.style.Theme_Translucent_NoTitleBar) {
    private val backdropDrawable = LiveBackdropDrawable()
    private val content = View(context)
    private val windowRect = RectF()
    private val decorLocation = IntArray(2)
    private var appliedBlurRadiusPx = -1
    private var hasActiveBackdrop = false
    private var appliedWindowAlpha = -1f
    private var screenOffsetX = 0
    private var screenOffsetY = 0
    private var hasScreenOffset = false
    private var lastScreenX = 0
    private var lastScreenY = 0

    init {
        setContentView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        window?.apply {
            setBackgroundDrawable(backdropDrawable)
            setDimAmount(0f)
            clearFlags(LayoutParams.FLAG_DIM_BEHIND)
            addFlags(
                LayoutParams.FLAG_NOT_FOCUSABLE or
                    LayoutParams.FLAG_NOT_TOUCHABLE or
                    LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    LayoutParams.FLAG_HARDWARE_ACCELERATED
            )
            attributes = attributes.apply {
                type = LayoutParams.TYPE_APPLICATION_OVERLAY
                format = PixelFormat.TRANSLUCENT
                gravity = Gravity.TOP or Gravity.START
                width = 1
                height = 1
                x = 0
                y = 0
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && cutoutMode != null) {
                    layoutInDisplayCutoutMode = cutoutMode
                }
            }
        }
        content.isClickable = false
        content.isFocusable = false
    }

    fun showUnderHud() {
        if (!isShowing) {
            show()
            window?.decorView?.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    refreshScreenCoordinateOffset()
                    refreshBlurSurface()
                }
                override fun onViewDetachedFromWindow(v: View) = Unit
            })
        }
    }

    fun refreshBlurSurface() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && appliedBlurRadiusPx > 0) {
            setNativeBlurRadius(appliedBlurRadiusPx)
        }
        backdropDrawable.invalidateSelf()
        window?.decorView?.invalidateOutline()
        window?.decorView?.invalidate()
    }

    /** Re-capture the system's screen-to-window coordinate offset after display/inset changes. */
    fun refreshScreenCoordinateOffset() {
        val decor = window?.decorView ?: return
        val params = window?.attributes ?: return
        decor.getLocationOnScreen(decorLocation)
        screenOffsetX = decorLocation[0] - params.x
        screenOffsetY = decorLocation[1] - params.y
        hasScreenOffset = true
    }

    private fun updateWindowBounds(width: Int, height: Int, screenX: Int, screenY: Int) {
        val w = window ?: return
        val params = w.attributes
        if (!hasScreenOffset) refreshScreenCoordinateOffset()
        val x = screenX - screenOffsetX
        val y = screenY - screenOffsetY
        if (params.width == width && params.height == height && params.x == x && params.y == y) return
        params.width = width.coerceAtLeast(1)
        params.height = height.coerceAtLeast(1)
        params.x = x
        params.y = y
        try { w.attributes = params } catch (_: RuntimeException) { }
    }

    fun setBackdropWindowAlpha(alpha: Float) {
        val safeAlpha = alpha.coerceIn(0f, 1f)
        if (appliedWindowAlpha == safeAlpha) return
        appliedWindowAlpha = safeAlpha
        window?.decorView?.alpha = safeAlpha
    }

    fun updateBackdrop(
        screenRect: RectF,
        radiusPx: Float,
        tintColor: Int,
        tintAlpha: Int,
        blurRadiusPx: Int
    ) {
        if (screenRect.isEmpty) {
            clearBackdrop()
            return
        }
        val screenLeft = kotlin.math.floor(screenRect.left).toInt()
        val screenTop = kotlin.math.floor(screenRect.top).toInt()
        val screenRight = kotlin.math.ceil(screenRect.right).toInt()
        val screenBottom = kotlin.math.ceil(screenRect.bottom).toInt()
        val width = (screenRight - screenLeft).coerceAtLeast(1)
        val height = (screenBottom - screenTop).coerceAtLeast(1)
        updateWindowBounds(width, height, screenLeft, screenTop)

        hasActiveBackdrop = true
        lastScreenX = screenLeft
        lastScreenY = screenTop
        // The native window now has exactly the backdrop's screen-space bounds. Keep its
        // drawable, outline and compositor blur region in the same local coordinate space.
        windowRect.set(
            screenRect.left - screenLeft,
            screenRect.top - screenTop,
            screenRect.right - screenLeft,
            screenRect.bottom - screenTop
        )
        val outlineChanged = backdropDrawable.update(
            windowRect,
            radiusPx,
            tintColor,
            tintAlpha
        )
        val blurChanged = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && appliedBlurRadiusPx != blurRadiusPx
        if (blurChanged) {
            setNativeBlurRadius(blurRadiusPx.coerceAtLeast(0))
            appliedBlurRadiusPx = blurRadiusPx.coerceAtLeast(0)
        }
        if (outlineChanged) window?.decorView?.invalidateOutline()
        // Re-damage the existing surface without transacting layout when its geometry is unchanged.
        backdropDrawable.invalidateSelf()
        window?.decorView?.invalidate()
    }

    fun clearBackdrop() {
        if (!hasActiveBackdrop) return
        hasActiveBackdrop = false
        backdropDrawable.update(windowRect.apply { setEmpty() }, 0f, Color.TRANSPARENT, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && appliedBlurRadiusPx != 0) {
            setNativeBlurRadius(0)
            appliedBlurRadiusPx = 0
        }
        updateWindowBounds(1, 1, lastScreenX, lastScreenY)
        window?.decorView?.invalidateOutline()
        window?.decorView?.invalidate()
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun setNativeBlurRadius(radiusPx: Int) {
        window?.setBackgroundBlurRadius(radiusPx)
    }

    private class LiveBackdropDrawable : Drawable() {
        private val rect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var radius = 0f

        fun update(nextRect: RectF, nextRadius: Float, color: Int, alpha: Int): Boolean {
            if (rect == nextRect && radius == nextRadius && paint.color == color && paint.alpha == alpha) return false
            rect.set(nextRect)
            radius = nextRadius.coerceAtLeast(0f)
            paint.color = color
            paint.alpha = alpha.coerceIn(0, 255)
            invalidateSelf()
            return true
        }

        override fun draw(canvas: Canvas) {
            if (rect.isEmpty || paint.alpha == 0) return
            canvas.drawRoundRect(rect, radius, radius, paint)
        }

        override fun getOutline(outline: Outline) {
            if (rect.isEmpty) outline.setEmpty()
            else outline.setRoundRect(
                rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt(), radius
            )
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha.coerceIn(0, 255); invalidateSelf() }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
        @Deprecated("Deprecated by Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
