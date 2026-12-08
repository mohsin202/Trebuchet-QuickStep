/*
 * Copyright (C) 2011 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewDebug;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import java.util.function.Consumer;

/**
 * View class that represents the bottom row of the home screen.
 */
public class Hotseat extends CellLayout implements Insettable {

    // Ratio of empty space, qsb should take up to appear visually centered.
    public static final float QSB_CENTER_FACTOR = .325f;

    @ViewDebug.ExportedProperty(category = "launcher")
    private boolean mHasVerticalHotseat;
    private Workspace mWorkspace;
    private boolean mSendTouchToWorkspace;
    @Nullable
    private Consumer<Boolean> mOnVisibilityAggregatedCallback;

    // ---- paged favourite tray ----
    private boolean mDragActive;
    private boolean mScrolling;
    private float mDownX;
    private float mDownY;
    private int mScrollAtDown;
    private VelocityTracker mVelocity;
    private ValueAnimator mSnapAnim;
    private final int mTouchSlop;
    private final Alarm mEdgeAlarm = new Alarm();
    private int mEdgeDir;
    private final Paint mDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable mClampRunnable = () -> {
        if (!mDragActive) snapToPage(currentPage(), false);
    };

    private final View mQsb;
    private final int mQsbHeight;

    public Hotseat(Context context) {
        this(context, null);
    }

    public Hotseat(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public Hotseat(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);

        mQsb = LayoutInflater.from(context).inflate(R.layout.search_container_hotseat, this, false);
        addView(mQsb);

        mQsbHeight = getResources().getDimensionPixelSize(R.dimen.qsb_widget_height);
        mTouchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    /**
     * Returns orientation specific cell X given invariant order in the hotseat
     */
    public int getCellXFromOrder(int rank) {
        return mHasVerticalHotseat ? 0 : rank;
    }

    /**
     * Returns orientation specific cell Y given invariant order in the hotseat
     */
    public int getCellYFromOrder(int rank) {
        return mHasVerticalHotseat ? (getCountY() - (rank + 1)) : 0;
    }

    public void resetLayout(boolean hasVerticalHotseat) {
        removeAllViewsInLayout();
        mHasVerticalHotseat = hasVerticalHotseat;
        DeviceProfile dp = mActivity.getDeviceProfile();
        if (hasVerticalHotseat) {
            setGridSize(1, dp.numShownHotseatIcons);
        } else {
            setGridSize(dp.inv.numDatabaseHotseatIcons, 1);
        }
        scrollTo(0, 0);
    }

    @Override
    public void setInsets(Rect insets) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) getLayoutParams();
        DeviceProfile grid = mActivity.getDeviceProfile();

        if (grid.isVerticalBarLayout()) {
            mQsb.setVisibility(View.GONE);
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
            if (grid.isSeascape()) {
                lp.gravity = Gravity.LEFT;
                lp.width = grid.hotseatBarSizePx + insets.left;
            } else {
                lp.gravity = Gravity.RIGHT;
                lp.width = grid.hotseatBarSizePx + insets.right;
            }
        } else {
            mQsb.setVisibility(View.VISIBLE);
            lp.gravity = Gravity.BOTTOM;
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = (grid.isTaskbarPresent
                    ? grid.workspacePadding.bottom
                        : grid.hotseatBarSizePx)
                    + (grid.isTaskbarPresent ? grid.taskbarSize : insets.bottom);
        }

