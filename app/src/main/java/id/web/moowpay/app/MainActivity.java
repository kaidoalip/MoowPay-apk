package id.web.moowpay.app;

import android.annotation.SuppressLint;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.NoCredentialException;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import android.Manifest;
import android.content.pm.PackageManager;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final String APP_HOST = "moowpay.web.id";
    private static final String APP_ORIGIN = "https://moowpay.web.id";
    private static final String START_URL = "https://moowpay.web.id/dashboard?app=1";
    private static final String BIO_KEYSTORE = "AndroidKeyStore";
    private static final String BIO_KEY_ALIAS = "moowpay_bio_ec256_v1";

    private static final String PREF_UI = "moowpay_ui";
    private static final String KEY_WEB_DARK = "web_dark";
    private static final long MIN_APK_BYTES = 200_000L;

    private WebView webView;
    private PrecisionRingPtrLayout swipeRefresh;
    private MoowpaySignatureSplashView signatureSplash;
    private volatile boolean trustedOriginLoaded = false;
    private float edgeSwipeStartX = -1f;
    private float edgeSwipeStartY = -1f;
    private boolean edgeSwipeTracking = false;
    private ValueCallback<Uri[]> filePathCallback;
    private long lastBackPressMs = 0L;
    private static final long LOADING_TIMEOUT_MS = 8000L;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable loadingTimeoutGuard = this::resetLoadingIndicators;
    private volatile boolean apkDownloading = false;
    private File pendingApkFile = null;

    private final ActivityResultLauncher<Intent> fileChooserLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (filePathCallback == null) return;
                Uri[] uris = WebChromeClient.FileChooserParams.parseResult(result.getResultCode(), result.getData());
                filePathCallback.onReceiveValue(uris);
                filePathCallback = null;
            });

    private final ActivityResultLauncher<Intent> unknownSourcesLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (pendingApkFile != null && pendingApkFile.exists()) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls()) {
                        launchApkInstaller(pendingApkFile);
                    } else {
                        Toast.makeText(this, "Izin instalasi belum diaktifkan", Toast.LENGTH_SHORT).show();
                    }
                }
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webView);
        swipeRefresh = findViewById(R.id.swipeRefresh);
        signatureSplash = findViewById(R.id.signatureSplash);

        boolean initialDark = resolveInitialDarkTheme();
        applySystemBars(initialDark);
        if (signatureSplash != null) signatureSplash.setDarkTheme(initialDark);
        if (swipeRefresh != null) swipeRefresh.setDarkTheme(initialDark);

        cleanupStaleApkUpdates();
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            s.setSafeBrowsingEnabled(true);
        }
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setSupportMultipleWindows(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " MoowPayApp/" + BuildConfig.VERSION_NAME);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new AndroidBridge(), "MoowPayAndroid");

        swipeRefresh.setOnRefreshListener(() -> {
            scheduleLoadingTimeout();
            webView.reload();
        });
        swipeRefresh.setOnChildScrollUpCallback((parent, child) -> webView.getScrollY() > 0);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
                String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
                String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase();

                // Admin tetap khusus via browser eksternal (keamanan akun admin)
                if (APP_HOST.equals(host) && path.startsWith("/admin")) {
                    openExternal(uri);
                    return true;
                }

                // Tautan file APK langsung buka eksternal jika tidak lewat In-App Updater
                if (APP_HOST.equals(host) && (path.startsWith("/download/") || path.endsWith(".apk"))) {
                    openExternal(uri);
                    return true;
                }

                // Tautan internal wajib HTTPS tetap di dalam WebView
                if ("https".equals(scheme) && APP_HOST.equals(host)) {
                    return false;
                }

                // Tautan eksternal (Telegram, WhatsApp, email, telepon, dll.) buka aplikasi native
                openExternal(uri);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                trustedOriginLoaded = isTrustedUserPageUrl(url);
                scheduleLoadingTimeout();
                syncSwipeRefreshForUrl(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                trustedOriginLoaded = isTrustedUserPageUrl(url);
                resetLoadingIndicators();
                if (signatureSplash != null) signatureSplash.markPageReady();
                syncSwipeRefreshForUrl(url);
                CookieManager.getInstance().flush();
                if (trustedOriginLoaded) {
                    // Sinkronkan warna status bar, PTR, & preferensi Mode Gelap dengan tema aktif web
                    view.evaluateJavascript(
                            "(function(){var r=document.documentElement,sync=function(){if(window.MoowPayAndroid){window.MoowPayAndroid.setTheme(r.getAttribute('data-theme')==='dark');}};sync();if(!window.__mpThemeObs){window.__mpThemeObs=new MutationObserver(sync);window.__mpThemeObs.observe(r,{attributes:true,attributeFilter:['data-theme']});}})();",
                            null
                    );
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                trustedOriginLoaded = false;
                resetLoadingIndicators();
                if (signatureSplash != null) signatureSplash.markPageReady();
                handler.cancel();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    trustedOriginLoaded = false;
                    resetLoadingIndicators();
                    if (signatureSplash != null) signatureSplash.markPageReady();
                    String offlineHtml = "<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
                            + "<style>:root{--bg:#EEF2F7;--card:#FFFFFF;--bd:#E2E8F0;--tx:#0F172A;--sub:#475569}"
                            + "@media(prefers-color-scheme:dark){:root{--bg:#0B1120;--card:#0F172A;--bd:#334155;--tx:#F8FAFC;--sub:#94A3B8}}"
                            + "body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;font-family:sans-serif;background:var(--bg);color:var(--tx);padding:24px;text-align:center}"
                            + ".box{background:var(--card);border:1.5px solid var(--bd);border-radius:16px;padding:24px;max-width:320px;width:100%}"
                            + "h2{margin:0 0 8px;font-size:18px}p{margin:0 0 18px;font-size:14px;color:var(--sub);line-height:1.5}"
                            + "button{background:#2563EB;color:#fff;border:none;border-radius:10px;padding:12px 20px;font-weight:700;font-size:14px;width:100%}</style></head>"
                            + "<body><div class='box'><h2>Koneksi Terputus</h2><p>Periksa koneksi internet Anda lalu muat ulang halaman MOOWPAY.</p>"
                            + "<button onclick=\"location.href='" + START_URL + "'\">Coba Lagi</button></div></body></html>";
                    view.loadDataWithBaseURL(null, offlineHtml, "text/html", "UTF-8", null);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (signatureSplash != null) signatureSplash.setLoadProgress(newProgress);
                if (newProgress >= 100) resetLoadingIndicators();
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = cb;
                try {
                    fileChooserLauncher.launch(params.createIntent());
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) -> {
            try {
                if (url != null && (url.toLowerCase().contains(".apk") || "application/vnd.android.package-archive".equalsIgnoreCase(mimeType))) {
                    openExternal(Uri.parse(url));
                    return;
                }
                if (url != null && url.startsWith("https://")) {
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                    req.setMimeType(mimeType);
                    if (isMoowPayFirstPartyHost(url)) {
                        String ck = CookieManager.getInstance().getCookie(url);
                        if (ck != null && !ck.isEmpty()) {
                            req.addRequestHeader("Cookie", ck);
                        }
                    }
                    req.addRequestHeader("User-Agent", userAgent);
                    String filename = URLUtil.guessFileName(url, contentDisposition, mimeType);
                    req.setTitle(filename);
                    req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                    req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
                    DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                    if (dm != null) {
                        dm.enqueue(req);
                        Toast.makeText(this, "Mengunduh " + filename + "...", Toast.LENGTH_SHORT).show();
                    }
                } else if (url != null) {
                    openExternal(Uri.parse(url));
                }
            } catch (Exception e) {
                Toast.makeText(this, "Gagal mengunduh file", Toast.LENGTH_SHORT).show();
            }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                webView.evaluateJavascript(
                        "(function(){return (typeof window.__mpCloseOpenModal==='function' && window.__mpCloseOpenModal()) ? '1' : '0';})();",
                        val -> {
                            if (val != null && val.contains("1")) {
                                return;
                            }
                            if (webView.canGoBack()) {
                                webView.goBack();
                            } else {
                                long now = System.currentTimeMillis();
                                if (now - lastBackPressMs < 2000L) {
                                    finish();
                                } else {
                                    lastBackPressMs = now;
                                    Toast.makeText(MainActivity.this, "Tekan sekali lagi untuk keluar", Toast.LENGTH_SHORT).show();
                                }
                            }
                        }
                );
            }
        });

        MoowPayMessagingService.ensureChannels(this);
        initFcmAndPermission();

        String deepUrl = extractSafeTargetUrl(getIntent());
        if (deepUrl != null) {
            if (signatureSplash != null) signatureSplash.startColdLaunch();
            webView.loadUrl(deepUrl);
        } else if (savedInstanceState != null) {
            if (signatureSplash != null) signatureSplash.skipImmediately();
            webView.restoreState(savedInstanceState);
        } else {
            if (signatureSplash != null) signatureSplash.startColdLaunch();
            webView.loadUrl(START_URL);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String deepUrl = extractSafeTargetUrl(intent);
        if (deepUrl != null && webView != null) {
            webView.loadUrl(deepUrl);
        }
    }

    private String extractSafeTargetUrl(Intent intent) {
        if (intent == null) return null;
        Uri dataUri = intent.getData();
        if (dataUri != null
                && "moowpay".equalsIgnoreCase(dataUri.getScheme())
                && "oauth".equalsIgnoreCase(dataUri.getHost())) {
            String claim = dataUri.getQueryParameter("t");
            if (claim != null && claim.matches("^[A-Za-z0-9_-]{16,128}$")) {
                return APP_ORIGIN + "/api/auth/google/claim?t=" + Uri.encode(claim);
            }
        }
        String u = intent.getStringExtra(MoowPayMessagingService.EXTRA_TARGET_URL);
        if (u == null || u.isEmpty()) {
            Bundle ex = intent.getExtras();
            if (ex != null) u = ex.getString("url");
        }
        if (isTrustedUserPageUrl(u)) {
            return u.trim();
        }
        return null;
    }

    private void initFcmAndPermission() {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 4401);
                }
            }
        } catch (Exception ignored) { }
        fetchFcmToken();
    }

    private void fetchFcmToken() {
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this);
            }
            FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
                if (!task.isSuccessful() || task.getResult() == null || task.getResult().isEmpty()) {
                    String errMsg = (task.getException() != null && task.getException().getMessage() != null)
                            ? task.getException().getMessage()
                            : "empty_token";
                    getSharedPreferences("moowpay_fcm", MODE_PRIVATE)
                            .edit()
                            .putString("err", errMsg)
                            .apply();
                    return;
                }
                String token = task.getResult();
                getSharedPreferences("moowpay_fcm", MODE_PRIVATE)
                        .edit()
                        .putString("token", token)
                        .remove("err")
                        .apply();
                runOnUiThread(() -> {
                    if (webView != null) {
                        webView.evaluateJavascript(
                                "window.__mpSyncFcm && window.__mpSyncFcm(" + JSONObject.quote(token) + ");",
                                null
                        );
                    }
                });
            });
        } catch (Exception e) {
            getSharedPreferences("moowpay_fcm", MODE_PRIVATE)
                    .edit()
                    .putString("err", e.getMessage() != null ? e.getMessage() : "init_exception")
                    .apply();
        }
    }

    // Nonaktifkan pull-to-refresh di halaman chat agar scroll pesan lama ke atas tidak memicu reload
    private void syncSwipeRefreshForUrl(String url) {
        boolean disable = false;
        if (url != null) {
            try {
                String path = Uri.parse(url).getPath();
                if (path != null) {
                    String p = path.toLowerCase();
                    if (p.equals("/chat") || p.startsWith("/chat.") || p.startsWith("/chat/")
                            || p.equals("/dm") || p.startsWith("/dm.") || p.startsWith("/dm/")) {
                        disable = true;
                    }
                }
            } catch (Exception ignored) {}
        }
        if (disable) {
            swipeRefresh.setRefreshing(false);
        }
        swipeRefresh.setEnabled(!disable);
    }

    private void emitUpdateProgress(int pct, String msg, boolean isError) {
        final String safeMsg = JSONObject.quote(msg == null ? "" : msg);
        runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(
                        "(function(){if(typeof window.__mpUpdateProgress==='function'){window.__mpUpdateProgress("
                                + pct + "," + safeMsg + "," + (isError ? "true" : "false") + ");}})();",
                        null
                );
            }
        });
    }

    private boolean isTrustedApkUpdateUrl(String rawUrl) {
        if (rawUrl == null) return false;
        try {
            Uri u = Uri.parse(rawUrl.trim());
            if (!"https".equalsIgnoreCase(u.getScheme())) return false;
            String host = u.getHost();
            if (host == null || host.isEmpty()) return false;
            String h = host.toLowerCase(java.util.Locale.ROOT);
            if ("moowpay.web.id".equals(h) || "api.moowpay.web.id".equals(h)) return true;
            if ("github.com".equals(h)) {
                String path = u.getPath() != null ? u.getPath() : "";
                return path.startsWith("/kaidoalip/MoowPay-apk/");
            }
            return "objects.githubusercontent.com".equals(h)
                    || "release-assets.githubusercontent.com".equals(h);
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isMoowPayFirstPartyHost(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return false;
        try {
            Uri u = Uri.parse(rawUrl.trim());
            String host = u.getHost();
            return "https".equalsIgnoreCase(u.getScheme())
                    && host != null
                    && APP_HOST.equalsIgnoreCase(host);
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isTrustedUserPageUrl(String rawUrl) {
        if (!isMoowPayFirstPartyHost(rawUrl)) return false;
        try {
            Uri u = Uri.parse(rawUrl.trim());
            String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
            return !path.startsWith("/admin");
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean resolveInitialDarkTheme() {
        try {
            SharedPreferences sp = getSharedPreferences(PREF_UI, MODE_PRIVATE);
            if (sp.contains(KEY_WEB_DARK)) {
                return sp.getBoolean(KEY_WEB_DARK, false);
            }
        } catch (Exception ignored) { }
        int nightFlags = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return nightFlags == Configuration.UI_MODE_NIGHT_YES;
    }

    private void cleanupStaleApkUpdates() {
        if (apkDownloading) return;
        try {
            File dir = new File(getCacheDir(), "updates");
            if (dir.exists() && dir.isDirectory()) {
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (f != null && f.isFile()) {
                            //noinspection ResultOfMethodCallIgnored
                            f.delete();
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    private static boolean isValidApkFile(File file) {
        if (file == null || !file.exists() || file.length() < MIN_APK_BYTES) return false;
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] header = new byte[4];
            if (fis.read(header) != 4) return false;
            return header[0] == 0x50 && header[1] == 0x4B && header[2] == 0x03 && header[3] == 0x04;
        } catch (Exception ignored) {
            return false;
        }
    }

    private void startInAppApkUpdate(String rawUrl) {
        if (apkDownloading) return;
        if (!isTrustedApkUpdateUrl(rawUrl)) {
            emitUpdateProgress(0, "Tautan pembaruan tidak diizinkan.", true);
            return;
        }
        apkDownloading = true;
        emitUpdateProgress(2, "Menghubungkan ke server...", false);

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String currentUrl = rawUrl.trim();
                int redirects = 0;
                while (redirects < 5) {
                    if (!isTrustedApkUpdateUrl(currentUrl)) {
                        throw new Exception("Host tujuan pembaruan tidak diizinkan");
                    }
                    conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.setInstanceFollowRedirects(false);
                    if (isMoowPayFirstPartyHost(currentUrl)) {
                        String cookie = CookieManager.getInstance().getCookie(currentUrl);
                        if (cookie != null && !cookie.isEmpty()) {
                            conn.setRequestProperty("Cookie", cookie);
                        }
                    }
                    conn.setRequestProperty("User-Agent", "MoowPayApp/" + BuildConfig.VERSION_NAME);
                    int code = conn.getResponseCode();
                    if (code == HttpURLConnection.HTTP_MOVED_PERM || code == HttpURLConnection.HTTP_MOVED_TEMP || code == 307 || code == 308) {
                        String loc = conn.getHeaderField("Location");
                        conn.disconnect();
                        if (loc == null || loc.isEmpty()) throw new Exception("Redirect kosong");
                        currentUrl = new URL(new URL(currentUrl), loc).toString();
                        redirects++;
                        continue;
                    }
                    if (code != HttpURLConnection.HTTP_OK) {
                        throw new Exception("HTTP " + code);
                    }
                    break;
                }

                long total = conn.getContentLengthLong();
                File dir = new File(getCacheDir(), "updates");
                if (!dir.exists()) dir.mkdirs();
                File tmp = new File(dir, "moowpay-update.apk.tmp");
                File out = new File(dir, "moowpay-update.apk");

                try (InputStream in = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[16384];
                    long done = 0;
                    int read;
                    int lastPct = 2;
                    long lastEmit = System.currentTimeMillis();
                    while ((read = in.read(buf)) != -1) {
                        fos.write(buf, 0, read);
                        done += read;
                        long now = System.currentTimeMillis();
                        int pct = total > 0 ? (int) Math.min(99, (done * 100L) / total) : Math.min(95, lastPct + 3);
                        if (pct >= lastPct + 2 || now - lastEmit >= 120) {
                            lastPct = pct;
                            lastEmit = now;
                            emitUpdateProgress(pct, "Mengunduh pembaruan...", false);
                        }
                    }
                }
                if (!isValidApkFile(tmp)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    throw new Exception("File pembaruan tidak valid atau korup");
                }
                if (out.exists()) out.delete();
                if (!tmp.renameTo(out)) throw new Exception("Gagal menyimpan file APK");

                pendingApkFile = out;
                emitUpdateProgress(100, "Unduhan selesai, membuka installer...", false);
                runOnUiThread(() -> requestInstallOrLaunch(out));
            } catch (Exception e) {
                emitUpdateProgress(0, "Gagal mengunduh (" + e.getMessage() + ")", true);
            } finally {
                if (conn != null) conn.disconnect();
                apkDownloading = false;
            }
        }).start();
    }

    private void requestInstallOrLaunch(File apkFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "Aktifkan izin 'Instal aplikasi tidak dikenal' untuk MOOWPAY", Toast.LENGTH_LONG).show();
            Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
            unknownSourcesLauncher.launch(perm);
            return;
        }
        launchApkInstaller(apkFile);
    }

    private void launchApkInstaller(File apkFile) {
        try {
            Uri contentUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(contentUri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Gagal membuka installer Android", Toast.LENGTH_SHORT).show();
        }
    }

    private void openExternal(Uri uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Aplikasi tujuan tidak ditemukan", Toast.LENGTH_SHORT).show();
        }
    }

    private void applySystemBars(boolean isDark) {
        int color = isDark ? Color.parseColor("#151E32") : Color.parseColor("#FFFFFF");
        Window w = getWindow();
        w.setStatusBarColor(color);
        w.setNavigationBarColor(color);
        WindowInsetsControllerCompat ctrl = WindowCompat.getInsetsController(w, w.getDecorView());
        if (ctrl != null) {
            ctrl.setAppearanceLightStatusBars(!isDark);
            ctrl.setAppearanceLightNavigationBars(!isDark);
        }
    }

    private static String toBase64Url(byte[] data) {
        return Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    private static String deriveBioCredentialId(byte[] spkiBytes) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(spkiBytes);
        return toBase64Url(Arrays.copyOf(hash, 24));
    }

    private boolean checkBiometricStrongAvailable() {
        try {
            BiometricManager bm = BiometricManager.from(this);
            return bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Exception e) {
            return false;
        }
    }

    private void emitBioResult(String reqId, JSONObject payload) {
        final String safeId = JSONObject.quote(reqId == null ? "" : reqId);
        final String safeJson = JSONObject.quote(payload == null ? "{}" : payload.toString());
        runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(
                        "(function(){if(typeof window.__mpBioResult==='function'){window.__mpBioResult("
                                + safeId + "," + safeJson + ");}})();",
                        null
                );
            }
        });
    }

    private void emitBioError(String reqId, String message) {
        try {
            JSONObject err = new JSONObject();
            err.put("ok", false);
            err.put("error", message == null || message.isEmpty() ? "Verifikasi sidik jari gagal." : message);
            emitBioResult(reqId, err);
        } catch (Exception ignored) {}
    }

    private KeyPair generateHardwareBioKeyPair() throws Exception {
        KeyStore ks = KeyStore.getInstance(BIO_KEYSTORE);
        ks.load(null);
        if (ks.containsAlias(BIO_KEY_ALIAS)) {
            ks.deleteEntry(BIO_KEY_ALIAS);
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, BIO_KEYSTORE);
        KeyGenParameterSpec.Builder spec = new KeyGenParameterSpec.Builder(
                BIO_KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN
        )
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setUserAuthenticationRequired(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG);
        } else {
            spec.setUserAuthenticationValidityDurationSeconds(-1);
        }
        kpg.initialize(spec.build());
        return kpg.generateKeyPair();
    }

    private void startNativeBioRegister(String reqId, String challenge, String origin) {
        if (challenge == null || challenge.trim().isEmpty()) {
            emitBioError(reqId, "Challenge pendaftaran sidik jari kosong.");
            return;
        }
        final String safeOrigin = (origin == null || origin.trim().isEmpty()) ? APP_ORIGIN : origin.trim();
        if (!APP_ORIGIN.equals(safeOrigin)) {
            emitBioError(reqId, "Origin tidak diizinkan.");
            return;
        }
        if (!checkBiometricStrongAvailable()) {
            emitBioError(reqId, "Sensor sidik jari belum aktif atau tidak tersedia di perangkat ini.");
            return;
        }
        runOnUiThread(() -> {
            BiometricPrompt prompt = new BiometricPrompt(
                    MainActivity.this,
                    ContextCompat.getMainExecutor(MainActivity.this),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                            try {
                                KeyPair kp = generateHardwareBioKeyPair();
                                byte[] spki = kp.getPublic().getEncoded();
                                String credId = deriveBioCredentialId(spki);

                                JSONObject clientData = new JSONObject();
                                clientData.put("type", "webauthn.create");
                                clientData.put("challenge", challenge.trim());
                                clientData.put("origin", safeOrigin);
                                byte[] clientBytes = clientData.toString().getBytes(StandardCharsets.UTF_8);

                                String deviceLabel = (Build.MANUFACTURER + " " + Build.MODEL).trim();
                                if (deviceLabel.isEmpty()) deviceLabel = "Android";
                                if (deviceLabel.length() > 48) deviceLabel = deviceLabel.substring(0, 48);

                                JSONObject out = new JSONObject();
                                out.put("ok", true);
                                out.put("credential_id", credId);
                                out.put("spki_b64", toBase64Url(spki));
                                out.put("clientDataJSON", toBase64Url(clientBytes));
                                out.put("label", deviceLabel + " (APK)");
                                emitBioResult(reqId, out);
                            } catch (Exception e) {
                                emitBioError(reqId, "Gagal membuat kunci sidik jari perangkat.");
                            }
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                            emitBioError(reqId, errString.toString());
                        }
                    }
            );
            BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Aktifkan Sidik Jari MOOWPAY")
                    .setSubtitle("Sentuh sensor sidik jari untuk mendaftarkan perangkat ini")
                    .setNegativeButtonText("Batal")
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .build();
            prompt.authenticate(info);
        });
    }

    private void startNativeBioAuth(String reqId, String challenge, String origin) {
        if (challenge == null || challenge.trim().isEmpty()) {
            emitBioError(reqId, "Challenge verifikasi sidik jari kosong.");
            return;
        }
        final String safeOrigin = (origin == null || origin.trim().isEmpty()) ? APP_ORIGIN : origin.trim();
        if (!APP_ORIGIN.equals(safeOrigin)) {
            emitBioError(reqId, "Origin tidak diizinkan.");
            return;
        }
        if (!checkBiometricStrongAvailable()) {
            emitBioError(reqId, "Sensor sidik jari tidak tersedia di perangkat ini.");
            return;
        }
        runOnUiThread(() -> {
            try {
                KeyStore ks = KeyStore.getInstance(BIO_KEYSTORE);
                ks.load(null);
                if (!ks.containsAlias(BIO_KEY_ALIAS)) {
                    emitBioError(reqId, "Sidik jari belum terdaftar di APK ini. Aktifkan di halaman Keamanan.");
                    return;
                }
                PrivateKey privKey = (PrivateKey) ks.getKey(BIO_KEY_ALIAS, null);
                Certificate cert = ks.getCertificate(BIO_KEY_ALIAS);
                if (privKey == null || cert == null || cert.getPublicKey() == null) {
                    emitBioError(reqId, "Kunci sidik jari tidak ditemukan. Aktifkan ulang di halaman Keamanan.");
                    return;
                }
                final byte[] spki = cert.getPublicKey().getEncoded();
                final String credId = deriveBioCredentialId(spki);

                Signature sig = Signature.getInstance("SHA256withECDSA");
                try {
                    sig.initSign(privKey);
                } catch (KeyPermanentlyInvalidatedException inv) {
                    try { ks.deleteEntry(BIO_KEY_ALIAS); } catch (Exception ignored) {}
                    emitBioError(reqId, "Sidik jari perangkat berubah. Nonaktifkan lalu aktifkan ulang di halaman Keamanan.");
                    return;
                }

                BiometricPrompt prompt = new BiometricPrompt(
                        MainActivity.this,
                        ContextCompat.getMainExecutor(MainActivity.this),
                        new BiometricPrompt.AuthenticationCallback() {
                            @Override
                            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                                try {
                                    BiometricPrompt.CryptoObject co = result.getCryptoObject();
                                    Signature unlockedSig = co != null ? co.getSignature() : null;
                                    if (unlockedSig == null) {
                                        emitBioError(reqId, "Verifikasi kriptografi sidik jari tidak tersedia.");
                                        return;
                                    }
                                    JSONObject clientData = new JSONObject();
                                    clientData.put("type", "webauthn.get");
                                    clientData.put("challenge", challenge.trim());
                                    clientData.put("origin", safeOrigin);
                                    byte[] clientBytes = clientData.toString().getBytes(StandardCharsets.UTF_8);

                                    byte[] rpHash = MessageDigest.getInstance("SHA-256")
                                            .digest(APP_HOST.getBytes(StandardCharsets.UTF_8));
                                    byte[] authData = new byte[37];
                                    System.arraycopy(rpHash, 0, authData, 0, 32);
                                    authData[32] = 0x05; // UP (0x01) | UV (0x04)

                                    byte[] clientHash = MessageDigest.getInstance("SHA-256").digest(clientBytes);
                                    unlockedSig.update(authData);
                                    unlockedSig.update(clientHash);
                                    byte[] sigBytes = unlockedSig.sign();

                                    JSONObject out = new JSONObject();
                                    out.put("ok", true);
                                    out.put("credential_id", credId);
                                    out.put("authenticatorData", toBase64Url(authData));
                                    out.put("clientDataJSON", toBase64Url(clientBytes));
                                    out.put("signature", toBase64Url(sigBytes));
                                    emitBioResult(reqId, out);
                                } catch (Exception e) {
                                    emitBioError(reqId, "Gagal menandatangani verifikasi sidik jari.");
                                }
                            }

                            @Override
                            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                                emitBioError(reqId, errString.toString());
                            }
                        }
                );
                BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                        .setTitle("Konfirmasi Sidik Jari")
                        .setSubtitle("Verifikasi identitas Anda untuk melanjutkan transaksi MOOWPAY")
                        .setNegativeButtonText("Gunakan PIN")
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                        .build();
                prompt.authenticate(info, new BiometricPrompt.CryptoObject(sig));
            } catch (Exception e) {
                emitBioError(reqId, "Gagal memulai verifikasi sidik jari.");
            }
        });
    }

    private void emitGoogleNativeResult(String reqId, JSONObject payload) {
        final String safeId = JSONObject.quote(reqId == null ? "" : reqId);
        final String safeJson = JSONObject.quote(payload == null ? "{}" : payload.toString());
        runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(
                        "(function(){if(typeof window.__mpGoogleNativeResult==='function'){window.__mpGoogleNativeResult("
                                + safeId + "," + safeJson + ");}})();",
                        null
                );
            }
        });
    }

    private void emitGoogleNativeError(String reqId, String message, boolean cancelled) {
        try {
            JSONObject err = new JSONObject();
            err.put("ok", false);
            err.put("cancelled", cancelled);
            err.put("error", message == null || message.isEmpty() ? "Gagal masuk dengan Google." : message);
            emitGoogleNativeResult(reqId, err);
        } catch (Exception ignored) {}
    }

    private void startNativeGoogleSignIn(String reqId, String webClientId) {
        final String safeClientId = webClientId == null ? "" : webClientId.trim();
        if (safeClientId.isEmpty() || !safeClientId.endsWith(".apps.googleusercontent.com")) {
            emitGoogleNativeError(reqId, "Client ID Google tidak valid.", false);
            return;
        }
        runOnUiThread(() -> {
            try {
                GetGoogleIdOption googleIdOption = new GetGoogleIdOption.Builder()
                        .setFilterByAuthorizedAccounts(false)
                        .setServerClientId(safeClientId)
                        .setAutoSelectEnabled(false)
                        .build();

                GetCredentialRequest request = new GetCredentialRequest.Builder()
                        .addCredentialOption(googleIdOption)
                        .build();

                CredentialManager cm = CredentialManager.create(MainActivity.this);
                cm.getCredentialAsync(
                        MainActivity.this,
                        request,
                        new CancellationSignal(),
                        ContextCompat.getMainExecutor(MainActivity.this),
                        new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                            @Override
                            public void onResult(GetCredentialResponse result) {
                                try {
                                    Credential cred = result.getCredential();
                                    if (cred instanceof CustomCredential
                                            && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(cred.getType())) {
                                        GoogleIdTokenCredential gCred = GoogleIdTokenCredential.createFrom(cred.getData());
                                        String idToken = gCred.getIdToken();
                                        if (idToken == null || idToken.isEmpty()) {
                                            emitGoogleNativeError(reqId, "Token akun Google kosong.", false);
                                            return;
                                        }
                                        JSONObject out = new JSONObject();
                                        out.put("ok", true);
                                        out.put("id_token", idToken);
                                        emitGoogleNativeResult(reqId, out);
                                    } else {
                                        emitGoogleNativeError(reqId, "Format kredensial Google tidak dikenali.", false);
                                    }
                                } catch (Exception e) {
                                    emitGoogleNativeError(reqId, "Gagal membaca data akun Google.", false);
                                }
                            }

                            @Override
                            public void onError(@NonNull GetCredentialException e) {
                                if (e instanceof GetCredentialCancellationException) {
                                    emitGoogleNativeError(reqId, "Login Google dibatalkan.", true);
                                } else if (e instanceof NoCredentialException) {
                                    emitGoogleNativeError(reqId, "Tidak ada akun Google aktif di perangkat ini. Pastikan akun Gmail sudah masuk di pengaturan HP.", false);
                                } else {
                                    String msg = e.getMessage();
                                    emitGoogleNativeError(reqId, (msg != null && !msg.trim().isEmpty()) ? msg : "Gagal membuka pemilih akun Google.", false);
                                }
                            }
                        }
                );
            } catch (Exception e) {
                emitGoogleNativeError(reqId, "Layanan Google Play tidak tersedia di perangkat ini.", false);
            }
        });
    }

    public class AndroidBridge {
        @JavascriptInterface
        public void setTheme(boolean isDark) {
            if (!trustedOriginLoaded) return;
            try {
                getSharedPreferences(PREF_UI, MODE_PRIVATE)
                        .edit()
                        .putBoolean(KEY_WEB_DARK, isDark)
                        .apply();
            } catch (Exception ignored) { }
            runOnUiThread(() -> {
                applySystemBars(isDark);
                if (signatureSplash != null) signatureSplash.setDarkTheme(isDark);
                if (swipeRefresh != null) swipeRefresh.setDarkTheme(isDark);
            });
        }

        @JavascriptInterface
        public void downloadAndInstallApk(String url) {
            if (!trustedOriginLoaded) return;
            startInAppApkUpdate(url);
        }

        @JavascriptInterface
        public void openExternalUrl(String url) {
            if (!trustedOriginLoaded) return;
            if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                runOnUiThread(() -> openExternal(Uri.parse(url)));
            }
        }

        @JavascriptInterface
        public boolean isBiometricAvailable() {
            if (!trustedOriginLoaded) return false;
            return checkBiometricStrongAvailable();
        }

        @JavascriptInterface
        public void registerBiometric(String reqId, String challenge, String origin) {
            if (!trustedOriginLoaded) {
                emitBioError(reqId, "Origin halaman tidak diizinkan.");
                return;
            }
            startNativeBioRegister(reqId, challenge, origin);
        }

        @JavascriptInterface
        public void authenticateBiometric(String reqId, String challenge, String origin) {
            if (!trustedOriginLoaded) {
                emitBioError(reqId, "Origin halaman tidak diizinkan.");
                return;
            }
            startNativeBioAuth(reqId, challenge, origin);
        }

        @JavascriptInterface
        public void haptic(String style) {
            if (!trustedOriginLoaded) return;
            runOnUiThread(() -> {
                if (webView == null) return;
                int code = "medium".equals(style)
                        ? HapticFeedbackConstants.VIRTUAL_KEY
                        : HapticFeedbackConstants.CLOCK_TICK;
                try {
                    webView.performHapticFeedback(code);
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public String getFcmToken() {
            if (!trustedOriginLoaded) return "";
            try {
                return getSharedPreferences("moowpay_fcm", MODE_PRIVATE).getString("token", "");
            } catch (Exception ignored) {
                return "";
            }
        }

        @JavascriptInterface
        public void refreshFcmToken() {
            if (!trustedOriginLoaded) return;
            runOnUiThread(() -> fetchFcmToken());
        }

        @JavascriptInterface
        public String getFcmError() {
            if (!trustedOriginLoaded) return "";
            try {
                return getSharedPreferences("moowpay_fcm", MODE_PRIVATE).getString("err", "");
            } catch (Exception ignored) {
                return "";
            }
        }

        @JavascriptInterface
        public void requestNotificationPermission() {
            if (!trustedOriginLoaded) return;
            runOnUiThread(() -> {
                try {
                    if (Build.VERSION.SDK_INT >= 33) {
                        if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.POST_NOTIFICATIONS)
                                != PackageManager.PERMISSION_GRANTED) {
                            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 4401);
                        }
                    }
                } catch (Exception ignored) { }
            });
        }

        @JavascriptInterface
        public boolean isNativeGoogleSignInAvailable() {
            return trustedOriginLoaded;
        }

        @JavascriptInterface
        public void signInWithGoogle(String reqId, String webClientId) {
            if (!trustedOriginLoaded) {
                emitGoogleNativeError(reqId, "Origin halaman tidak diizinkan.", false);
                return;
            }
            startNativeGoogleSignIn(reqId, webClientId);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev != null && webView != null && webView.canGoBack()) {
            float density = getResources().getDisplayMetrics().density;
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                edgeSwipeStartX = ev.getRawX();
                edgeSwipeStartY = ev.getRawY();
                edgeSwipeTracking = edgeSwipeStartX <= (28f * density);
            } else if (action == MotionEvent.ACTION_MOVE && edgeSwipeTracking) {
                float dx = ev.getRawX() - edgeSwipeStartX;
                float dy = Math.abs(ev.getRawY() - edgeSwipeStartY);
                if (dy > (32f * density) && dy > dx) {
                    edgeSwipeTracking = false;
                }
            } else if (action == MotionEvent.ACTION_UP && edgeSwipeTracking) {
                float dx = ev.getRawX() - edgeSwipeStartX;
                float dy = Math.abs(ev.getRawY() - edgeSwipeStartY);
                edgeSwipeTracking = false;
                if (dx >= (72f * density) && dx > dy * 1.6f) {
                    try {
                        webView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    } catch (Exception ignored) { }
                    getOnBackPressedDispatcher().onBackPressed();
                    return true;
                }
            } else if (action == MotionEvent.ACTION_CANCEL) {
                edgeSwipeTracking = false;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        webView.saveState(outState);
    }

    private void scheduleLoadingTimeout() {
        uiHandler.removeCallbacks(loadingTimeoutGuard);
        uiHandler.postDelayed(loadingTimeoutGuard, LOADING_TIMEOUT_MS);
    }

    private void resetLoadingIndicators() {
        uiHandler.removeCallbacks(loadingTimeoutGuard);
        if (swipeRefresh != null && swipeRefresh.isRefreshing()) {
            swipeRefresh.setRefreshing(false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
        resetLoadingIndicators();
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(loadingTimeoutGuard);
        if (signatureSplash != null) signatureSplash.cleanup();
        if (swipeRefresh != null) swipeRefresh.cleanup();
        if (webView != null) {
            try {
                webView.stopLoading();
                webView.removeJavascriptInterface("MoowPayAndroid");
                if (webView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) webView.getParent()).removeView(webView);
                }
                webView.destroy();
            } catch (Exception ignored) { }
            webView = null;
        }
        super.onDestroy();
    }
}
