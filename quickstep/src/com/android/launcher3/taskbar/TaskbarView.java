/*
 * Copyright (C) 2021 The Android Open Source Project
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
package com.android.launcher3.taskbar;

import android.content.Context;
import android.content.res.Resources;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.BubbleTextView;
import com.android.launcher3.Insettable;
import com.android.launcher3.R;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.icons.BitmapInfo;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.model.data.FolderInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.uioverrides.ApiWrapper;
import com.android.launcher3.views.ActivityContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Hosts the Taskbar content such as Hotseat and Recent Apps. Drawn on top of other apps.
 */
public class TaskbarView extends FrameLayout implements FolderIcon.FolderIconParent, Insettable {

    private final int[] mTempOutLocation = new int[2];

    private final Rect mIconLayoutBounds = new Rect();
    private final int mIconTouchSize;
    private final int mItemMarginLeftRight;
    private final int mItemPadding;

    private final TaskbarActivityContext mActivityContext;

    // Initialized in init.
    private TaskbarViewController.TaskbarViewCallbacks mControllerCallbacks;
    private View.OnClickListener mIconClickListener;
    private View.OnLongClickListener mIconLongClickListener;

    // Prevents dispatching touches to children if true
    private boolean mTouchEnabled = true;

    // Only non-null when the corresponding Folder is open.
    private @Nullable FolderIcon mLeaveBehindFolderIcon;

    // ---- paging / running apps (added) ----
    private ItemInfo[] mPinned = new ItemInfo[0];
    private int mPinnedChildCount = 0;
    private final ArrayList<WorkspaceItemInfo> mRunning = new ArrayList<>();
    private final HashMap<String, WorkspaceItemInfo> mRunningInfoCache = new HashMap<>();
    private List<String> mRunningPackages = new ArrayList<>();
    private String mActivePackage;
    private boolean mInApp = false;
    private AppInfo[] mAllApps = new AppInfo[0];

    private boolean mOverflow = false;
    private float mScroll = 0;
    private int mMaxScroll = 0;
    private int mCapacity = 1;
    private ValueAnimator mScrollAnim;
    private float mDownX, mDownY, mLastX, mScrollAtDown;
    private boolean mDragging = false;
    private VelocityTracker mVelocity;
    private final int mTouchSlop;
    private final int mMinFling;
    private final Paint mBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float mDp;
    private int mScrollLeft;
    private int mScrollRight;
    public static final String ACTION_ALL_APPS = "com.android.launcher3.TASKBAR_ALL_APPS";
    private WorkspaceItemInfo mAllAppsItem;

    public TaskbarView(@NonNull Context context) {
        this(context, null);
    }

    public TaskbarView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TaskbarView(@NonNull Context context, @Nullable AttributeSet attrs,
            int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    public TaskbarView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        mActivityContext = ActivityContext.lookupContext(context);

        ViewConfiguration vc = ViewConfiguration.get(context);
        mTouchSlop = vc.getScaledTouchSlop();
        mMinFling = vc.getScaledMinimumFlingVelocity() * 6;
        mDp = context.getResources().getDisplayMetrics().density;
        mBarPaint.setColor(0xFFFFFFFF);
        setChildrenDrawingOrderEnabled(true);

        Resources resources = getResources();
        mIconTouchSize = resources.getDimensionPixelSize(R.dimen.taskbar_icon_touch_size);

        int actualMargin = resources.getDimensionPixelSize(R.dimen.taskbar_icon_spacing);
        int actualIconSize = mActivityContext.getDeviceProfile().iconSizePx;

        // We layout the icons to be of mIconTouchSize in width and height
        mItemMarginLeftRight = actualMargin - (mIconTouchSize - actualIconSize) / 2;
        mItemPadding = (mIconTouchSize - actualIconSize) / 2;

        // Needed to draw folder leave-behind when opening one.
        setWillNotDraw(false);
    }

    protected void init(TaskbarViewController.TaskbarViewCallbacks callbacks) {
        mControllerCallbacks = callbacks;
        mIconClickListener = mControllerCallbacks.getIconOnClickListener();
        mIconLongClickListener = mControllerCallbacks.getIconOnLongClickListener();

        setOnLongClickListener(mControllerCallbacks.getBackgroundOnLongClickListener());
    }