        Rect padding = grid.getHotseatLayoutPadding(getContext());
        setPadding(padding.left, padding.top, padding.right, padding.bottom);
        setLayoutParams(lp);
        InsettableFrameLayout.dispatchInsets(this, insets);
    }

    public void setWorkspace(Workspace w) {
        mWorkspace = w;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        // Horizontal drags inside the tray scroll its pages. When the tray has a single page the
        // drag is handed to the Workspace as before.
        int yThreshold = getMeasuredHeight() - getPaddingBottom();
        if (mWorkspace == null || ev.getY() > yThreshold) {
            return false;
        }
        if (mScrolling) {
            return true;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownX = ev.getX();
                mDownY = ev.getY();
                mScrollAtDown = getScrollX();
                mSendTouchToWorkspace = false;
                if (mSnapAnim != null) mSnapAnim.cancel();
                break;
            case MotionEvent.ACTION_MOVE:
                if (!mHasVerticalHotseat && maxScroll() > 0
                        && Math.abs(ev.getX() - mDownX) > mTouchSlop
                        && Math.abs(ev.getX() - mDownX) > Math.abs(ev.getY() - mDownY)) {
                    mScrolling = true;
                    mScrollAtDown = getScrollX();
                    mDownX = ev.getX();
                    mVelocity = VelocityTracker.obtain();
                    mVelocity.addMovement(ev);
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                break;
            default:
                break;
        }
        mSendTouchToWorkspace = mWorkspace.onInterceptTouchEvent(ev);
        return mSendTouchToWorkspace;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (mScrolling) {
            if (mVelocity == null) mVelocity = VelocityTracker.obtain();
            mVelocity.addMovement(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    scrollTo(Math.max(0, Math.min(maxScroll(),
                            Math.round(mScrollAtDown - (event.getX() - mDownX)))), 0);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mVelocity.computeCurrentVelocity(1000);
                    float vx = mVelocity.getXVelocity();
                    mVelocity.recycle();
                    mVelocity = null;
                    mScrolling = false;
                    int page = currentPage();
                    float step = Math.max(1, pageStep());
                    float frac = getScrollX() / step - (float) Math.floor(getScrollX() / step);
                    int target;
                    if (Math.abs(vx) > 800) {
                        int base = (int) Math.floor(getScrollX() / step);
                        target = vx < 0 ? base + 1 : base;
                    } else {
                        target = Math.round(getScrollX() / step);
                    }
                    snapToPage(target, true);
                    break;
                default:
                    break;
            }
            return true;
        }
        // See comment in #onInterceptTouchEvent
        if (mSendTouchToWorkspace) {
            final int action = event.getAction();
            switch (action & MotionEvent.ACTION_MASK) {
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mSendTouchToWorkspace = false;
            }
            return mWorkspace.onTouchEvent(event);
        }
        // Always let touch follow through to Workspace.
        return false;
    }

    // ------------------------------------------------------------------ paging

    private int pageCapacity() {
        return Math.max(1, mActivity.getDeviceProfile().numShownHotseatIcons);
    }

    private int pageStep() {
        return pageCapacity() * (getCellWidth() + mActivity.getDeviceProfile()
                .cellLayoutBorderSpacePx.x);
    }

    /** Number of pages that can currently be reached (one extra empty page while dragging). */
    public int getPageCount() {
        if (mHasVerticalHotseat) return 1;
        int cap = pageCapacity();
        int maxRank = -1;
        ShortcutAndWidgetContainer c = getShortcutsAndWidgets();
        for (int i = 0; i < c.getChildCount(); i++) {
            View v = c.getChildAt(i);
            if (v.getLayoutParams() instanceof CellLayout.LayoutParams) {
                maxRank = Math.max(maxRank, ((CellLayout.LayoutParams) v.getLayoutParams()).cellX);
            }
        }
        int pages = maxRank / cap + 1;
        if (mDragActive) pages++;
        int total = (getCountX() + cap - 1) / cap;
        return Math.max(1, Math.min(pages, total));
    }

    private int maxScroll() {
        return Math.max(0, (getPageCount() - 1) * pageStep());
    }

    private int currentPage() {
        int step = pageStep();
        return step <= 0 ? 0 : Math.round(getScrollX() / (float) step);
    }

    /** Scrolls the tray to a page, clamped to the reachable pages. */
    public void snapToPage(int page, boolean animate) {
        int target = Math.max(0, Math.min(page * pageStep(), maxScroll()));
        if (mSnapAnim != null) mSnapAnim.cancel();
        if (!animate) {
            scrollTo(target, 0);
            return;
        }
        mSnapAnim = ValueAnimator.ofInt(getScrollX(), target);
        mSnapAnim.setDuration(220);
        mSnapAnim.addUpdateListener(a -> scrollTo((int) a.getAnimatedValue(), 0));
        mSnapAnim.start();
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        mLastScroll = android.os.SystemClock.uptimeMillis();
        invalidate();
        // the search box does not scroll with the icons
        mQsb.setTranslationX(l);
    }

    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (child == getShortcutsAndWidgets() && !mHasVerticalHotseat) {
            canvas.save();
            canvas.clipRect(getScrollX() + getPaddingLeft(), 0,
                    getScrollX() + getWidth() - getPaddingRight(), getHeight());
            boolean r = super.drawChild(canvas, child, drawingTime);
            canvas.restore();
            return r;
        }
        return super.drawChild(canvas, child, drawingTime);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        int pages = getPageCount();
        if (pages <= 1 || mHasVerticalHotseat) return;
        float d = getResources().getDisplayMetrics().density;
        // same look and timing as the home screen's WorkspacePageIndicator line
        long el = android.os.SystemClock.uptimeMillis() - mLastScroll;
        long delay = ViewConfiguration.getScrollDefaultDelay();
        long fade = Math.max(1, ViewConfiguration.getScrollBarFadeDuration());
        float a = (mDragActive || mScrolling) ? 1f
                : el < delay ? 1f : Math.max(0f, 1f - (el - delay) / (float) fade);
        if (a <= 0f) return;
        float lh = getResources().getDimensionPixelSize(R.dimen.workspace_page_indicator_line_height);
        float y = getHeight() - getPaddingBottom() + 6 * d;
        if (getPaddingBottom() < 12 * d) {
            y = Math.max(2 * d, getPaddingTop() - 4 * d);
        }
        float left = getScrollX() + getPaddingLeft();
        float trackW = getWidth() - getPaddingLeft() - getPaddingRight();
        float thumbW = trackW / pages;
        float step = Math.max(1, pageStep());
        float frac = Math.max(0f, Math.min(1f, getScrollX() / (step * (pages - 1))));
        float x = left + (trackW - thumbW) * frac;
        mDotPaint.setStyle(Paint.Style.FILL);
        mDotPaint.setShadowLayer(0, 0, 0, 0);
        mDotPaint.setColor(0xFFFFFFFF);
        mDotPaint.setAlpha((int) (0.70f * 255 * a));
        canvas.drawRoundRect(x, y - lh / 2, x + thumbW, y + lh / 2, lh, lh, mDotPaint);
        if (!mDragActive && !mScrolling) {
            if (el < delay) postInvalidateDelayed(delay - el + 1);
            else if (a > 0f) postInvalidateOnAnimation();
        }
    }

    private long mLastScroll;

    @Override
    public int getUnusedHorizontalSpace() {
        if (mHasVerticalHotseat) return super.getUnusedHorizontalSpace();
        int cap = pageCapacity();
        int bx = mActivity.getDeviceProfile().cellLayoutBorderSpacePx.x;
        return getMeasuredWidth() - getPaddingLeft() - getPaddingRight()
                - cap * getCellWidth() - (cap - 1) * bx;
    }

    @Override
    void onDragEnter() {
        mDragActive = true;
        removeCallbacks(mClampRunnable);
        super.onDragEnter();
    }

    @Override
    void onDragExit() {
        mDragActive = false;
        mEdgeAlarm.cancelAlarm();
        mEdgeDir = 0;
        // after the drop has been handled, fall back to a page that still exists
        removeCallbacks(mClampRunnable);
        postDelayed(mClampRunnable, 500);
        super.onDragExit();
    }

    /**
     * Called while an icon is dragged over the tray. {@code contentX} is in the tray's own
     * (scrolled) coordinates. Holding the icon at the left/right end flips to the neighbouring
     * page, creating a new one when the tray is full - like the home screen.
     */
    public void onDragOverEdge(float contentX) {
        if (mHasVerticalHotseat) return;
        float x = contentX - getScrollX();
        float zone = Math.max(getCellWidth() / 2f, 24 * getResources().getDisplayMetrics().density);
        int dir = 0;
        if (x < getPaddingLeft() + zone) {
            dir = -1;
        } else if (x > getWidth() - getPaddingRight() - zone) {
            dir = 1;
        }
        int cur = currentPage();
        boolean can = dir < 0 ? cur > 0 : dir > 0 && cur < getPageCount() - 1;
        if (!can) {
            mEdgeAlarm.cancelAlarm();
            mEdgeDir = 0;
            return;
        }
        if (dir != mEdgeDir || !mEdgeAlarm.alarmPending()) {
            mEdgeDir = dir;
            final int d = dir;
            mEdgeAlarm.setOnAlarmListener(alarm -> {
                snapToPage(currentPage() + d, true);
                mEdgeDir = 0;
            });
            mEdgeAlarm.setAlarm(550);
        }
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);

        if (mOnVisibilityAggregatedCallback != null) {
            mOnVisibilityAggregatedCallback.accept(isVisible);
        }
    }

    /** Sets a callback to be called onVisibilityAggregated */
    public void setOnVisibilityAggregatedCallback(@Nullable Consumer<Boolean> callback) {
        mOnVisibilityAggregatedCallback = callback;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int visibleW = 0;
        if (!mHasVerticalHotseat) {
            DeviceProfile dp = mActivity.getDeviceProfile();
            int cap = pageCapacity();
            int w = MeasureSpec.getSize(widthMeasureSpec);
            int h = MeasureSpec.getSize(heightMeasureSpec);
            visibleW = w - getPaddingLeft() - getPaddingRight();
            int cw = DeviceProfile.calculateCellWidth(visibleW, dp.cellLayoutBorderSpacePx.x, cap);
            int ch = DeviceProfile.calculateCellHeight(h - getPaddingTop() - getPaddingBottom(),
                    dp.cellLayoutBorderSpacePx.y, 1);
            if (cw > 0 && ch > 0 && (cw != getCellWidth() || ch != getCellHeight())) {
                setCellDimensions(cw, ch);
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

        if (!mHasVerticalHotseat) {
            // make the icon container as wide as all pages together
            int bx = mActivity.getDeviceProfile().cellLayoutBorderSpacePx.x;
            int total = getCountX() * getCellWidth() + (getCountX() - 1) * bx;
            getShortcutsAndWidgets().measure(
                    MeasureSpec.makeMeasureSpec(Math.max(total, 1), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(
                            getShortcutsAndWidgets().getMeasuredHeight(), MeasureSpec.EXACTLY));
        } else {
            visibleW = getShortcutsAndWidgets().getMeasuredWidth();
        }
        mQsb.measure(MeasureSpec.makeMeasureSpec(
                        mHasVerticalHotseat ? visibleW : getMeasuredWidth() - getPaddingLeft()
                                - getPaddingRight(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(mQsbHeight, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);

        if (!mHasVerticalHotseat) {
            ShortcutAndWidgetContainer c = getShortcutsAndWidgets();
            c.layout(c.getLeft(), c.getTop(), c.getLeft() + c.getMeasuredWidth(), c.getBottom());
            if (getScrollX() > maxScroll() && !mDragActive) {
                scrollTo(maxScroll(), 0);
            }
        }

        int qsbWidth = mQsb.getMeasuredWidth();
        int left = (r - l - qsbWidth) / 2;
        int right = left + qsbWidth;

        int bottom = b - t - mActivity.getDeviceProfile().getQsbOffsetY();
        int top = bottom - mQsbHeight;
        mQsb.layout(left, top, right, bottom);
    }

    /**
     * Sets the alpha value of just our ShortcutAndWidgetContainer.
     */
    public void setIconsAlpha(float alpha) {
        getShortcutsAndWidgets().setAlpha(alpha);
    }

    public float getIconsAlpha() {
        return getShortcutsAndWidgets().getAlpha();
    }

    /**
     * Returns the QSB inside hotseat
     */
    public View getQsb() {
        return mQsb;
    }

}
