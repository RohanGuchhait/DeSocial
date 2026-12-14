/*
 * Copyright (c) 2017 DuckDuckGo
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Adapted from DuckDuckGoWebView (https://github.com/duckduckgo/Android),
 * originally based on https://github.com/takahirom/webview-in-coordinatorlayout,
 * modified for DeSocial.
 */

package com.opensource.desocial.ui.web

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.webkit.WebView
import androidx.core.view.NestedScrollingChild3
import androidx.core.view.NestedScrollingChildHelper
import androidx.core.view.ViewCompat

/**
 * WebView with NestedScrollingChild3 support and top-overscroll tracking so pull-to-refresh
 * only activates on a fresh downward gesture started at the top of the root document.
 */
class NestedScrollWebView : WebView, NestedScrollingChild3 {

    private var lastClampedTopY: Boolean = true
    private var contentAllowsSwipeToRefresh: Boolean = true
    private var enableSwipeRefreshCallback: ((Boolean) -> Unit)? = null
    private var hasGestureFinished: Boolean = true
    private var canSwipeToRefresh: Boolean = true

    private var lastY: Int = 0
    private var lastDeltaY: Int = 0
    private val scrollOffset = IntArray(2)
    private val scrollConsumed = IntArray(2)
    private var nestedOffsetY: Int = 0
    private val nestedScrollHelper = NestedScrollingChildHelper(this)

    constructor(context: Context) : this(context, null)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        isNestedScrollingEnabled = true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val event = MotionEvent.obtain(ev)
        try {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                nestedOffsetY = 0
            }

            val eventY = event.y.toInt()
            event.offsetLocation(0f, nestedOffsetY.toFloat())