    private void removeAndRecycle(View view) {
        removeView(view);
        view.setOnClickListener(null);
        view.setOnLongClickListener(null);
        if (!(view.getTag() instanceof FolderInfo)) {
            mActivityContext.getViewCache().recycleView(view.getSourceLayoutResId(), view);
        }
        view.setTag(null);
    }

    /**
     * Inflates/binds the Hotseat views to show in the Taskbar given their ItemInfos.
     */
    protected void updateHotseatItems(ItemInfo[] hotseatItemInfos) {
        mPinned = hotseatItemInfos == null ? new ItemInfo[0] : hotseatItemInfos;
        rebuildItems();
    }

    /** Called when the foreground / running apps change. */
    public void setRunningApps(List<String> packagesInOrder, @Nullable String activePackage) {
        mRunningPackages = packagesInOrder == null ? new ArrayList<>() : packagesInOrder;
        boolean activeChanged = activePackage != null && !activePackage.equals(mActivePackage);
        mActivePackage = activePackage;
        rebuildItems();
        if (activeChanged) {
            post(this::scrollToActive);
        }
    }

    /** Brings the icon of the app in front into the visible strip of the taskbar. */
    private void scrollToActive() {
        if (!mOverflow || mActivePackage == null) return;
        final int count = getChildCount();
        for (int i = 1; i < count; i++) {
            Object tag = getChildAt(i).getTag();
            if (!(tag instanceof ItemInfo)) continue;
            Set<String> pkgs = new HashSet<>();
            collectPackages((ItemInfo) tag, pkgs);
            if (!pkgs.contains(mActivePackage)) continue;
            int stride = stride();
            int gap = separatorGap();
            float pos = (i - 1) * stride + (i >= mPinnedChildCount ? gap : 0);
            float view = (mCapacity - 1) * stride + gap;
            float target = mScroll;
            if (pos < mScroll) {
                target = pos;
            } else if (pos + stride > mScroll + view) {
                target = pos + stride - view;
            }
            target = Math.max(0, Math.min(target, mMaxScroll));
            if (Math.abs(target - mScroll) > 1) animateScrollTo(target);
            return;
        }
    }

    /** Whether an app (rather than the home screen) is currently in front. */
    public void setInApp(boolean inApp) {
        if (mInApp == inApp) return;
        mInApp = inApp;
        rebuildItems();
    }

    public AppInfo[] getAllApps() {
        return mAllApps;
    }

    public void setAllApps(AppInfo[] apps) {
        mAllApps = apps == null ? new AppInfo[0] : apps;
        rebuildItems();
    }

    private void collectPackages(ItemInfo info, Set<String> out) {
        if (info == null) return;
        if (info instanceof FolderInfo) {
            for (WorkspaceItemInfo c : ((FolderInfo) info).contents) {
                String p = c.getTargetPackage();
                if (p != null) out.add(p);
            }
        } else {
            String p = info.getTargetPackage();
            if (p != null) out.add(p);
        }
    }

