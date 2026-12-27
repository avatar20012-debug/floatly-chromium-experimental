package com.pally.floatinginst;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/**
 * Root view of a floating browser window.
 * Intercepts ACTION_DOWN / ACTION_OUTSIDE for Accessibility-free focus & keyboard management
 * and KEYCODE_BACK for fullscreen / WebView history / fold behavior.
 */
public final class FloatingRootView extends FrameLayout {

    public interface Callback {
        void onTouchInside();
        void onTouchOutside();
        void onTouchActivity(int action, float x, float y);
        boolean onBackPressed();
    }

    private Callback callback;

    public FloatingRootView(Context context) {
        super(context);
    }

    public FloatingRootView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public FloatingRootView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (callback != null && ev != null) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_OUTSIDE) {
                callback.onTouchOutside();
            } else {
                if (action == MotionEvent.ACTION_DOWN) callback.onTouchInside();
                callback.onTouchActivity(action, ev.getX(), ev.getY());
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (callback != null && event != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                if (callback.onBackPressed()) {
                    return true;
                }
            } else if (event.getAction() == KeyEvent.ACTION_DOWN) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
}
