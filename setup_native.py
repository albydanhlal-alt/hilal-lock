import os

mp = "android/app/src/main/AndroidManifest.xml"
m = open(mp).read()
perms = '<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/><uses-permission android:name="android.permission.PACKAGE_USAGE_STATS"/><uses-permission android:name="android.permission.QUERY_ALL_PACKAGES"/><uses-permission android:name="android.permission.USE_BIOMETRIC"/><uses-permission android:name="android.permission.RECORD_AUDIO"/><uses-permission android:name="android.permission.FOREGROUND_SERVICE"/><uses-permission android:name="android.permission.INTERNET"/><application'
open(mp, "w").write(m.replace("<application", perms).replace("</application>", '<service android:name=".AppLockService" android:exported="false"/></application>'))

pd = "android/app/src/main/java/com/hilal/applock"
os.makedirs(pd, exist_ok=True)

srv = '''package com.hilal.applock;
import android.app.*; import android.app.usage.*; import android.content.*; import android.os.*; import java.util.*;
public class AppLockService extends Service {
    private Handler h = new Handler(); public static String lastUnlocked = "";
    private Runnable r = new Runnable() { public void run() { chk(); h.postDelayed(this, 500); } };
    @Override public int onStartCommand(Intent i, int f, int s) { h.post(r); return START_STICKY; }
    private void chk() {
        UsageStatsManager u = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE); long t = System.currentTimeMillis();
        List<UsageStats> l = u.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, t - 10000, t);
        if (l != null && !l.isEmpty()) {
            SortedMap<Long, UsageStats> sm = new TreeMap<>();
            for (UsageStats s : l) sm.put(s.getLastTimeUsed(), s);
            if (!sm.isEmpty()) {
                String c = sm.get(sm.lastKey()).getPackageName(); if (c.equals(getPackageName())) return;
                SharedPreferences p = getSharedPreferences("HilalLockPrefs", MODE_PRIVATE);
                if ((p.getBoolean("force_all", false) || p.getString("locked_apps", "").contains(c)) && !c.equals(lastUnlocked)) {
                    Intent i = new Intent(this, MainActivity.class); i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP); i.putExtra("LOCKED_PKG", c); startActivity(i);
                } else if (!c.equals(lastUnlocked)) lastUnlocked = "";
            }
        }
    }
    @Override public IBinder onBind(Intent i) { return null; }
}'''

