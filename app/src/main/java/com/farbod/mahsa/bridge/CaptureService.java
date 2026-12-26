package com.farbod.mahsa.bridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import java.util.List;

public final class CaptureService extends Service {
    static final String ACTION_START = "com.farbod.mahsa.bridge.beta.START";
    static final String ACTION_STOP = "com.farbod.mahsa.bridge.beta.STOP";
    static final String ACTION_STATUS = "com.farbod.mahsa.bridge.beta.STATUS";
    static final String EXTRA_STATUS = "status";
    static final String EXTRA_COUNT = "count";
    private static final String CHANNEL_ID = "mahsa_capture";
    private LocalCaptureProxy proxy;
    private ConfigStore store;

    @Override public void onCreate() {
        super.onCreate();
        store = new ConfigStore(this);
        createChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopCapture();
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(21, notification());
        if (proxy != null) return START_STICKY;
        proxy = new LocalCaptureProxy(this, new LocalCaptureProxy.Listener() {
            @Override public void onConfigs(List<ConfigItem> items) {
                int count;
                try { count = store.upsert(items); }
                catch (Exception e) { broadcast("ذخیره‌سازی ناموفق بود", 0); return; }
                broadcast("تعداد " + items.size() + " کانفیگ دریافت شد؛ " + count + " مورد ذخیره شد", count);
                NotificationManager manager = getSystemService(NotificationManager.class);
                if (manager != null) manager.notify(21, notificationWithText("" + count + " کانفیگ ذخیره شد"));
            }
            @Override public void onProxyError(String kind) {
                String message;
                if ("accept".equals(kind)) message = "پراکسی متوقف شد";
                else if ("empty-configs".equals(kind)) message = "پاسخ آمد، اما کانفیگی در آن نبود";
                else if (kind.startsWith("decode-")) message = "پاسخ دریافت شد ولی رمزگشایی آن ناموفق بود";
                else message = "مشکل در اتصال به سرور (" + kind + ")";
                broadcast(message, 0);
            }
        });
        try {
            proxy.start();
            broadcast("در حال شنود روی 127.0.0.1:" + LocalCaptureProxy.PORT, 0);
        } catch (Exception e) {
            proxy = null;
            broadcast("شروع پراکسی ناموفق بود؛ احتمالاً پورت 10809 اشغال است", 0);
            stopForeground(true);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void stopCapture() {
        if (proxy != null) { proxy.stop(); proxy = null; }
        broadcast("ضبط متوقف شد", 0);
    }

    private void broadcast(String status, int count) {
        Intent event = new Intent(ACTION_STATUS);
        event.setPackage(getPackageName());
        event.putExtra(EXTRA_STATUS, status);
        event.putExtra(EXTRA_COUNT, count);
        sendBroadcast(event);
    }

    private Notification notification() { return notificationWithText("در انتظار Get Config از MahsaNG"); }

    private Notification notificationWithText(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("MahsaNG Bridge")
                .setContentText(text)
                .setContentIntent(pending)
                .setOngoing(true)
                .build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "ضبط کانفیگ MahsaNG", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override public void onDestroy() {
        stopCapture();
        if (store != null) store.close();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
