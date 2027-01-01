package id.web.moowpay.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * Unified App Launch + Splash Screen (Paket 1: Royal Vault Flow).
 * Kartu 3D Royal Blue muncul di tengah, menggambar monogram M MOOWPAY via PathMeasure,
 * lalu meluncur mengunci ke posisi Hero Card Dashboard begitu WebView siap.
 */
public class RoyalVaultSplashView extends View {

    private static final long INTRO_DURATION_MS = 520L;
    private static final long DOCK_DURATION_MS = 380L;
    private static final long HARD_TIMEOUT_MS = 2500L;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF cardRect = new RectF();
    private final RectF shadowRect = new RectF();
    private final Path fullMPath = new Path();
    private final Path drawMPath = new Path();
    private final PathMeasure pathMeasure = new PathMeasure();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ValueAnimator introAnim;
    private ValueAnimator dockAnim;

    private float introProgress = 0f;
    private float dockProgress = 0f;
    private float overallAlpha = 1f;

    private boolean started = false;
    private boolean introFinished = false;
    private boolean pageReady = false;
    private boolean docking = false;
    private boolean dismissed = false;
    private boolean isDarkTheme = false;

    private final Runnable hardTimeoutRunnable = () -> {
        pageReady = true;
        introFinished = true;
        tryStartDock();
    };

    public RoyalVaultSplashView(Context context) {
        super(context);
        init(context);
    }

    public RoyalVaultSplashView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public RoyalVaultSplashView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        int nightMask = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        isDarkTheme = (nightMask == Configuration.UI_MODE_NIGHT_YES);
        bgPaint.setColor(isDarkTheme ? Color.parseColor("#0B1120") : Color.parseColor("#F1F5F9"));

