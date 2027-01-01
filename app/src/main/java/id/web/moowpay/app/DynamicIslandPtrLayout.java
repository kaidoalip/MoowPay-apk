package id.web.moowpay.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

/**
 * Pull-to-Refresh bergaya Dynamic Island Morph untuk MOOWPAY APK.
 * Kapsul #0F172A melebar elastis saat ditarik dengan 4-bar waveform biru (#60A5FA)
 * dan berubah hijau (#16A34A) "Diperbarui" saat sinkronisasi selesai.
 */
public class DynamicIslandPtrLayout extends FrameLayout {

    public interface OnRefreshListener {
        void onRefresh();
    }

    public interface OnChildScrollUpCallback {
        boolean canChildScrollUp(DynamicIslandPtrLayout parent, View child);
    }

    private static final int STATE_IDLE = 0;
    private static final int STATE_PULLING = 1;
    private static final int STATE_REFRESHING = 2;
    private static final int STATE_DONE = 3;

    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pillRect = new RectF();
    private final Path checkPath = new Path();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ValueAnimator waveAnim;
    private ValueAnimator settleAnim;

    private OnRefreshListener refreshListener;
    private OnChildScrollUpCallback scrollUpCallback;

    private int touchSlop;
    private float startX = 0f;
    private float startY = 0f;
    private boolean dragging = false;
    private boolean ptrEnabled = true;

    private int state = STATE_IDLE;
    private float pullOffsetPx = 0f;
    private float wavePhase = 0f;

    private float maxPullPx;
    private float triggerPullPx;
    private float refreshHoldPx;

    private final Runnable hideDoneRunnable = () -> {
        state = STATE_IDLE;
        animateOffsetTo(0f, 240L);
    };

    public DynamicIslandPtrLayout(Context context) {
        super(context);
        init(context);
    }

    public DynamicIslandPtrLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public DynamicIslandPtrLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        setWillNotDraw(false);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        maxPullPx = dp(82f);
        triggerPullPx = dp(56f);
        refreshHoldPx = dp(54f);

        pillPaint.setColor(Color.parseColor("#0F172A"));
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setColor(Color.parseColor("#334155"));
        borderPaint.setStrokeWidth(dp(1.2f));

