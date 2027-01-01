package id.web.moowpay.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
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
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Splash A: MOOWPAY Signature Lockup (Ritme Sedang ~1.30s)
 * 100% GPU-transform choreography (alpha, scaleX/Y, translationX/Y),
 * zero blur/Lottie overhead, real WebView progress sync, and automatic
 * view-tree removal on exit for zero idle RAM/CPU footprint.
 */
public class MoowpaySignatureSplashView extends FrameLayout {

    // Ritme Sedang (1.30s total choreography + calm dwell)
    private static final long MIN_HOLD_MS = 1120L;
    private static final long MAX_HOLD_MS = 3500L;
    private static final long EXIT_DURATION_MS = 280L;

    private static final Interpolator EASE_EXPO = new PathInterpolator(0.16f, 1f, 0.3f, 1f);
    private static final Interpolator EASE_SMOOTH = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean isDark = false;
    private boolean started = false;
    private boolean exiting = false;
    private boolean minHoldElapsed = false;
    private boolean pageReady = false;
    private float currentProgress = 0.08f;

    private View topAccentBar;
    private MoowSquircleMark markView;
    private View dividerView;
    private TextView wordmarkView;
    private TextView subtitleView;
    private LinearLayout footerWrap;
    private TextView trustLabel;
    private View progTrack;
    private View progFill;
    private ObjectAnimator progAnim;

    private final Runnable beat2Task = this::runBeat2;
    private final Runnable minHoldTask = () -> {
        minHoldElapsed = true;
        tryExitIfReady();
    };
    private final Runnable maxHoldTask = () -> {
        minHoldElapsed = true;
        pageReady = true;
        tryExitIfReady();
    };

    public MoowpaySignatureSplashView(Context context) {
        super(context);
        init(context);
    }

    public MoowpaySignatureSplashView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public MoowpaySignatureSplashView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private void init(Context ctx) {
        setClickable(true);
        setFocusable(true);
        setClipChildren(true);

        // 1. Top 3dp Royal Blue accent hairline (GPU scaleX from left)
        topAccentBar = new View(ctx);
        topAccentBar.setBackgroundColor(0xFF2563EB);
        topAccentBar.setPivotX(0f);
        topAccentBar.setScaleX(0f);
        LayoutParams topLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(dp(3f)));
        topLp.gravity = Gravity.TOP;
        addView(topAccentBar, topLp);

        // 2. Centered Horizontal Brand Lockup
        LinearLayout lockup = new LinearLayout(ctx);
        lockup.setOrientation(LinearLayout.HORIZONTAL);
        lockup.setGravity(Gravity.CENTER_VERTICAL);
        lockup.setClipChildren(false);
        LayoutParams lockLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lockLp.gravity = Gravity.CENTER;
        addView(lockup, lockLp);

        int markSize = Math.round(dp(52f));
        markView = new MoowSquircleMark(ctx);
        markView.setAlpha(0f);
        markView.setScaleX(0.82f);
        markView.setScaleY(0.82f);
        markView.setTranslationY(dp(8f));
        lockup.addView(markView, new LinearLayout.LayoutParams(markSize, markSize));

        dividerView = new View(ctx);
        dividerView.setAlpha(0f);
        dividerView.setScaleY(0f);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(Math.round(dp(1.5f)), Math.round(dp(34f)));
        divLp.leftMargin = Math.round(dp(13f));
        divLp.rightMargin = Math.round(dp(13f));
        lockup.addView(dividerView, divLp);

