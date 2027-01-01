package id.web.moowpay.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Locale;
import java.util.Map;

public class MoowPayMessagingService extends FirebaseMessagingService {

    public static final String CH_TX = "mp_tx";
    public static final String CH_WD = "mp_wd";
    public static final String CH_SESSION = "mp_session";
    public static final String CH_SECURITY = "mp_security";
    public static final String EXTRA_TARGET_URL = "mp_target_url";
    private static final String DEFAULT_TARGET_URL = "https://moowpay.web.id/dashboard?app=1";

    public static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        NotificationChannel tx = new NotificationChannel(CH_TX, "Pembayaran QRIS Masuk", NotificationManager.IMPORTANCE_HIGH);
        tx.setDescription("Notifikasi instan saat pembayaran QRIS lunas diterima.");
        tx.enableVibration(true);

        NotificationChannel wd = new NotificationChannel(CH_WD, "Status Withdraw", NotificationManager.IMPORTANCE_HIGH);
        wd.setDescription("Notifikasi saat pencairan saldo berhasil atau ditolak.");
        wd.enableVibration(true);

        NotificationChannel sess = new NotificationChannel(CH_SESSION, "Sesi GoPay & ShopeePay", NotificationManager.IMPORTANCE_HIGH);
        sess.setDescription("Peringatan saat sesi merchant terputus atau hampir kedaluwarsa.");
        sess.enableVibration(true);

        NotificationChannel sec = new NotificationChannel(CH_SECURITY, "Keamanan Akun", NotificationManager.IMPORTANCE_HIGH);
        sec.setDescription("Peringatan login baru dan permintaan reset PIN (tanpa OTP).");
        sec.enableVibration(true);

        nm.createNotificationChannel(tx);
        nm.createNotificationChannel(wd);
        nm.createNotificationChannel(sess);
        nm.createNotificationChannel(sec);
    }

    private static String sanitizeTargetUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return DEFAULT_TARGET_URL;
        try {
            Uri u = Uri.parse(rawUrl.trim());
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
            if (!"https".equals(scheme) || !"moowpay.web.id".equals(host)) {
                return DEFAULT_TARGET_URL;
            }
            if (path.startsWith("/admin")) {
                return DEFAULT_TARGET_URL;
            }
            return u.toString();
        } catch (Exception ignored) {
            return DEFAULT_TARGET_URL;
        }
    }

    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);
        getSharedPreferences("moowpay_fcm", MODE_PRIVATE)
                .edit()
                .putString("token", token)
                .apply();
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage msg) {
        super.onMessageReceived(msg);
        ensureChannels(this);

        Map<String, String> data = msg.getData();
        String title = null;
        String body = null;
        if (msg.getNotification() != null) {
            title = msg.getNotification().getTitle();
            body = msg.getNotification().getBody();
        }
        if ((title == null || title.isEmpty()) && data.containsKey("title")) title = data.get("title");
        if ((body == null || body.isEmpty()) && data.containsKey("body")) body = data.get("body");
        if (title == null || title.isEmpty()) title = "MOOWPAY";
        if (body == null) body = "";

        String channel = data.get("channel");
        if (!CH_TX.equals(channel) && !CH_WD.equals(channel) && !CH_SESSION.equals(channel) && !CH_SECURITY.equals(channel)) {
            channel = CH_TX;
        }
        String targetUrl = sanitizeTargetUrl(data.get("url"));

        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_TARGET_URL, targetUrl);
        int reqCode = (int) (System.currentTimeMillis() & 0x7fffffff);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(this, reqCode, intent, flags);

        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        NotificationCompat.Builder nb = new NotificationCompat.Builder(this, channel)
                .setSmallIcon(R.drawable.ic_stat_moowpay)
                .setColor(0xFF2563EB)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setSound(sound)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi);

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(reqCode, nb.build());
        }
    }
}