act = '''package com.hilal.applock;
import android.app.*; import android.content.*; import android.content.pm.*; import android.graphics.*; import android.net.Uri;
import android.os.Bundle; import android.provider.Settings; import android.speech.RecognizerIntent; import android.view.*; import android.widget.*;
import org.json.JSONObject; import java.io.*; import java.net.URL; import java.util.*;
public class MainActivity extends Activity {
    private String target = "", adminUrl = "https://google.com";
    private LinearLayout mainLayout, lockLayout; private TextView adminBanner; private ImageView secretImg; private SharedPreferences prefs;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); prefs = getSharedPreferences("HilalLockPrefs", MODE_PRIVATE); startService(new Intent(this, AppLockService.class));
        FrameLayout root = new FrameLayout(this); root.setBackgroundColor(Color.parseColor("#050b14"));
        ScrollView scroll = new ScrollView(this); mainLayout = new LinearLayout(this); mainLayout.setOrientation(LinearLayout.VERTICAL); mainLayout.setPadding(35, 50, 35, 80);
        TextView title = new TextView(this); title.setText("🛡️ درع الهلال للحماية الذكية\\n01001000 01101001 01101100 01100001 01101100");
        title.setTextColor(Color.parseColor("#38bdf8")); title.setTextSize(17); title.setGravity(Gravity.CENTER); title.setPadding(0, 0, 0, 25); mainLayout.addView(title);
        adminBanner = new TextView(this); adminBanner.setText("أهلاً بك في تطبيق الهلال (اضغط للفتح)"); adminBanner.setTextColor(Color.parseColor("#fde68a"));
        adminBanner.setBackgroundColor(Color.parseColor("#1e293b")); adminBanner.setPadding(25, 25, 25, 25);
        adminBanner.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(adminUrl)))); mainLayout.addView(adminBanner);
        Button btnOv = btn("1. تفعيل الظهور فوق التطبيقات (من الإعدادات)", "#0284c7");
        btnOv.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))); mainLayout.addView(btnOv);
        Button btnUs = btn("2. تفعيل الوصول للاستخدام (من الإعدادات)", "#0284c7");
        btnUs.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))); mainLayout.addView(btnUs);
        EditText pinE = new EditText(this); pinE.setHint("اكتب الرمز السري (4 أرقام - الافتراضي 1234)"); pinE.setTextColor(Color.WHITE); pinE.setHintTextColor(Color.GRAY); mainLayout.addView(pinE);
        EditText vocE = new EditText(this); vocE.setHint("اكتب الكلمة الصوتية (مثال: افتح)"); vocE.setTextColor(Color.WHITE); vocE.setHintTextColor(Color.GRAY); mainLayout.addView(vocE);
        Button btnPic = btn("🖼️ اختيار صورة سرية للقفل من الاستوديو", "#6366f1");
        btnPic.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI), 999)); mainLayout.addView(btnPic);
        Button btnSv = btn("💾 حفظ الإعدادات والرمز", "#10b981");
        btnSv.setOnClickListener(v -> {
            if (!pinE.getText().toString().isEmpty()) prefs.edit().putString("pin", pinE.getText().toString()).apply();
            if (!vocE.getText().toString().isEmpty()) prefs.edit().putString("voice", vocE.getText().toString()).apply();
            Toast.makeText(this, "تم الحفظ بنجاح ✅", Toast.LENGTH_SHORT).show();
        }); mainLayout.addView(btnSv);
        TextView ah = new TextView(this); ah.setText("\\n📱 اضغط لتفعيل الحماية على تطبيقاتك:"); ah.setTextColor(Color.parseColor("#38bdf8")); ah.setTextSize(16); mainLayout.addView(ah);
        PackageManager pm = getPackageManager();
        for (ApplicationInfo app : pm.getInstalledApplications(PackageManager.GET_META_DATA)) {
            if (pm.getLaunchIntentForPackage(app.packageName) != null && !app.packageName.equals(getPackageName())) {
                Switch sw = new Switch(this); sw.setText(pm.getApplicationLabel(app).toString()); sw.setTextColor(Color.WHITE); sw.setPadding(15, 25, 15, 25);
                sw.setChecked(prefs.getString("locked_apps", "").contains(app.packageName));
                sw.setOnCheckedChangeListener((b2, on) -> {
                    String cur = prefs.getString("locked_apps", "");
                    if (on && !cur.contains(app.packageName)) cur += app.packageName + ","; else if (!on) cur = cur.replace(app.packageName + ",", "");
                    prefs.edit().putString("locked_apps", cur).apply();
                }); mainLayout.addView(sw);
            }
        }
        scroll.addView(mainLayout); root.addView(scroll);
        lockLayout = new LinearLayout(this); lockLayout.setOrientation(LinearLayout.VERTICAL); lockLayout.setGravity(Gravity.CENTER);
        lockLayout.setBackgroundColor(Color.parseColor("#050b14")); lockLayout.setPadding(45, 45, 45, 45); lockLayout.setVisibility(View.GONE);
        TextView lt = new TextView(this); lt.setText("🔒 التطبيق محمي بواسطة درع الهلال"); lt.setTextColor(Color.WHITE); lt.setTextSize(20); lt.setGravity(Gravity.CENTER); lockLayout.addView(lt);
        secretImg = new ImageView(this); secretImg.setLayoutParams(new LinearLayout.LayoutParams(450, 350)); secretImg.setVisibility(View.GONE);
        secretImg.setOnClickListener(v -> unlockDone()); lockLayout.addView(secretImg);
        EditText uPin = new EditText(this); uPin.setHint("أدخل الرمز السري"); uPin.setTextColor(Color.WHITE); uPin.setHintTextColor(Color.GRAY); uPin.setGravity(Gravity.CENTER); lockLayout.addView(uPin);
        Button bPin = btn("🔢 فتح بالرمز السري", "#0ea5e9");
        bPin.setOnClickListener(v -> { if (uPin.getText().toString().equals(prefs.getString("pin", "1234"))) unlockDone(); else Toast.makeText(this, "رمز خاطئ!", Toast.LENGTH_SHORT).show(); });
        lockLayout.addView(bPin);
        Button bBio = btn("👆👤 فتح ببصمة الإصبع أو الوجه", "#10b981");
        bBio.setOnClickListener(v -> { Intent i = ((KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE)).createConfirmDeviceCredentialIntent("حماية الهلال", "استخدم البصمة أو الوجه"); if (i != null) startActivityForResult(i, 777); });
        lockLayout.addView(bBio);
        Button bVoc = btn("🎙️ فتح ببصمة الصوت", "#f59e0b");
        bVoc.setOnClickListener(v -> { Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH); i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM); i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA"); startActivityForResult(i, 888); });
        lockLayout.addView(bVoc);
        root.addView(lockLayout); setContentView(root); fetchControl(); handle(getIntent());
    }
    private void fetchControl() {
        new Thread(() -> {
            try {
                BufferedReader br = new BufferedReader(new InputStreamReader(new URL("https://githubusercontent.com" + System.currentTimeMillis()).openStream()));
                StringBuilder sb = new StringBuilder(); String line; while ((line = br.readLine()) != null) sb.append(line);
                JSONObject j = new JSONObject(sb.toString()); String msg = j.optString("message", ""); adminUrl = j.optString("customUrl", "https://google.com");
                prefs.edit().putBoolean("force_all", j.optBoolean("forceLockAll", false)).apply();
                runOnUiThread(() -> { if (!msg.isEmpty()) adminBanner.setText(msg); });
            } catch (Exception ignored) {}
        }).start();
    }

