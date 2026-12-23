import os

mp = "android/app/src/main/AndroidManifest.xml"
with open(mp, "r") as f:
    m = f.read()
perms = '    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />\n    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />\n    <uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" />\n    <uses-permission android:name="android.permission.USE_BIOMETRIC" />\n    <uses-permission android:name="android.permission.RECORD_AUDIO" />\n    <uses-permission android:name="android.permission.CAMERA" />\n    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />\n    <uses-permission android:name="android.permission.INTERNET" />\n    <application'
m = m.replace("<application", perms).replace("</application>", '    <service android:name=".AppLockService" android:exported="false" />\n    </application>')
with open(mp, "w") as f:
    f.write(m)

pd = "android/app/src/main/java/com/hilal/applock"
os.makedirs(pd, exist_ok=True)

srv = '''package com.hilal.applock;
import android.app.Service;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

public class AppLockService extends Service {
    private Handler h = new Handler();
    public static String lastUnlocked = "";
    private Runnable r = new Runnable() { public void run() { chk(); h.postDelayed(this, 500); } };
    @Override public int onStartCommand(Intent i, int f, int s) { h.post(r); return START_STICKY; }
    private void chk() {
        UsageStatsManager u = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        long t = System.currentTimeMillis();
        List<UsageStats> l = u.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, t - 10000, t);
        if (l != null && !l.isEmpty()) {
            SortedMap<Long, UsageStats> sm = new TreeMap<>();
            for (UsageStats s : l) sm.put(s.getLastTimeUsed(), s);
            if (!sm.isEmpty()) {
                String c = sm.get(sm.lastKey()).getPackageName();
                if (c.equals(getPackageName())) return;
                SharedPreferences p = getSharedPreferences("HilalLockPrefs", MODE_PRIVATE);
                if ((p.getBoolean("force_all", false) || p.getString("locked_apps", "").contains(c)) && !c.equals(lastUnlocked)) {
                    Intent i = new Intent(this, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    i.putExtra("LOCKED_PKG", c);
                    startActivity(i);
                } else if (!c.equals(lastUnlocked)) lastUnlocked = "";
            }
        }
    }
    @Override public IBinder onBind(Intent i) { return null; }
}'''

act = '''package com.hilal.applock;
import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import com.getcapacitor.BridgeActivity;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.util.List;

public class MainActivity extends BridgeActivity {
    private String target = "";
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        WebView w = getBridge().getWebView();
        w.getSettings().setJavaScriptEnabled(true);
        w.addJavascriptInterface(new Bridge(), "HilalNative");
        startService(new Intent(this, AppLockService.class));
        handle(getIntent());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handle(i); }
    private void handle(Intent i) {
        if (i != null && i.hasExtra("LOCKED_PKG")) {
            target = i.getStringExtra("LOCKED_PKG");
            getBridge().getWebView().post(() -> getBridge().getWebView().evaluateJavascript("triggerLockScreen('" + target + "')", null));
        }
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 777 && res == RESULT_OK) {
            getBridge().getWebView().post(() -> getBridge().getWebView().evaluateJavascript("onUnlockSuccess()", null));
        }
    }
    public class Bridge {
        @JavascriptInterface public void openOverlaySettings() { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); }
        @JavascriptInterface public void openUsageSettings() { startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)); }
        @JavascriptInterface public String checkPermissions() {
            boolean ov = Settings.canDrawOverlays(MainActivity.this);
            int m = ((AppOpsManager) getSystemService(Context.APP_OPS_SERVICE)).checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), getPackageName());
            return "{\\"overlay\\":" + ov + ",\\"usage\\":" + (m == AppOpsManager.MODE_ALLOWED) + "}";
        }
        @JavascriptInterface public String getInstalledApps() {
            JSONArray a = new JSONArray(); PackageManager pm = getPackageManager();
            List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
            for (ApplicationInfo app : apps) {
                if (pm.getLaunchIntentForPackage(app.packageName) != null && !app.packageName.equals(getPackageName())) {
                    try {
                        JSONObject o = new JSONObject(); o.put("name", pm.getApplicationLabel(app).toString()); o.put("pkg", app.packageName);
                        Drawable ic = pm.getApplicationIcon(app); Bitmap bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
                        Canvas c = new Canvas(bmp); ic.setBounds(0, 0, 64, 64); ic.draw(c);
                        ByteArrayOutputStream out = new ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 80, out);
                        o.put("icon", "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP));
                        a.put(o);
                    } catch (Exception ignored) {}
                }
            }
            return a.toString();
        }
        @JavascriptInterface public void saveLockedApps(String csv, boolean f) { getSharedPreferences("HilalLockPrefs", MODE_PRIVATE).edit().putString("locked_apps", csv).putBoolean("force_all", f).apply(); }
        @JavascriptInterface public void authenticateBiometric() {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            Intent i = km.createConfirmDeviceCredentialIntent("حماية الهلال الذكية", "استخدم بصمة الإصبع أو الوجه لفتح القفل");
            if (i != null) startActivityForResult(i, 777);
        }
        @JavascriptInterface public void unlockSuccessClose() { AppLockService.lastUnlocked = target; moveTaskToBack(true); }
    }
}'''

with open(f"{pd}/AppLockService.java", "w") as f:
    f.write(srv)
with open(f"{pd}/MainActivity.java", "w") as f:
    f.write(act)
print("OK")