        shadowPaint.setColor(Color.argb(46, 37, 99, 235));

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setColor(Color.WHITE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(Color.WHITE);

        titlePaint.setColor(Color.WHITE);
        titlePaint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titlePaint.setTextAlign(Paint.Align.LEFT);

        subPaint.setColor(Color.argb(220, 219, 234, 254));
        subPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        subPaint.setTextAlign(Paint.Align.LEFT);

        setClickable(true);
        setFocusable(true);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void skipImmediately() {
        dismissed = true;
        handler.removeCallbacks(hardTimeoutRunnable);
        cancelAnimators();
        setVisibility(GONE);
    }

    public void startColdLaunch() {
        if (started || dismissed) return;
        started = true;
        setVisibility(VISIBLE);

        boolean animatorsOn = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            animatorsOn = ValueAnimator.areAnimatorsEnabled();
        }
        if (!animatorsOn) {
            introProgress = 1f;
            introFinished = true;
            invalidate();
            handler.postDelayed(hardTimeoutRunnable, 450L);
            return;
        }

        handler.postDelayed(hardTimeoutRunnable, HARD_TIMEOUT_MS);

        introAnim = ValueAnimator.ofFloat(0f, 1f);
        introAnim.setDuration(INTRO_DURATION_MS);
        introAnim.setInterpolator(new OvershootInterpolator(0.95f));
        introAnim.addUpdateListener(a -> {
            introProgress = (float) a.getAnimatedValue();
            invalidate();
        });
        introAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                introFinished = true;
                tryStartDock();
            }
        });
        introAnim.start();
    }

    public void markPageReady() {
        if (dismissed) return;
        pageReady = true;
        tryStartDock();
    }

    private void tryStartDock() {
        if (dismissed || docking || !introFinished || !pageReady) return;
        docking = true;
        handler.removeCallbacks(hardTimeoutRunnable);

        dockAnim = ValueAnimator.ofFloat(0f, 1f);
        dockAnim.setDuration(DOCK_DURATION_MS);
        dockAnim.setInterpolator(new DecelerateInterpolator(2.0f));
        dockAnim.addUpdateListener(a -> {
            dockProgress = (float) a.getAnimatedValue();
            if (dockProgress > 0.55f) {
                float fadeT = (dockProgress - 0.55f) / 0.45f;
                overallAlpha = Math.max(0f, 1f - fadeT);
            }
            invalidate();
        });
        dockAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                dismissed = true;
                setVisibility(GONE);
            }
        });
        dockAnim.start();
    }

    public void cleanup() {
        handler.removeCallbacks(hardTimeoutRunnable);
        cancelAnimators();
    }

    private void cancelAnimators() {
        if (introAnim != null) {
            introAnim.cancel();
            introAnim = null;
        }
        if (dockAnim != null) {
            dockAnim.cancel();
            dockAnim = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        // Background fades out smoothly as card docks into Hero Card
        int bgAlpha = Math.round(255f * Math.max(0f, 1f - (dockProgress * 1.25f)));
        bgPaint.setAlpha(bgAlpha);
        canvas.drawRect(0, 0, w, h, bgPaint);

        // Card geometry: center floating 3D card -> docks to top Hero Card position
        float startW = Math.min(w - dp(64f), dp(256f));
        float startH = dp(142f);
        float endW = w - dp(32f);
        float endH = dp(104f);

        float curW = startW + (endW - startW) * dockProgress;
        float curH = startH + (endH - startH) * dockProgress;

        float startCx = w * 0.5f;
        float startCy = h * 0.47f + (1f - Math.min(1f, introProgress)) * dp(38f);
        float endCy = dp(76f) + endH * 0.5f;

        float curCy = startCy + (endCy - startCy) * dockProgress;
        float scale = 0.78f + 0.22f * Math.min(1.06f, introProgress);
        if (dockProgress > 0f) {
            scale = 1f;
        }

        float drawW = curW * scale;
        float drawH = curH * scale;
        float left = startCx - drawW * 0.5f;
        float top = curCy - drawH * 0.5f;
        cardRect.set(left, top, left + drawW, top + drawH);

        float radius = dp(20f - 4f * dockProgress);

        // Soft elevation shadow beneath floating card
        float shadowOffset = dp(14f * (1f - dockProgress));
        shadowRect.set(
                cardRect.left + dp(8f),
                cardRect.top + shadowOffset,
                cardRect.right - dp(8f),
                cardRect.bottom + shadowOffset
        );
        shadowPaint.setAlpha(Math.round(52f * overallAlpha * (1f - dockProgress * 0.6f)));
        canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint);

        // Royal Blue MOOWPAY card gradient
        cardPaint.setShader(new LinearGradient(
                cardRect.left, cardRect.top,
                cardRect.right, cardRect.bottom,
                Color.parseColor("#2563EB"),
                Color.parseColor("#1D4ED8"),
                Shader.TileMode.CLAMP
        ));
        cardPaint.setAlpha(Math.round(255f * overallAlpha));
        canvas.drawRoundRect(cardRect, radius, radius, cardPaint);

        // Draw MOOWPAY Monogram M via PathMeasure inside top-right of card
        float iconSize = dp(42f - 8f * dockProgress);
        float iconRight = cardRect.right - dp(18f);
        float iconLeft = iconRight - iconSize;
        float iconTop = cardRect.top + dp(16f);
        float s = iconSize / 108f;

        fullMPath.reset();
        fullMPath.moveTo(iconLeft + 34.5f * s, iconTop + 67.5f * s);
        fullMPath.lineTo(iconLeft + 34.5f * s, iconTop + 37.5f * s);
        fullMPath.lineTo(iconLeft + 54.0f * s, iconTop + 55.5f * s);
        fullMPath.lineTo(iconLeft + 73.5f * s, iconTop + 37.5f * s);
        fullMPath.lineTo(iconLeft + 73.5f * s, iconTop + 67.5f * s);

        pathMeasure.setPath(fullMPath, false);
        float drawFrac = Math.min(1f, Math.max(0f, introProgress * 1.15f));
        drawMPath.reset();
        pathMeasure.getSegment(0f, pathMeasure.getLength() * drawFrac, drawMPath, true);

        strokePaint.setStrokeWidth(Math.max(dp(2.5f), 8.6f * s));
        strokePaint.setAlpha(Math.round(255f * overallAlpha));
        canvas.drawPath(drawMPath, strokePaint);

        if (drawFrac > 0.72f) {
            float dotFrac = Math.min(1f, (drawFrac - 0.72f) / 0.28f);
            dotPaint.setAlpha(Math.round(255f * dotFrac * overallAlpha));
            canvas.drawCircle(iconLeft + 54f * s, iconTop + 72.5f * s, 4.6f * s * dotFrac, dotPaint);
        }

        // Brand Wordmark on left side of Royal Blue Card
        float textAlpha = Math.min(1f, Math.max(0f, (introProgress - 0.15f) / 0.65f)) * overallAlpha;
        subPaint.setTextSize(dp(11f));
        subPaint.setAlpha(Math.round(220f * textAlpha));
        canvas.drawText("MOOWPAY GATEWAY", cardRect.left + dp(18f), cardRect.top + dp(30f), subPaint);

        titlePaint.setTextSize(dp(20f - 2f * dockProgress));
        titlePaint.setAlpha(Math.round(255f * textAlpha));
        canvas.drawText("MOOWPAY", cardRect.left + dp(18f), cardRect.bottom - dp(20f), titlePaint);
    }
}
