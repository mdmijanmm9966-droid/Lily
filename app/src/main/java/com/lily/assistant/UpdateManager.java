package com.lily.assistant;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class UpdateManager {

    private static final String PREF_NAME = "lili";
    private static final String KEY_VERSION_URL = "update_version_url";
    private static final String KEY_APK_URL = "update_direct_apk_url";
    private static final String DEFAULT_VERSION_URL = "https://raw.githubusercontent.com/Mdmijan7/lily_main/main/version.json";

    public static String getVersionUrl(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String saved = sp.getString(KEY_VERSION_URL, "");
        return (saved == null || saved.trim().isEmpty()) ? DEFAULT_VERSION_URL : saved.trim();
    }

    public static void setVersionUrl(Context ctx, String url) {
        String clean = (url == null) ? "" : url.trim();
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_VERSION_URL, clean)
                .apply();
    }

    public static String getDirectApkUrl(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String saved = sp.getString(KEY_APK_URL, "");
        return (saved == null) ? "" : saved.trim();
    }

    public static void setDirectApkUrl(Context ctx, String url) {
        String clean = (url == null) ? "" : url.trim();
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_APK_URL, clean)
                .apply();
    }

    public static String currentVersionLabel(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pi.getLongVersionCode()
                    : pi.versionCode;
            return "v" + pi.versionName + " (Code " + code + ")";
        } catch (Exception e) {
            return "v2.5";
        }
    }

    // showNoUpdateToast = true দিলে আপডেট না থাকলেও মেসেজ দেখাবে
    public static void check(final Activity act, final boolean showNoUpdateToast) {
        final String versionUrl = getVersionUrl(act);
        if (versionUrl.isEmpty()) {
            if (showNoUpdateToast) {
                act.runOnUiThread(() -> Toast.makeText(act,
                        "থ্রি-ডট মেনু > আপডেট থেকে আপডেট লিংক দিন", Toast.LENGTH_LONG).show());
            }
            return;
        }
        new Thread(() -> {
            try {
                String json = httpGet(versionUrl);
                JSONObject o = new JSONObject(json);
                long remoteCode = o.getLong("versionCode");
                String name = o.optString("versionName", "");
                String apkUrl = o.getString("apkUrl");
                String log = o.optString("changelog", "");
                boolean force = o.optBoolean("force", false);

                if (remoteCode > currentVersionCode(act)) {
                    act.runOnUiThread(() -> showDialog(act, name, log, apkUrl, force));
                } else if (showNoUpdateToast) {
                    act.runOnUiThread(() -> Toast.makeText(act,
                            "আপনার অ্যাপ লেটেস্ট ভার্সনে আছে", Toast.LENGTH_SHORT).show());
                }
            } catch (Exception e) {
                if (showNoUpdateToast) {
                    act.runOnUiThread(() -> Toast.makeText(act,
                            "আপডেট চেক করা যায়নি: " + e.getMessage(), Toast.LENGTH_LONG).show());
                }
            }
        }).start();
    }

    public static void installFromApkUrl(final Activity act, final String apkUrl) {
        String clean = (apkUrl == null) ? "" : apkUrl.trim();
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            Toast.makeText(act, "সঠিক http/https APK ডাউনলোড লিংক দিন", Toast.LENGTH_LONG).show();
            return;
        }
        setDirectApkUrl(act, clean);
        startDownload(act, clean);
    }

    private static void showDialog(final Activity act, String name, String log,
                                   final String apkUrl, boolean force) {
        if (act.isFinishing()) return;
        AlertDialog.Builder b = new AlertDialog.Builder(act)
                .setTitle("নতুন আপডেট " + name)
                .setMessage(log)
                .setCancelable(!force)
                .setPositiveButton("আপডেট করুন", (d, w) -> startDownload(act, apkUrl));
        if (!force) b.setNegativeButton("পরে", null);
        b.show();
    }

    private static void startDownload(final Activity act, final String apkUrl) {
        // Android 8+ এ "Install unknown apps" অনুমতি লাগে
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !act.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(act, "এই অ্যাপকে ইন্সটলের অনুমতি দিন, তারপর আবার আপডেট চাপুন",
                    Toast.LENGTH_LONG).show();
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.getPackageName()));
            act.startActivity(i);
            return;
        }

        @SuppressWarnings("deprecation")
        final ProgressDialog pd = new ProgressDialog(act);
        pd.setTitle("ডাউনলোড হচ্ছে...");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();

        new Thread(() -> {
            try {
                File out = new File(act.getExternalFilesDir(null), "update.apk");
                if (out.exists()) out.delete();

                HttpURLConnection c = (HttpURLConnection) new URL(apkUrl).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setInstanceFollowRedirects(true);
                int total = c.getContentLength();

                try (InputStream in = c.getInputStream();
                     FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    int n;
                    long done = 0;
                    while ((n = in.read(buf)) != -1) {
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int p = (int) (done * 100 / total);
                            act.runOnUiThread(() -> pd.setProgress(p));
                        }
                    }
                }
                act.runOnUiThread(() -> {
                    pd.dismiss();
                    install(act, out);
                });
            } catch (Exception e) {
                act.runOnUiThread(() -> {
                    pd.dismiss();
                    Toast.makeText(act, "ডাউনলোড ব্যর্থ: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private static void install(Activity act, File apk) {
        Uri uri = FileProvider.getUriForFile(act, act.getPackageName() + ".fileprovider", apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        act.startActivity(i);
    }

    @SuppressWarnings("deprecation")
    private static long currentVersionCode(Activity act) throws Exception {
        PackageInfo pi = act.getPackageManager().getPackageInfo(act.getPackageName(), 0);
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? pi.getLongVersionCode() : pi.versionCode;
    }

    private static String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setInstanceFollowRedirects(true);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            return sb.toString();
        }
    }
}
