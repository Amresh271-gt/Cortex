package com.amresh.cortex;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.FrameLayout;

import androidx.viewpager2.widget.ViewPager2;

/**
 * Wraps a ViewPager2 that sits inside another ViewPager2 with the same swipe direction.
 * Swiping moves the inner pager (the days of the schedule) first; only when the inner pager
 * is at its first or last page does the swipe pass on to the outer pager (the main tabs).
 */
public class NestedScrollableHost extends FrameLayout {

    private final int touchSlop;
    private float initialX;
    private float initialY;

    public NestedScrollableHost(Context context) {
        this(context, null);
    }

    public NestedScrollableHost(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    private ViewPager2 parentViewPager() {
        ViewParent p = getParent();
        while (p != null && !(p instanceof ViewPager2)) {
            p = p.getParent();
        }
        return (ViewPager2) p;
    }

    private View child() {
        return getChildCount() > 0 ? getChildAt(0) : null;
    }

    private boolean canChildScroll(int orientation, float delta) {
        int direction = (int) -Math.signum(delta);
        View c = child();
        if (c == null) return false;
        if (orientation == ViewPager2.ORIENTATION_HORIZONTAL) {
            return c.canScrollHorizontally(direction);
        }
        return c.canScrollVertically(direction);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        handleInterceptTouchEvent(e);
        return super.onInterceptTouchEvent(e);
    }

    private void handleInterceptTouchEvent(MotionEvent e) {
        ViewPager2 parent = parentViewPager();
        if (parent == null) return;
        int orientation = parent.getOrientation();

        // Nothing to do when the inner pager cannot scroll in the outer pager's direction.
        if (!canChildScroll(orientation, -1f) && !canChildScroll(orientation, 1f)) return;

        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            initialX = e.getX();
            initialY = e.getY();
            getParent().requestDisallowInterceptTouchEvent(true);
        } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
            float dx = e.getX() - initialX;
            float dy = e.getY() - initialY;
            boolean isVpHorizontal = orientation == ViewPager2.ORIENTATION_HORIZONTAL;

            // Assume a slightly diagonal swipe is meant along the pager's own direction.
            float scaledDx = Math.abs(dx) * (isVpHorizontal ? 0.5f : 1f);
            float scaledDy = Math.abs(dy) * (isVpHorizontal ? 1f : 0.5f);

            if (scaledDx > touchSlop || scaledDy > touchSlop) {
                if (isVpHorizontal == (scaledDy > scaledDx)) {
                    // Gesture is perpendicular to the pager: the inner list scrolls, not the outer pager.
                    getParent().requestDisallowInterceptTouchEvent(false);
                } else if (canChildScroll(orientation, isVpHorizontal ? dx : dy)) {
                    // The inner pager still has pages in that direction: keep the gesture.
                    getParent().requestDisallowInterceptTouchEvent(true);
                } else {
                    // Inner pager is at its edge: let the outer pager (main tabs) take over.
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
            }
        }
    }
}
