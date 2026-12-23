import os

mp = "android/app/src/main/AndroidManifest.xml"
with open(mp, "r") as f:
    m = f.read()
perms = '    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />\n    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />\n    <uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" />\n    <uses-permission android:name="android.permission.USE_BIOMETRIC" />\n    <uses-permission android:name="android.permission.RECORD_AUDIO" />\n    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />\n    <uses-permission android:name="android.permission.INTERNET" />\n    <application'
m = m.replace("<application", perms).replace("</application>", '    <service android:name=".AppLockService" android:exported="false" />\n    </application>')
with open(mp, "w") as f:
    f.write(m)

pd = "android/app/src/main/java/com/hilal/applock"
os.makedirs(pd, exist_ok=True)

srv = '''package com.hilal.applock;
import android.app.*; import android.app.usage.*; import android.content.*; import android.os.*; import java.util.*;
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
    public IBinder onBind(Intent i) { return null; }
}'''

act = '''package com.hilal.applock;
import android.app.*; import android.app.usage.*; import android.content.*; import android.content.pm.*;
import android.graphics.*; import android.graphics.drawable.Drawable; import android.net.Uri;
import android.os.Bundle; import android.provider.Settings; import android.speech.RecognizerIntent;
import android.view.*; import android.widget.*; import org.json.JSONObject;
import java.io.*; import java.net.*; import java.util.*;

public class MainActivity extends Activity {
    private String target = "", adminUrl = "https://google.com";
    private LinearLayout mainLayout, lockLayout;
    private TextView adminBanner;
    private ImageView secretImgView;
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("HilalLockPrefs", MODE_PRIVATE);
        startService(new Intent(this, AppLockService.class));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#050b14"));

        ScrollView scroll = new ScrollView(this);
        mainLayout = new LinearLayout(this);
        mainLayout.setOrientation(LinearLayout.VERTICAL);
        mainLayout.setPadding(35, 50, 35, 80);

        TextView title = new TextView(this);
        title.setText("🛡️ درع الهلال للحماية الذكية\\n01001000 01101001 01101100 01100001 01101100");
        title.setTextColor(Color.parseColor("#38bdf8"));
        title.setTextSize(18);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, 25);
        mainLayout.addView(title);

        adminBanner = new TextView(this);
        adminBanner.setText("أهلاً بك في تطبيق الهلال (اضغط للفتح)");
        adminBanner.setTextColor(Color.parseColor("#fde68a"));
        adminBanner.setBackgroundColor(Color.parseColor("#1e293b"));
        adminBanner.setPadding(25, 25, 25, 25);
        adminBanner.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(adminUrl))));
        mainLayout.addView(adminBanner);

        Button btnOv = makeBtn("1. تفعيل الظهور فوق التطبيقات (من الإعدادات)", "#0284c7");
        btnOv.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        mainLayout.addView(btnOv);

        Button btnUs = makeBtn("2. تفعيل الوصول للاستخدام (من الإعدادات)", "#0284c7");
        btnUs.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        mainLayout.addView(btnUs);

        EditText pinEdit = new EditText(this);
        pinEdit.setHint("اكتب الرمز السري (4 أرقام - الافتراضي 1234)");
        pinEdit.setTextColor(Color.WHITE);
        pinEdit.setHintTextColor(Color.GRAY);
        mainLayout.addView(pinEdit);

        EditText voiceEdit = new EditText(this);
        voiceEdit.setHint("اكتب الكلمة السرية الصوتية (مثال: افتح)");
        voiceEdit.setTextColor(Color.WHITE);
        voiceEdit.setHintTextColor(Color.GRAY);
        mainLayout.addView(voiceEdit);

        Button btnPic = makeBtn("🖼️ اختيار صورة سرية للقفل من الاستوديو", "#6366f1");
        btnPic.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            startActivityForResult(i, 999);
        });
        mainLayout.addView(btnPic);

        Button btnSave = makeBtn("💾 حفظ الإعدادات والرمز", "#10b981");
        btnSave.setOnClickListener(v -> {
            if (!pinEdit.getText().toString().isEmpty()) prefs.edit().putString("pin", pinEdit.getText().toString()).apply();
            if (!voiceEdit.getText().toString().isEmpty()) prefs.edit().putString("voice", voiceEdit.getText().toString()).apply();
            Toast.makeText(this, "تم الحفظ بنجاح ✅", Toast.LENGTH_SHORT).show();
        });
        mainLayout.addView(btnSave);

        TextView appsHeader = new TextView(this);
        appsHeader.setText("\\n📱 اضغط لتفعيل الحماية على تطبيقاتك:");
        appsHeader.setTextColor(Color.parseColor("#38bdf8"));
        appsHeader.setTextSize(16);
        mainLayout.addView(appsHeader);

        PackageManager pm = getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        for (ApplicationInfo app : apps) {
            if (pm.getLaunchIntentForPackage(app.packageName) != null && !app.packageName.equals(getPackageName())) {
                Switch sw = new Switch(this);
                sw.setText(pm.getApplicationLabel(app).toString());
                sw.setTextColor(Color.WHITE);
                sw.setPadding(15, 25, 15, 25);
                String saved = prefs.getString("locked_apps", "");
                sw.setChecked(saved.contains(app.packageName));
                sw.setOnCheckedChangeListener((btn, isChecked) -> {
                    String cur = prefs.getString("locked_apps", "");
                    if (isChecked && !cur.contains(app.packageName)) cur += app.packageName + ",";
                    else if (!isChecked) cur = cur.replace(app.packageName + ",", "");
                    prefs.edit().putString("locked_apps", cur).apply();
                });
                mainLayout.addView(sw);
            }
        }
        scroll.addView(mainLayout);
        root.addView(scroll);

        lockLayout = new LinearLayout(this);
        lockLayout.setOrientation(LinearLayout.VERTICAL);
        lockLayout.setGravity(Gravity.CENTER);
        lockLayout.setBackgroundColor(Color.parseColor("#050b14"));
        lockLayout.setPadding(45, 45, 45, 45);
        lockLayout.setVisibility(View.GONE);

        TextView lockTxt = new TextView(this);
        lockTxt.setText("🔒 التطبيق محمي بواسطة درع الهلال");
        lockTxt.setTextColor(Color.WHITE);
        lockTxt.setTextSize(20);
        lockTxt.setGravity(Gravity.CENTER);
        lockLayout.addView(lockTxt);

        secretImgView = new ImageView(this);
        secretImgView.setLayoutParams(new LinearLayout.LayoutParams(450, 350));
        secretImgView.setVisibility(View.GONE);
        secretImgView.setOnClickListener(v -> unlockDone());
        lockLayout.addView(secretImgView);

        EditText unlockPin = new EditText(this);
        unlockPin.setHint("أدخل الرمز السري");
        unlockPin.setTextColor(Color.WHITE);
        unlockPin.setHintTextColor(Color.GRAY);
        unlockPin.setGravity(Gravity.CENTER);
        lockLayout.addView(unlockPin);

        Button btnPinUnlock = makeBtn("🔢 فتح بالرمز السري", "#0ea5e9");
        btnPinUnlock.setOnClickListener(v -> {
            if (unlockPin.getText().toString().equals(prefs.getString("pin", "1234"))) unlockDone();
            else Toast.makeText(this, "رمز خاطئ!", Toast.LENGTH_SHORT).show();
        });
        lockLayout.addView(btnPinUnlock);

        Button btnBioUnlock = makeBtn("👆👤 فتح ببصمة الإصبع أو الوجه", "#10b981");
        btnBioUnlock.setOnClickListener(v -> {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            Intent i = km.createConfirmDeviceCredentialIntent("حماية الهلال", "استخدم البصمة أو الوجه");
            if (i != null) startActivityForResult(i, 777);
        });
        lockLayout.addView(btnBioUnlock);

