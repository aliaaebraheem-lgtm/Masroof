package com.flousi.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.Toast;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private static final int SAVE = 1, PICK = 2;
    private WebView web;
    private String pending;
    private ValueCallback<Uri[]> picker;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(this, "Android");
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (picker != null) picker.onReceiveValue(null);
                picker = callback;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                startActivityForResult(i, PICK);
                return true;
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @JavascriptInterface
    public void save(String name, String data) {
        runOnUiThread(() -> {
            pending = data;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(name.endsWith(".csv") ? "text/csv" : "application/json")
                    .putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(i, SAVE);
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (request == PICK && picker != null) {
            picker.onReceiveValue(uri == null ? null : new Uri[]{uri});
            picker = null;
        } else if (request == SAVE && uri != null && pending != null) {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                out.write(pending.getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "تم الحفظ", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "الحفظ ما نجحش", Toast.LENGTH_LONG).show();
            }
        }
    }

    @JavascriptInterface
    public void remind(String json) {
        getSharedPreferences("reminders", MODE_PRIVATE).edit().putString("list", json).apply();
        schedule(getApplicationContext());
        if (Build.VERSION.SDK_INT >= 33 && !"[]".equals(json)
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3));
        }
    }

    static void schedule(Context c) {
        AlarmManager alarms = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        for (int i = 0; i < 100; i++) {
            alarms.cancel(PendingIntent.getBroadcast(c, i, new Intent(c, Alarm.class), flags));
        }
        SharedPreferences prefs = c.getSharedPreferences("reminders", Context.MODE_PRIVATE);
        try {
            JSONArray list = new JSONArray(prefs.getString("list", "[]"));
            for (int i = 0; i < list.length() && i < 100; i++) {
                JSONObject item = list.getJSONObject(i);
                if (item.getLong("t") <= System.currentTimeMillis()) continue;
                Intent intent = new Intent(c, Alarm.class)
                        .putExtra("id", i)
                        .putExtra("title", item.getString("title"))
                        .putExtra("text", item.getString("text"));
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.getLong("t"),
                        PendingIntent.getBroadcast(c, i, intent, flags));
            }
        } catch (Exception e) {
            android.util.Log.e("flousi", "schedule", e);
        }
    }

    public static class Alarm extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent intent) {
            if (!intent.hasExtra("title")) {
                schedule(c);
                return;
            }
            NotificationManager manager = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            manager.createNotificationChannel(new NotificationChannel("dues", "مواعيد الدفع", NotificationManager.IMPORTANCE_HIGH));
            PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(c, "dues")
                    .setSmallIcon(R.drawable.icon)
                    .setContentTitle(intent.getStringExtra("title"))
                    .setContentText(intent.getStringExtra("text"))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build();
            manager.notify(intent.getIntExtra("id", 0), n);
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(function(){var d=document.getElementById('dlg');if(d.open){d.close();return true}return false})()",
                closed -> { if (!"true".equals(closed)) finish(); });
    }
}