        // Clipped text container for clean horizontal mask reveal
        LinearLayout textClip = new LinearLayout(ctx);
        textClip.setOrientation(LinearLayout.VERTICAL);
        textClip.setClipChildren(true);
        textClip.setClipToPadding(true);
        textClip.setPadding(0, 0, Math.round(dp(4f)), 0);
        lockup.addView(textClip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        wordmarkView = new TextView(ctx);
        wordmarkView.setText("MOOWPAY");
        wordmarkView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        wordmarkView.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        wordmarkView.setLetterSpacing(0.04f);
        wordmarkView.setAlpha(0f);
        wordmarkView.setTranslationX(-dp(24f));
        textClip.addView(wordmarkView);

        subtitleView = new TextView(ctx);
        subtitleView.setText("PAYMENT GATEWAY");
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        subtitleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        subtitleView.setLetterSpacing(0.14f);
        subtitleView.setAlpha(0f);
        subtitleView.setTranslationX(-dp(18f));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Math.round(dp(3f));
        textClip.addView(subtitleView, subLp);

        // 3. Bottom Footer (Trust label + real WebView progress hairline)
        footerWrap = new LinearLayout(ctx);
        footerWrap.setOrientation(LinearLayout.VERTICAL);
        footerWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        footerWrap.setAlpha(0f);
        footerWrap.setTranslationY(dp(6f));
        LayoutParams footLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        footLp.bottomMargin = Math.round(dp(30f));
        addView(footerWrap, footLp);

        trustLabel = new TextView(ctx);
        trustLabel.setText("QRIS Instan \u00B7 moowpay.web.id");
        trustLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        trustLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        trustLabel.setLetterSpacing(0.01f);
        footerWrap.addView(trustLabel);

        FrameLayout trackHost = new FrameLayout(ctx);
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(Math.round(dp(116f)), Math.round(dp(2.5f)));
        trackLp.topMargin = Math.round(dp(10f));
        footerWrap.addView(trackHost, trackLp);

        progTrack = new View(ctx);
        trackHost.addView(progTrack, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        progFill = new View(ctx);
        progFill.setBackgroundColor(0xFF2563EB);
        progFill.setPivotX(0f);
        progFill.setScaleX(0f);
        trackHost.addView(progFill, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        applyThemeColors();
    }

    public void setDarkTheme(boolean dark) {
        if (this.isDark == dark && getBackground() != null) return;
        this.isDark = dark;
        applyThemeColors();
    }

    private void applyThemeColors() {
        setBackgroundColor(isDark ? 0xFF0B1120 : 0xFFF8FAFC);
        dividerView.setBackgroundColor(isDark ? 0xFF334155 : 0xFFCBD5E1);
        wordmarkView.setTextColor(isDark ? 0xFFF8FAFC : 0xFF0F172A);
        subtitleView.setTextColor(isDark ? 0xFF60A5FA : 0xFF2563EB);
        trustLabel.setTextColor(isDark ? 0xFF94A3B8 : 0xFF64748B);
        progTrack.setBackgroundColor(isDark ? 0x26FFFFFF : 0x3364748B);
    }

    public void startColdLaunch() {
        if (started || exiting) return;
        started = true;
        setVisibility(VISIBLE);
        setAlpha(1f);
        setTranslationY(0f);

        // Sync to first VSync frame so onCreate WebView init never causes Beat 1 stutter
        postOnAnimation(() -> {
            if (exiting) return;
            // Beat 1: Grounded Arrival
            topAccentBar.animate()
                    .scaleX(1f)
                    .setDuration(400L)
                    .setInterpolator(EASE_EXPO)
                    .start();

            markView.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(380L)
                    .setInterpolator(EASE_EXPO)
                    .start();

            handler.postDelayed(beat2Task, 240L);
            handler.postDelayed(minHoldTask, MIN_HOLD_MS);
            handler.postDelayed(maxHoldTask, MAX_HOLD_MS);
        });
    }

    private void runBeat2() {
        if (exiting) return;
        dividerView.animate()
                .alpha(1f)
                .scaleY(1f)
                .setDuration(300L)
                .setInterpolator(EASE_EXPO)
                .start();

        wordmarkView.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(390L)
                .setInterpolator(EASE_EXPO)
                .start();

        subtitleView.animate()
                .alpha(1f)
                .translationX(0f)
                .setStartDelay(70L)
                .setDuration(400L)
                .setInterpolator(EASE_EXPO)
                .start();

        footerWrap.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(90L)
                .setDuration(320L)
                .setInterpolator(EASE_SMOOTH)
                .start();

        animateProgressTo(Math.max(currentProgress, 0.35f), 420L);
    }

    public void setLoadProgress(int webProgress) {
        if (exiting || !started) return;
        float target = Math.max(0.12f, Math.min(1f, webProgress / 100f));
        if (target > currentProgress) {
            currentProgress = target;
            animateProgressTo(target, 220L);
        }
        if (webProgress >= 95) {
            markPageReady();
        }
    }

    private void animateProgressTo(float target, long durationMs) {
        if (progFill == null) return;
        if (progAnim != null) progAnim.cancel();
        progAnim = ObjectAnimator.ofFloat(progFill, View.SCALE_X, progFill.getScaleX(), target);
        progAnim.setDuration(durationMs);
        progAnim.setInterpolator(EASE_SMOOTH);
        progAnim.start();
    }

    public void markPageReady() {
        if (exiting) return;
        pageReady = true;
        currentProgress = 1f;
        animateProgressTo(1f, 180L);
        tryExitIfReady();
    }

    private void tryExitIfReady() {
        if (exiting || !started) return;
        if (!minHoldElapsed || !pageReady) return;
        exiting = true;
        handler.removeCallbacks(beat2Task);
        handler.removeCallbacks(minHoldTask);
        handler.removeCallbacks(maxHoldTask);

        setLayerType(LAYER_TYPE_HARDWARE, null);
        animate()
                .alpha(0f)
                .translationY(-dp(10f))
                .setDuration(EXIT_DURATION_MS)
                .setInterpolator(EASE_SMOOTH)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        detachCompletely();
                    }

                    @Override
                    public void onAnimationCancel(Animator animation) {
                        detachCompletely();
                    }
                })
                .start();
    }

    public void skipImmediately() {
        exiting = true;
        cleanup();
        detachCompletely();
    }

    private void detachCompletely() {
        setLayerType(LAYER_TYPE_NONE, null);
        setVisibility(GONE);
        if (getParent() instanceof ViewGroup) {
            ((ViewGroup) getParent()).removeView(this);
        }
    }

    public void cleanup() {
        handler.removeCallbacks(beat2Task);
        handler.removeCallbacks(minHoldTask);
        handler.removeCallbacks(maxHoldTask);
        if (progAnim != null) {
            progAnim.cancel();
            progAnim = null;
        }
        animate().cancel();
        if (topAccentBar != null) topAccentBar.animate().cancel();
        if (markView != null) markView.animate().cancel();
        if (dividerView != null) dividerView.animate().cancel();
        if (wordmarkView != null) wordmarkView.animate().cancel();
        if (subtitleView != null) subtitleView.animate().cancel();
        if (footerWrap != null) footerWrap.animate().cancel();
    }

    /** Crisp Royal Blue #2563EB squircle with geometric white M monogram */
    private static final class MoowSquircleMark extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path mPath = new Path();
        private float radiusPx;

        MoowSquircleMark(Context ctx) {
            super(ctx);
            bgPaint.setColor(0xFF2563EB);
            bgPaint.setStyle(Paint.Style.FILL);

            mPaint.setColor(Color.WHITE);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
            mPaint.setStrokeJoin(Paint.Join.ROUND);

            radiusPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 14f, ctx.getResources().getDisplayMetrics());
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            rect.set(0f, 0f, w, h);
            float scale = Math.min(w, h) / 52f;
            mPaint.setStrokeWidth(3.2f * scale);
            mPath.reset();
            // Centered proportional M stroke inside 52x52 box
            mPath.moveTo(w * 0.27f, h * 0.70f);
            mPath.lineTo(w * 0.27f, h * 0.31f);
            mPath.lineTo(w * 0.50f, h * 0.53f);
            mPath.lineTo(w * 0.73f, h * 0.31f);
            mPath.lineTo(w * 0.73f, h * 0.70f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawRoundRect(rect, radiusPx, radiusPx, bgPaint);
            canvas.drawPath(mPath, mPaint);
        }
    }
}
