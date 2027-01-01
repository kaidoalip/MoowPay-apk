package id.web.moowpay.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

/**
 * PTR Opsi 1: Precision Ring Seal
 * - Zero Header Shift: child WebView NEVER translates vertically (translationY = 0 always).
 * - Floating 38dp circular ring disc slides cleanly to y = 64dp (right below 56px MOOWPAY topbar).
 * - Royal Blue #2563EB arc follows drag distance (0 -> 300 deg) with centered mini M monogram.
 */
public class PrecisionRingPtrLayout extends FrameLayout {

    public interface OnRefreshListener {
        void onRefresh();
    }

    public interface OnChildScrollUpCallback {
        boolean canChildScrollUp(PrecisionRingPtrLayout parent, View child);
    }

    private static final float MAX_PULL_DP = 112f;
    private static final float TRIGGER_RATIO = 0.65f;
    private static final float HIDDEN_Y_DP = 6f;
    private static final float REST_Y_DP = 64f; // 56dp MOOWPAY topbar + 8dp breathing gap

    private final int touchSlop;
    private final RingSealView sealView;

    private OnRefreshListener refreshListener;
    private OnChildScrollUpCallback scrollUpCallback;

    private boolean ptrEnabled = true;
    private boolean refreshing = false;
    private boolean dragging = false;
    private boolean thresholdHapticFired = false;
    private float startX = 0f;
    private float startY = 0f;
    private float dragRatio = 0f;

    public PrecisionRingPtrLayout(Context context) {
        this(context, null);
    }

    public PrecisionRingPtrLayout(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public PrecisionRingPtrLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        sealView = new RingSealView(context);
        int sizePx = Math.round(dp(38f));
        LayoutParams lp = new LayoutParams(sizePx, sizePx);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        sealView.setElevation(dp(4f));
        sealView.setVisibility(GONE);
        sealView.setAlpha(0f);
        sealView.setScaleX(0.75f);
        sealView.setScaleY(0.75f);
        sealView.setTranslationY(dp(HIDDEN_Y_DP));
        addView(sealView, lp);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        // Keep floating ring seal above WebView at all times
        sealView.bringToFront();
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    public void setOnRefreshListener(OnRefreshListener listener) {
        this.refreshListener = listener;
    }

    public void setOnChildScrollUpCallback(OnChildScrollUpCallback callback) {
        this.scrollUpCallback = callback;
    }

    public void setDarkTheme(boolean isDark) {
        sealView.setDarkTheme(isDark);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        this.ptrEnabled = enabled;
        if (!enabled && !refreshing) {
            hideSealAnimated();
        }
    }

    public boolean isRefreshing() {
        return refreshing;
    }

    public void setRefreshing(boolean active) {
        if (this.refreshing == active) return;
        this.refreshing = active;
        if (active) {
            sealView.bringToFront();
            sealView.setVisibility(VISIBLE);
            sealView.animate().cancel();
            sealView.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(dp(REST_Y_DP))
                    .setDuration(180L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            sealView.startSpin();
        } else {
            sealView.stopSpin();
            hideSealAnimated();
        }
    }

    private View findContentChild() {
        for (int i = 0; i < getChildCount(); i++) {
            View c = getChildAt(i);
            if (c != sealView) return c;
        }
        return null;
    }

    private boolean canChildScrollUp() {
        View child = findContentChild();
        if (scrollUpCallback != null) {
            return scrollUpCallback.canChildScrollUp(this, child);
        }
        return child != null && child.canScrollVertically(-1);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!ptrEnabled || refreshing || canChildScrollUp()) {
            return false;
        }
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                startX = ev.getX();
                startY = ev.getY();
                dragging = false;
                thresholdHapticFired = false;
                dragRatio = 0f;
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = Math.abs(ev.getX() - startX);
                float dy = ev.getY() - startY;
                if (dy > touchSlop && dy > dx * 1.4f && !canChildScrollUp()) {
                    dragging = true;
                    sealView.bringToFront();
                    sealView.animate().cancel();
                    sealView.setVisibility(VISIBLE);
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!ptrEnabled || refreshing) {
            return super.onTouchEvent(ev);
        }
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                float rawDy = Math.max(0f, ev.getY() - startY);
                float maxPx = dp(MAX_PULL_DP);
                // Smooth rubber-band damping
                float damped = (float) (maxPx * (1.0 - Math.exp(-rawDy / (maxPx * 0.95))));
                dragRatio = Math.max(0f, Math.min(1f, damped / maxPx));
                applyDragVisual(dragRatio);
                if (dragRatio >= TRIGGER_RATIO && !thresholdHapticFired) {
                    thresholdHapticFired = true;
                    try {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    } catch (Exception ignored) { }
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                dragging = false;
                if (action == MotionEvent.ACTION_UP && dragRatio >= TRIGGER_RATIO) {
                    setRefreshing(true);
                    if (refreshListener != null) {
                        refreshListener.onRefresh();
                    }
                } else {
                    hideSealAnimated();
                }
                return true;
        }
        return super.onTouchEvent(ev);
    }

    private void applyDragVisual(float ratio) {
        float y = dp(HIDDEN_Y_DP) + ratio * dp(REST_Y_DP - HIDDEN_Y_DP);
        float scale = 0.75f + ratio * 0.25f;
        sealView.setAlpha(Math.min(1f, ratio * 1.45f));
        sealView.setScaleX(scale);
        sealView.setScaleY(scale);
        sealView.setTranslationY(y);
        sealView.setPullProgress(ratio);
    }

    private void hideSealAnimated() {
        sealView.animate().cancel();
        sealView.animate()
                .alpha(0f)
                .scaleX(0.75f)
                .scaleY(0.75f)
                .translationY(dp(HIDDEN_Y_DP))
                .setDuration(190L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (!refreshing && !dragging) {
                        sealView.setVisibility(GONE);
                        sealView.setPullProgress(0f);
                    }
                })
                .start();
    }