            return when (action) {
                MotionEvent.ACTION_UP -> {
                    hasGestureFinished = true
                    val handled = super.onTouchEvent(event)
                    stopNestedScroll()
                    // Re-arm for the next gesture if the finger lifted while already at the top.
                    if (lastClampedTopY && scrollY == 0) {
                        canSwipeToRefresh = true
                        enableSwipeRefresh(true)
                    }
                    handled
                }

                MotionEvent.ACTION_MOVE -> {
                    var deltaY = lastY - eventY
                    lastClampedTopY = deltaY <= 0

                    if (dispatchNestedPreScroll(0, deltaY, scrollConsumed, scrollOffset)) {
                        deltaY -= scrollConsumed[1]
                        lastY = eventY - scrollOffset[1]
                        event.offsetLocation(0f, (-scrollOffset[1]).toFloat())
                        nestedOffsetY += scrollOffset[1]
                    }

                    lastDeltaY = deltaY
                    val handled = super.onTouchEvent(event)

                    if (dispatchNestedScroll(0, scrollOffset[1], 0, deltaY, scrollOffset)) {
                        event.offsetLocation(0f, scrollOffset[1].toFloat())
                        nestedOffsetY += scrollOffset[1]
                        lastY -= scrollOffset[1]
                    }

                    handled
                }

                MotionEvent.ACTION_DOWN -> {
                    hasGestureFinished = false
                    lastDeltaY = 0
                    // Keep swipe-to-refresh off until onOverScrolled confirms top overscroll.
                    enableSwipeRefresh(false)

                    val handled = super.onTouchEvent(event)
                    lastY = eventY
                    startNestedScroll(ViewCompat.SCROLL_AXIS_VERTICAL)
                    handled
                }

                MotionEvent.ACTION_CANCEL -> {
                    hasGestureFinished = true
                    val handled = super.onTouchEvent(event)
                    stopNestedScroll()
                    handled
                }

                else -> {
                    val handled = super.onTouchEvent(event)
                    stopNestedScroll()
                    handled
                }
            }
        } finally {
            event.recycle()
        }
    }

    override fun onOverScrolled(
        scrollX: Int,
        scrollY: Int,
        clampedX: Boolean,
        clampedY: Boolean,
    ) {
        // Factor in lastDeltaY so only clamping at the top edge counts.
        lastClampedTopY = clampedY && lastDeltaY <= 0

        if (!lastClampedTopY) {
            // User scrolled away from the top; require a new gesture before allowing refresh.
            canSwipeToRefresh = false
        }

        if (lastClampedTopY && hasGestureFinished) {
            canSwipeToRefresh = true
        }

        enableSwipeRefresh(
            canSwipeToRefresh && clampedY && scrollY == 0 && (lastDeltaY <= 0 || nestedOffsetY == 0),
        )
        super.onOverScrolled(scrollX, scrollY, clampedX, clampedY)
    }

    fun setEnableSwipeRefreshCallback(callback: (Boolean) -> Unit) {
        enableSwipeRefreshCallback = callback
    }

    fun removeEnableSwipeRefreshCallback() {
        enableSwipeRefreshCallback = null
    }

    fun setContentAllowsSwipeToRefresh(allowed: Boolean) {
        contentAllowsSwipeToRefresh = allowed
        enableSwipeRefresh(allowed && canSwipeToRefresh && lastClampedTopY && scrollY == 0)
    }

    private fun enableSwipeRefresh(enable: Boolean) {
        enableSwipeRefreshCallback?.invoke(enable && contentAllowsSwipeToRefresh)
    }

    override fun setNestedScrollingEnabled(enabled: Boolean) {
        nestedScrollHelper.isNestedScrollingEnabled = enabled
    }

    override fun isNestedScrollingEnabled(): Boolean = nestedScrollHelper.isNestedScrollingEnabled

    override fun startNestedScroll(axes: Int): Boolean = nestedScrollHelper.startNestedScroll(axes)

    override fun startNestedScroll(axes: Int, type: Int): Boolean =
        nestedScrollHelper.startNestedScroll(axes)

    override fun stopNestedScroll() {
        nestedScrollHelper.stopNestedScroll()
    }

    override fun stopNestedScroll(type: Int) {
        nestedScrollHelper.stopNestedScroll()
    }

    override fun hasNestedScrollingParent(): Boolean = nestedScrollHelper.hasNestedScrollingParent()

    override fun hasNestedScrollingParent(type: Int): Boolean =
        nestedScrollHelper.hasNestedScrollingParent()

    override fun dispatchNestedScroll(
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
        offsetInWindow: IntArray?,
    ): Boolean = nestedScrollHelper.dispatchNestedScroll(
        dxConsumed,
        dyConsumed,
        dxUnconsumed,
        dyUnconsumed,
        offsetInWindow,
    )

    override fun dispatchNestedScroll(
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
        offsetInWindow: IntArray?,
        type: Int,
    ): Boolean = nestedScrollHelper.dispatchNestedScroll(
        dxConsumed,
        dyConsumed,
        dxUnconsumed,
        dyUnconsumed,
        offsetInWindow,
    )

    override fun dispatchNestedScroll(
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
        offsetInWindow: IntArray?,
        type: Int,
        consumed: IntArray,
    ) {
        nestedScrollHelper.dispatchNestedScroll(
            dxConsumed,
            dyConsumed,
            dxUnconsumed,
            dyUnconsumed,
            offsetInWindow,
        )
    }

    override fun dispatchNestedPreScroll(
        dx: Int,
        dy: Int,
        consumed: IntArray?,
        offsetInWindow: IntArray?,
    ): Boolean = nestedScrollHelper.dispatchNestedPreScroll(dx, dy, consumed, offsetInWindow)

    override fun dispatchNestedPreScroll(
        dx: Int,
        dy: Int,
        consumed: IntArray?,
        offsetInWindow: IntArray?,
        type: Int,
    ): Boolean = nestedScrollHelper.dispatchNestedPreScroll(dx, dy, consumed, offsetInWindow)

    override fun dispatchNestedFling(
        velocityX: Float,
        velocityY: Float,
        consumed: Boolean,
    ): Boolean = nestedScrollHelper.dispatchNestedFling(velocityX, velocityY, consumed)

    override fun dispatchNestedPreFling(
        velocityX: Float,
        velocityY: Float,
    ): Boolean = nestedScrollHelper.dispatchNestedPreFling(velocityX, velocityY)
}
