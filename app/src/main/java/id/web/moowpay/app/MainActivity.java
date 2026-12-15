package id.web.moowpay.app;

import android.annotation.SuppressLint;
import android.app.DownloadManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends AppCompatActivity {

    private static final String APP_HOST = "moowpay.web.id";
    private static final String START_URL = "https://moowpay.web.id/dashboard?app=1";

    private WebView webView;
    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressBar;
    private ValueCallback<Uri[]> filePathCallback;
    private long lastBackPressMs = 0L;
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
        progressBar = findViewById(R.id.progressBar);

        applySystemBars(false);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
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

        swipeRefresh.setColorSchemeColors(Color.parseColor("#2563EB"));
        swipeRefresh.setOnRefreshListener(() -> webView.reload());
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

                // Tautan internal tetap di dalam WebView
                if (("https".equals(scheme) || "http".equals(scheme)) && APP_HOST.equals(host)) {
                    return false;
                }

                // Tautan eksternal (Telegram, WhatsApp, email, telepon, dll.) buka aplikasi native
                openExternal(uri);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                progressBar.setVisibility(View.VISIBLE);
                syncSwipeRefreshForUrl(url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                syncSwipeRefreshForUrl(url);
                CookieManager.getInstance().flush();
                // Sinkronkan warna status bar dengan tema aktif web
                view.evaluateJavascript(
                        "(function(){var r=document.documentElement,sync=function(){if(window.MoowPayAndroid){window.MoowPayAndroid.setTheme(r.getAttribute('data-theme')==='dark');}};sync();if(!window.__mpThemeObs){window.__mpThemeObs=new MutationObserver(sync);window.__mpThemeObs.observe(r,{attributes:true,attributeFilter:['data-theme']});}})();",
                        null
                );
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    swipeRefresh.setRefreshing(false);
                    progressBar.setVisibility(View.GONE);
                    String offlineHtml = "<!DOCTYPE html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'>"
                            + "<style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;font-family:sans-serif;background:#E9EEF5;color:#0F172A;padding:24px;text-align:center}"
                            + ".box{background:#fff;border:1.5px solid #CBD5E1;border-radius:16px;padding:24px;max-width:320px;width:100%}"
                            + "h2{margin:0 0 8px;font-size:18px}p{margin:0 0 18px;font-size:14px;color:#475569}"
                            + "button{background:#2563EB;color:#fff;border:none;border-radius:10px;padding:12px 20px;font-weight:700;font-size:14px;width:100%}</style></head>"
                            + "<body><div class='box'><h2>Koneksi Terputus</h2><p>Periksa internet Anda lalu coba muat ulang halaman MoowPay.</p>"
                            + "<button onclick=\"location.href='" + START_URL + "'\">Coba Lagi</button></div></body></html>";
                    view.loadDataWithBaseURL(null, offlineHtml, "text/html", "UTF-8", null);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setProgress(newProgress);
                if (newProgress >= 100) progressBar.setVisibility(View.GONE);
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
                if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                    req.setMimeType(mimeType);
                    req.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url));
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

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(START_URL);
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

    private void startInAppApkUpdate(String rawUrl) {
        if (apkDownloading) return;
        if (rawUrl == null || (!rawUrl.startsWith("https://") && !rawUrl.startsWith("http://"))) {
            emitUpdateProgress(0, "Tautan pembaruan tidak valid.", true);
            return;
        }
        apkDownloading = true;
        emitUpdateProgress(2, "Menghubungkan ke server...", false);

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String currentUrl = rawUrl;
                int redirects = 0;
                while (redirects < 5) {
                    conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.setInstanceFollowRedirects(false);
                    String cookie = CookieManager.getInstance().getCookie(currentUrl);
                    if (cookie != null && !cookie.isEmpty()) {
                        conn.setRequestProperty("Cookie", cookie);
                    }
                    conn.setRequestProperty("User-Agent", "MoowPayApp/" + BuildConfig.VERSION_NAME);
                    int code = conn.getResponseCode();
                    if (code == HttpURLConnection.HTTP_MOVED_PERM || code == HttpURLConnection.HTTP_MOVED_TEMP || code == 307 || code == 308) {
                        String loc = conn.getHeaderField("Location");
                        conn.disconnect();
                        if (loc == null || loc.isEmpty()) throw new Exception("Redirect kosong");
                        currentUrl = loc;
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

    public class AndroidBridge {
        @JavascriptInterface
        public void setTheme(boolean isDark) {
            runOnUiThread(() -> applySystemBars(isDark));
        }

        @JavascriptInterface
        public void downloadAndInstallApk(String url) {
            startInAppApkUpdate(url);
        }

        @JavascriptInterface
        public void openExternalUrl(String url) {
            if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                runOnUiThread(() -> openExternal(Uri.parse(url)));
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        webView.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }
}