    public void cleanup() {
        sealView.stopSpin();
        sealView.animate().cancel();
    }

    /** Ultra-lightweight 38dp circular ring disc (< 0.2ms draw time per frame) */
    private static final class RingSealView extends View {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcRect = new RectF();
        private final Path mPath = new Path();

        private boolean isDark = false;
        private boolean spinning = false;
        private float pullProgress = 0f;
        private float spinAngle = 0f;
        private ValueAnimator spinAnim;

        RingSealView(Context ctx) {
            super(ctx);
            float d = ctx.getResources().getDisplayMetrics().density;

            fillPaint.setStyle(Paint.Style.FILL);

            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(1.5f * d);

            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(2.4f * d);

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setColor(0xFF2563EB);
            arcPaint.setStrokeWidth(2.6f * d);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);

            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setColor(0xFF2563EB);
            mPaint.setStrokeWidth(1.9f * d);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
            mPaint.setStrokeJoin(Paint.Join.ROUND);

            applyColors();
        }

        void setDarkTheme(boolean dark) {
            if (this.isDark == dark) return;
            this.isDark = dark;
            applyColors();
            invalidate();
        }

        private void applyColors() {
            fillPaint.setColor(isDark ? 0xFF1E293B : 0xFFFFFFFF);
            borderPaint.setColor(isDark ? 0xFF334155 : 0xFFE2E8F0);
            trackPaint.setColor(isDark ? 0x3394A3B8 : 0x3894A3B8);
        }

        void setPullProgress(float ratio) {
            this.pullProgress = Math.max(0f, Math.min(1f, ratio));
            invalidate();
        }

        void startSpin() {
            if (spinning) return;
            spinning = true;
            if (spinAnim != null) spinAnim.cancel();
            spinAnim = ValueAnimator.ofFloat(0f, 360f);
            spinAnim.setDuration(720L);
            spinAnim.setRepeatCount(ValueAnimator.INFINITE);
            spinAnim.setInterpolator(new LinearInterpolator());
            spinAnim.addUpdateListener(a -> {
                spinAngle = (float) a.getAnimatedValue();
                invalidate();
            });
            spinAnim.start();
        }

        void stopSpin() {
            spinning = false;
            if (spinAnim != null) {
                spinAnim.cancel();
                spinAnim = null;
            }
            spinAngle = 0f;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float pad = Math.min(w, h) * 0.14f;
            arcRect.set(pad, pad, w - pad, h - pad);

            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float halfW = w * 0.15f;
            float halfH = h * 0.14f;
            mPath.reset();
            mPath.moveTo(cx - halfW, cy + halfH);
            mPath.lineTo(cx - halfW, cy - halfH);
            mPath.lineTo(cx, cy + halfH * 0.15f);
            mPath.lineTo(cx + halfW, cy - halfH);
            mPath.lineTo(cx + halfW, cy + halfH);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float r = Math.min(cx, cy) - borderPaint.getStrokeWidth() * 0.6f;

            canvas.drawCircle(cx, cy, r, fillPaint);
            canvas.drawCircle(cx, cy, r, borderPaint);
            canvas.drawOval(arcRect, trackPaint);

            if (spinning) {
                canvas.drawArc(arcRect, -90f + spinAngle, 250f, false, arcPaint);
            } else if (pullProgress > 0.01f) {
                canvas.drawArc(arcRect, -90f, pullProgress * 300f, false, arcPaint);
            }

            canvas.drawPath(mPath, mPaint);
        }
    }
}