    private WorkspaceItemInfo allAppsItem() {
        if (mAllAppsItem == null) {
            WorkspaceItemInfo w = new WorkspaceItemInfo();
            w.title = "";
            w.user = android.os.Process.myUserHandle();
            w.intent = new Intent(ACTION_ALL_APPS);
            int size = Math.max(96, Math.round(44 * mDp));
            Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xFFFFFFFF);
            float r = size * 0.085f;
            float a = size * 0.30f;
            float z = size * 0.62f;
            c.drawCircle(a, a, r, p);
            c.drawCircle(z, a, r, p);
            c.drawCircle(a, z, r, p);
            // small magnifier in the fourth corner
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(size * 0.05f);
            c.drawCircle(z - size * 0.02f, z - size * 0.02f, size * 0.075f, p);
            c.drawLine(z + size * 0.035f, z + size * 0.035f, z + size * 0.115f, z + size * 0.115f, p);
            w.bitmap = BitmapInfo.fromBitmap(b);
            mAllAppsItem = w;
        }
        return mAllAppsItem;
    }

    private boolean isNonDraggable(ItemInfo info) {
        return info == mAllAppsItem || isRunningInfo(info);
    }

    private boolean isRunningInfo(ItemInfo info) {
        for (WorkspaceItemInfo r : mRunning) {
            if (r == info) return true;
        }
        return false;
    }

    private void rebuildItems() {
        Set<String> pinnedPkgs = new HashSet<>();
        ArrayList<ItemInfo> all = new ArrayList<>();
        all.add(allAppsItem());
        for (ItemInfo i : mPinned) {
            if (i == null) continue;
            all.add(i);
            collectPackages(i, pinnedPkgs);
        }
        mPinnedChildCount = all.size();
        mRunning.clear();
        if (mInApp) {
            for (String pkg : mRunningPackages) {
                if (pinnedPkgs.contains(pkg)) continue;
                WorkspaceItemInfo wi = mRunningInfoCache.get(pkg);
                if (wi == null) {
                    for (AppInfo a : mAllApps) {
                        if (pkg.equals(a.getTargetPackage())) {
                            wi = new WorkspaceItemInfo(a);
                            mRunningInfoCache.put(pkg, wi);
                            break;
                        }
                    }
                }
                if (wi != null) {
                    mRunning.add(wi);
                    all.add(wi);
                }
            }
        }
        bindItems(all.toArray(new ItemInfo[0]));
        invalidate();
    }

    private void bindItems(ItemInfo[] hotseatItemInfos) {
        int nextViewIndex = 0;
        int numViewsAnimated = 0;

        for (int i = 0; i < hotseatItemInfos.length; i++) {
            ItemInfo hotseatItemInfo = hotseatItemInfos[i];
            if (hotseatItemInfo == null) {
                continue;
            }

            // Replace any Hotseat views with the appropriate type if it's not already that type.
            final int expectedLayoutResId;
            boolean isFolder = false;
            if (hotseatItemInfo.isPredictedItem()) {
                expectedLayoutResId = R.layout.taskbar_predicted_app_icon;
            } else if (hotseatItemInfo instanceof FolderInfo) {
                expectedLayoutResId = R.layout.folder_icon;
                isFolder = true;
            } else {
                expectedLayoutResId = R.layout.taskbar_app_icon;
            }

            View hotseatView = null;
            while (nextViewIndex < getChildCount()) {
                hotseatView = getChildAt(nextViewIndex);

                // see if the view can be reused
                if ((hotseatView.getSourceLayoutResId() != expectedLayoutResId)
                        || (isFolder && (hotseatView.getTag() != hotseatItemInfo))) {
                    // Unlike for BubbleTextView, we can't reapply a new FolderInfo after inflation,
                    // so if the info changes we need to reinflate. This should only happen if a new
                    // folder is dragged to the position that another folder previously existed.
                    removeAndRecycle(hotseatView);
                    hotseatView = null;
                } else {
                    // View found
                    break;
                }
            }

            if (hotseatView == null) {
                if (isFolder) {
                    FolderInfo folderInfo = (FolderInfo) hotseatItemInfo;
                    FolderIcon folderIcon = FolderIcon.inflateFolderAndIcon(expectedLayoutResId,
                            mActivityContext, this, folderInfo);
                    folderIcon.setTextVisible(false);
                    hotseatView = folderIcon;
                } else {
                    hotseatView = inflate(expectedLayoutResId);
                }
                LayoutParams lp = new LayoutParams(mIconTouchSize, mIconTouchSize);
                hotseatView.setPadding(mItemPadding, mItemPadding, mItemPadding, mItemPadding);
                addView(hotseatView, nextViewIndex, lp);
            }

            // Apply the Hotseat ItemInfos, or hide the view if there is none for a given index.
            if (hotseatView instanceof BubbleTextView
                    && hotseatItemInfo instanceof WorkspaceItemInfo) {
                BubbleTextView btv = (BubbleTextView) hotseatView;
                WorkspaceItemInfo workspaceInfo = (WorkspaceItemInfo) hotseatItemInfo;

                boolean animate = btv.shouldAnimateIconChange((WorkspaceItemInfo) hotseatItemInfo);
                btv.applyFromWorkspaceItem(workspaceInfo, animate, numViewsAnimated);
                if (animate) {
                    numViewsAnimated++;
                }
            }
            setClickAndLongClickListenersForIcon(hotseatView);
            if (isNonDraggable(hotseatItemInfo)) {
                // running-only apps are not part of the hotseat, so they can't be dragged
                hotseatView.setOnLongClickListener(null);
                hotseatView.setLongClickable(false);
            }
            nextViewIndex++;
        }
        // Remove remaining views
        while (nextViewIndex < getChildCount()) {
            removeAndRecycle(getChildAt(nextViewIndex));
        }
    }

    /**
     * Sets OnClickListener and OnLongClickListener for the given view.
     */
    public void setClickAndLongClickListenersForIcon(View icon) {
        icon.setOnClickListener(mIconClickListener);
        icon.setOnLongClickListener(mIconLongClickListener);
    }

    private int stride() {
        return Math.max(mIconTouchSize + 2 * mItemMarginLeftRight, Math.round(64 * mDp));
    }

    private int sidePad() {
        return Math.round(12 * mDp);
    }

    @Override
    protected int getChildDrawingOrder(int childCount, int i) {
        // the app drawer button (child 0) is drawn - and receives touches - last
        if (childCount <= 1) return i;
        return i == childCount - 1 ? 0 : i + 1;
    }

    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        if (mOverflow && indexOfChild(child) > 0) {
            canvas.save();
            canvas.clipRect(mScrollLeft, -10000, mScrollRight, 10000);
            boolean r = super.drawChild(canvas, child, drawingTime);
            canvas.restore();
            return r;
        }
        return super.drawChild(canvas, child, drawingTime);
    }

    /** In gesture navigation the lower part of the taskbar belongs to the app-switch swipe. */
    private boolean isGestureNav() {
        return ApiWrapper.getHotseatEndOffset(getContext()) == 0;
    }

    private int gestureZone() {
        return Math.round(20 * mDp);
    }

    private int separatorGap() {
        return (!mRunning.isEmpty() && mPinnedChildCount > 0) ? Math.round(10 * mDp) : 0;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        positionChildren();
    }

    private void positionChildren() {
        final int count = getChildCount();
        final int w = getWidth();
        final int h = getHeight();
        final int stride = stride();
        final int gap = separatorGap();
        final int content = count * stride + gap;
        final int navSpace = ApiWrapper.getHotseatEndOffset(getContext());
        final boolean rtl = isLayoutRtl();
        final int pad = sidePad();
        final int areaStart = (rtl ? navSpace : 0) + pad;
        final int areaEnd = (rtl ? w : w - navSpace) - pad;
        final int areaW = Math.max(stride, areaEnd - areaStart);
        mCapacity = Math.max(2, (areaW - gap) / stride);

        int visLeft;
        int visRight;
        int contentLeft;
        if (content <= areaW) {
            // centre the icons in the free area (left of the nav buttons)
            contentLeft = areaStart + (areaW - content) / 2;
            visLeft = contentLeft;
            visRight = contentLeft + content;
            mOverflow = false;
            mMaxScroll = 0;
            mScroll = 0;
            mScrollLeft = visLeft;
            mScrollRight = visRight;
        } else {
            int view = mCapacity * stride + gap;
            visLeft = areaStart + (areaW - view) / 2;
            visRight = visLeft + view;
            mOverflow = true;
            // the app drawer button (child 0) stays put, the rest scrolls in the remaining slots
            int scrollView = (mCapacity - 1) * stride + gap;
            int scrollContent = (count - 1) * stride + gap;
            mMaxScroll = Math.max(0, scrollContent - scrollView);
            mScroll = Math.max(0, Math.min(mScroll, mMaxScroll));
            contentLeft = visLeft;
            mScrollLeft = visLeft + stride;
            mScrollRight = visRight;
        }

        mIconLayoutBounds.left = visLeft;
        mIconLayoutBounds.right = visRight;
        mIconLayoutBounds.top = (h - mIconTouchSize) / 2;
        mIconLayoutBounds.bottom = mIconLayoutBounds.top + mIconTouchSize;
        for (int i = 0; i < count; i++) {
            int x;
            if (mOverflow && i > 0) {
                x = mScrollLeft - Math.round(mScroll) + (i - 1) * stride
                        + (i >= mPinnedChildCount ? gap : 0);
            } else {
                x = contentLeft + i * stride + (i >= mPinnedChildCount ? gap : 0);
            }
            x += (stride - mIconTouchSize) / 2;
            child_layout(i, x);
            View child = getChildAt(i);
            if (mOverflow && i > 0) {
                int cl = x - (stride - mIconTouchSize) / 2;
                // icons completely outside the visible strip must not catch touches
                child.setVisibility(cl + stride <= mScrollLeft || cl >= mScrollRight
                        ? View.INVISIBLE : View.VISIBLE);
            } else if (child.getVisibility() == View.INVISIBLE && i == 0) {
                child.setVisibility(View.VISIBLE);
            } else if (!mOverflow && child.getVisibility() == View.INVISIBLE) {
                child.setVisibility(View.VISIBLE);
            }
        }
    }

    private void child_layout(int i, int x) {
        getChildAt(i).layout(x, mIconLayoutBounds.top, x + mIconTouchSize,
                mIconLayoutBounds.bottom);
    }

    // ---------------------------------------------------------------- scrolling

    private void setScroll(float value) {
        mScroll = Math.max(0, Math.min(value, mMaxScroll));
        positionChildren();
        invalidate();
    }

    private float snapTarget(float velocityX) {
        final int stride = stride();
        final int page = Math.max(stride, (mCapacity - 1) * stride);
        boolean fast = Math.abs(velocityX) > mMinFling;
        float target;
        if (mInApp) {
            // soft scroll: one icon at a time, a fast fling moves a whole page
            if (fast) {
                target = mScroll + (velocityX < 0 ? page : -page);
            } else {
                target = mScroll;
            }
            target = Math.round(target / stride) * (float) stride;
        } else {
            int cur;
            if (fast) {
                cur = velocityX < 0
                        ? (int) Math.floor(mScroll / page) + 1
                        : (int) Math.ceil(mScroll / page) - 1;
            } else {
                cur = Math.round(mScroll / page);
            }
            target = cur * (float) page;
        }
        return Math.max(0, Math.min(target, mMaxScroll));
    }

    private void animateScrollTo(float target) {
        if (mScrollAnim != null) mScrollAnim.cancel();
        mScrollAnim = ValueAnimator.ofFloat(mScroll, target);
        mScrollAnim.setDuration(220);
        mScrollAnim.setInterpolator(new DecelerateInterpolator());
        mScrollAnim.addUpdateListener(a -> setScroll((float) a.getAnimatedValue()));
        mScrollAnim.start();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!mTouchEnabled || !mOverflow) {
            return super.onInterceptTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownX = ev.getX();
                mDownY = ev.getY();
                mLastX = mDownX;
                mScrollAtDown = mScroll;
                mDragging = false;
                if (mScrollAnim != null) mScrollAnim.cancel();
                break;
            case MotionEvent.ACTION_MOVE:
                if (!mDragging && mDownX >= mIconLayoutBounds.left && mDownX <= mIconLayoutBounds.right
                        && !(isGestureNav() && mDownY > getHeight() - gestureZone())
                        && Math.abs(ev.getX() - mDownX) > mTouchSlop
                        && Math.abs(ev.getX() - mDownX) > Math.abs(ev.getY() - mDownY)) {
                    mDragging = true;
                    mVelocity = VelocityTracker.obtain();
                    return true;
                }
                break;
            default:
                break;
        }
        return super.onInterceptTouchEvent(ev);
    }

    private boolean handleDragTouch(MotionEvent event) {
        if (!mDragging) return false;
        if (mVelocity == null) mVelocity = VelocityTracker.obtain();
        mVelocity.addMovement(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                setScroll(mScrollAtDown - (event.getX() - mDownX));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mVelocity.computeCurrentVelocity(1000);
                float vx = mVelocity.getXVelocity();
                mVelocity.recycle();
                mVelocity = null;
                mDragging = false;
                animateScrollTo(snapTarget(vx));
                break;
            default:
                break;
        }
        return true;
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (mOverflow) {
            canvas.save();
            canvas.clipRect(mIconLayoutBounds.left, -10000, mIconLayoutBounds.right, 10000);
            drawRunningMarks(canvas);
            canvas.restore();
        } else {
            drawRunningMarks(canvas);
        }
    }

    private void drawRunningMarks(Canvas canvas) {
        if (!mInApp || getChildCount() == 0) return;
        final int count = getChildCount();
        final float barH = 3 * mDp;
        final float bottom = mIconLayoutBounds.bottom - 0.5f * mDp;
        // separator between pinned and running-only apps
        if (!mRunning.isEmpty() && mPinnedChildCount > 0 && mPinnedChildCount < count) {
            View last = getChildAt(mPinnedChildCount - 1);
            View first = getChildAt(mPinnedChildCount);
            float x = (last.getRight() + first.getLeft()) / 2f;
            mBarPaint.setAlpha(110);
            canvas.drawRect(x - 0.5f * mDp, mIconLayoutBounds.top + 8 * mDp,
                    x + 0.5f * mDp, mIconLayoutBounds.bottom - 8 * mDp, mBarPaint);
        }
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (mOverflow && i > 0 && (child.getLeft() < mScrollLeft
                    || child.getRight() > mScrollRight)) continue;
            Object tag = child.getTag();
            if (!(tag instanceof ItemInfo)) continue;
            Set<String> pkgs = new HashSet<>();
            collectPackages((ItemInfo) tag, pkgs);
            boolean running = false;
            boolean active = false;
            for (String p : pkgs) {
                if (mRunningPackages.contains(p)) running = true;
                if (p.equals(mActivePackage)) active = true;
            }
            if (!running) continue;
            float cx = (child.getLeft() + child.getRight()) / 2f + child.getTranslationX();
            float half = (active ? 11 : 4) * mDp;
            mBarPaint.setAlpha(active ? 255 : 150);
            canvas.drawRoundRect(cx - half, bottom - barH, cx + half, bottom,
                    barH / 2, barH / 2, mBarPaint);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (!mTouchEnabled) {
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!mTouchEnabled) {
            return true;
        }
        if (handleDragTouch(event)) {
            return true;
        }
        if (mIconLayoutBounds.contains((int) event.getX(), (int) event.getY())) {
            // Don't allow long pressing between icons.
            return true;
        }
        if (mControllerCallbacks.onTouchEvent(event)) {
            int oldAction = event.getAction();
            try {
                event.setAction(MotionEvent.ACTION_CANCEL);
                return super.onTouchEvent(event);
            } finally {
                event.setAction(oldAction);
            }
        }
        return super.onTouchEvent(event);
    }

    public void setTouchesEnabled(boolean touchEnabled) {
        this.mTouchEnabled = touchEnabled;
    }

    /**
     * Returns whether the given MotionEvent, *in screen coorindates*, is within any Taskbar item's
     * touch bounds.
     */
    public boolean isEventOverAnyItem(MotionEvent ev) {
        getLocationOnScreen(mTempOutLocation);
        int xInOurCoordinates = (int) ev.getX() - mTempOutLocation[0];
        int yInOurCoorindates = (int) ev.getY() - mTempOutLocation[1];
        if (!isShown() || xInOurCoordinates < mIconLayoutBounds.left
                || xInOurCoordinates > mIconLayoutBounds.right
                || yInOurCoorindates < 0 || yInOurCoorindates > getHeight()) {
            return false;
        }
        if (isGestureNav()) {
            // Gesture navigation: the bottom strip is the app-switch swipe zone, and when the
            // icons do not scroll the whole bar keeps the default (previous/next app) behaviour.
            return mOverflow && yInOurCoorindates <= getHeight() - gestureZone();
        }
        return mIconLayoutBounds.contains(xInOurCoordinates, yInOurCoorindates);
    }

    public Rect getIconLayoutBounds() {
        return mIconLayoutBounds;
    }

    /**
     * Returns the app icons currently shown in the taskbar.
     */
    public View[] getIconViews() {
        final int count = getChildCount();
        View[] icons = new View[count];
        for (int i = 0; i < count; i++) {
            icons[i] = getChildAt(i);
        }
        return icons;
    }

    // FolderIconParent implemented methods.

    @Override
    public void drawFolderLeaveBehindForIcon(FolderIcon child) {
        mLeaveBehindFolderIcon = child;
        invalidate();
    }

    @Override
    public void clearFolderLeaveBehind(FolderIcon child) {
        mLeaveBehindFolderIcon = null;
        invalidate();
    }

    // End FolderIconParent implemented methods.

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mLeaveBehindFolderIcon != null) {
            canvas.save();
            canvas.translate(mLeaveBehindFolderIcon.getLeft(), mLeaveBehindFolderIcon.getTop());
            mLeaveBehindFolderIcon.getFolderBackground().drawLeaveBehind(canvas);
            canvas.restore();
        }
    }

    private View inflate(@LayoutRes int layoutResId) {
        return mActivityContext.getViewCache().getView(layoutResId, mActivityContext, this);
    }

    @Override
    public void setInsets(Rect insets) {
        // Ignore, we just implement Insettable to draw behind system insets.
    }

    public boolean areIconsVisible() {
        // Consider the overall visibility
        return getVisibility() == VISIBLE;
    }
}