        wavePaint.setColor(Color.parseColor("#60A5FA"));
        wavePaint.setStrokeCap(Paint.Cap.ROUND);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(dp(12f));
        textPaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.LEFT);

        checkPaint.setStyle(Paint.Style.STROKE);
        checkPaint.setColor(Color.WHITE);
        checkPaint.setStrokeWidth(dp(2.2f));
        checkPaint.setStrokeCap(Paint.Cap.ROUND);
        checkPaint.setStrokeJoin(Paint.Join.ROUND);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void setOnRefreshListener(OnRefreshListener listener) {
        this.refreshListener = listener;
    }

    public void setOnChildScrollUpCallback(OnChildScrollUpCallback callback) {
        this.scrollUpCallback = callback;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        this.ptrEnabled = enabled;
        if (!enabled) {
            dragging = false;
            if (state != STATE_IDLE) {
                forceReset();
            }
        }
    }

    public boolean isRefreshing() {
        return state == STATE_REFRESHING;
    }

    public void setRefreshing(boolean refreshing) {
        if (refreshing) {
            if (state == STATE_REFRESHING) return;
            handler.removeCallbacks(hideDoneRunnable);
            state = STATE_REFRESHING;
            startWaveAnim();
            animateOffsetTo(refreshHoldPx, 200L);
        } else {
            if (state == STATE_REFRESHING) {
                stopWaveAnim();
                state = STATE_DONE;
                invalidate();
                handler.removeCallbacks(hideDoneRunnable);
                handler.postDelayed(hideDoneRunnable, 620L);
            } else if (state != STATE_IDLE) {
                forceReset();
            }
        }
    }

    private void forceReset() {
        handler.removeCallbacks(hideDoneRunnable);
        stopWaveAnim();
        state = STATE_IDLE;
        animateOffsetTo(0f, 180L);
    }

    public void cleanup() {
        handler.removeCallbacks(hideDoneRunnable);
        stopWaveAnim();
        if (settleAnim != null) {
            settleAnim.cancel();
            settleAnim = null;
        }
    }

    private View getTargetChild() {
        return getChildCount() > 0 ? getChildAt(0) : null;
    }

    private boolean canChildScrollUp() {
        View child = getTargetChild();
        if (child == null) return false;
        if (scrollUpCallback != null) {
            return scrollUpCallback.canChildScrollUp(this, child);
        }
        return child.canScrollVertically(-1);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!ptrEnabled || state == STATE_REFRESHING || state == STATE_DONE || canChildScrollUp()) {
            return false;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startX = ev.getX();
                startY = ev.getY();
                dragging = false;
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = ev.getX() - startX;
                float dy = ev.getY() - startY;
                // Hanya ambil alih jika tarikan vertikal murni ke bawah (tidak bentrok dengan edge-swipe)
                if (dy > touchSlop && Math.abs(dy) > Math.abs(dx) * 1.35f && !canChildScrollUp()) {
                    dragging = true;
                    state = STATE_PULLING;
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
        if (!ptrEnabled || !dragging) {
            return super.onTouchEvent(ev);
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                float dy = Math.max(0f, ev.getY() - startY);
                // Rubber-band curve agar terasa elastis
                float damped = (float) (maxPullPx * (1.0 - Math.exp(-dy / (maxPullPx * 1.9))));
                setPullOffset(damped);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (pullOffsetPx >= triggerPullPx) {
                    state = STATE_REFRESHING;
                    startWaveAnim();
                    animateOffsetTo(refreshHoldPx, 200L);
                    if (refreshListener != null) {
                        refreshListener.onRefresh();
                    }
                } else {
                    state = STATE_IDLE;
                    animateOffsetTo(0f, 220L);
                }
                return true;
        }
        return super.onTouchEvent(ev);
    }

    private void setPullOffset(float px) {
        pullOffsetPx = Math.max(0f, px);
        View child = getTargetChild();
        if (child != null) {
            child.setTranslationY(pullOffsetPx);
        }
        invalidate();
    }

    private void animateOffsetTo(float targetPx, long durationMs) {
        if (settleAnim != null) {
            settleAnim.cancel();
        }
        settleAnim = ValueAnimator.ofFloat(pullOffsetPx, targetPx);
        settleAnim.setDuration(durationMs);
        settleAnim.setInterpolator(new DecelerateInterpolator(1.8f));
        settleAnim.addUpdateListener(a -> setPullOffset((float) a.getAnimatedValue()));
        settleAnim.start();
    }

    private void startWaveAnim() {
        stopWaveAnim();
        waveAnim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2.0));
        waveAnim.setDuration(720L);
        waveAnim.setRepeatCount(ValueAnimator.INFINITE);
        waveAnim.setInterpolator(new LinearInterpolator());
        waveAnim.addUpdateListener(a -> {
            wavePhase = (float) a.getAnimatedValue();
            invalidate();
        });
        waveAnim.start();
    }

    private void stopWaveAnim() {
        if (waveAnim != null) {
            waveAnim.cancel();
            waveAnim = null;
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (pullOffsetPx <= 1f && state == STATE_IDLE) return;

        float frac = Math.min(1f, pullOffsetPx / triggerPullPx);
        String label;
        if (state == STATE_DONE) {
            label = "Diperbarui";
        } else if (state == STATE_REFRESHING) {
            label = "Menyinkronkan...";
        } else if (pullOffsetPx >= triggerPullPx) {
            label = "Lepas untuk sinkron";
        } else {
            label = "Tarik untuk perbarui";
        }

        float textW = textPaint.measureText(label);
        float pillH = dp(34f);
        float iconAreaW = dp(24f);
        float padH = dp(14f);
        float targetW = padH * 2f + iconAreaW + dp(6f) + textW;
        float pillW = dp(38f) + (targetW - dp(38f)) * Math.min(1f, frac * 1.15f);

        float cx = getWidth() * 0.5f;
        float top = Math.max(dp(8f), (pullOffsetPx - pillH) * 0.5f);
        pillRect.set(cx - pillW * 0.5f, top, cx + pillW * 0.5f, top + pillH);

        float alphaF = Math.min(1f, frac * 1.4f);
        pillPaint.setColor(state == STATE_DONE ? Color.parseColor("#16A34A") : Color.parseColor("#0F172A"));
        pillPaint.setAlpha(Math.round(255f * alphaF));
        canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, pillPaint);

        if (state != STATE_DONE) {
            borderPaint.setAlpha(Math.round(220f * alphaF));
            canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, borderPaint);
        }

        // Draw left icon (4-bar waveform or checkmark)
        float iconLeft = pillRect.left + padH;
        float cy = pillRect.centerY();

        if (state == STATE_DONE) {
            checkPath.reset();
            checkPath.moveTo(iconLeft + dp(2f), cy);
            checkPath.lineTo(iconLeft + dp(7f), cy + dp(4.5f));
            checkPath.lineTo(iconLeft + dp(15f), cy - dp(4.5f));
            checkPaint.setAlpha(Math.round(255f * alphaF));
            canvas.drawPath(checkPath, checkPaint);
        } else {
            wavePaint.setAlpha(Math.round(255f * alphaF));
            wavePaint.setStrokeWidth(dp(2.6f));
            for (int i = 0; i < 4; i++) {
                float bx = iconLeft + dp(3f) + i * dp(5f);
                float hFactor;
                if (state == STATE_REFRESHING) {
                    hFactor = 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(wavePhase + i * 1.15f));
                } else {
                    hFactor = 0.35f + 0.65f * frac * ((i % 2 == 0) ? 1f : 0.7f);
                }
                float halfH = dp(7.5f) * hFactor;
                canvas.drawLine(bx, cy - halfH, bx, cy + halfH, wavePaint);
            }
        }

        // Draw label once pill expands past 45%
        if (frac > 0.45f) {
            float txtAlpha = Math.min(1f, (frac - 0.45f) / 0.45f);
            textPaint.setAlpha(Math.round(255f * txtAlpha));
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float textY = cy - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(label, iconLeft + iconAreaW + dp(4f), textY, textPaint);
        }
    }
}
