package space.notka.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

public class WebAppInterface {
    private static final String TAG = "NotkaWebAppInterface";
    private static final String PREFS_NAME = "notka_prefs";
    private static final String KEY_APP_URL = "app_url";
    private static final String KEY_API_URL = "api_url";

    public static final String DEFAULT_APP_URL = "https://notka.site/app/?source=android";
    public static final String DEFAULT_API_URL = "https://notka.site";
    public static final String APP_VERSION = "2.6.6";

    private final MainActivity activity;
    private final WebView webView;
    private final Vibrator vibrator;
    private final SharedPreferences prefs;

    public WebAppInterface(MainActivity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
        this.vibrator = (Vibrator) activity.getSystemService(Context.VIBRATOR_SERVICE);
        this.prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private List<ComponentName> launcherIcons() throws PackageManager.NameNotFoundException {
        PackageManager manager = activity.getPackageManager();
        String packageName = activity.getPackageName();
        String prefix = packageName + ".LauncherIcon_";
        List<ComponentName> icons = new ArrayList<>();
        ActivityInfo[] activities = manager.getPackageInfo(packageName,
            PackageManager.GET_ACTIVITIES | PackageManager.MATCH_DISABLED_COMPONENTS).activities;
        if (activities == null) return icons;
        for (ActivityInfo info : activities) {
            if (MainActivity.class.getName().equals(info.targetActivity) && info.name.startsWith(prefix)) {
                icons.add(new ComponentName(packageName, info.name));
            }
        }
        return icons;
    }

    private String launcherIconId(ComponentName icon) {
        return icon.getClassName().substring((activity.getPackageName() + ".LauncherIcon_").length());
    }

    @JavascriptInterface
    public String listAppIcons() {
        JSONArray ids = new JSONArray();
        try {
            for (ComponentName icon : launcherIcons()) ids.put(launcherIconId(icon));
        } catch (PackageManager.NameNotFoundException e) {
            Log.w(TAG, "Launcher entries unavailable", e);
        }
        return ids.toString();
    }

    @JavascriptInterface
    public synchronized boolean applyAppIcon(String id) {
        PackageManager manager = activity.getPackageManager();
        int flags = PackageManager.DONT_KILL_APP;
        try {
            List<ComponentName> icons = launcherIcons();
            ComponentName requested = null;
            List<ComponentName> oldIcons = new ArrayList<>();
            for (ComponentName icon : icons) {
                if (launcherIconId(icon).equals(id)) requested = icon;
                int state = manager.getComponentEnabledSetting(icon);
                boolean enabled = state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                    (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && launcherIconId(icon).equals("standard"));
                if (enabled) oldIcons.add(icon);
            }
            if (requested == null) return false;
            if (oldIcons.size() == 1 && oldIcons.contains(requested)) return true;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                List<PackageManager.ComponentEnabledSetting> changes = new ArrayList<>();
                changes.add(new PackageManager.ComponentEnabledSetting(
                    requested, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags));
                for (ComponentName icon : oldIcons) {
                    if (!icon.equals(requested)) changes.add(new PackageManager.ComponentEnabledSetting(
                        icon, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags));
                }
                manager.setComponentEnabledSettings(changes);
            } else {
                // Keep a working launcher entry if the second operation fails.
                manager.setComponentEnabledSetting(requested, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags);
                for (ComponentName icon : oldIcons) {
                    if (!icon.equals(requested)) manager.setComponentEnabledSetting(
                        icon, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags);
                }
            }
            return true;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            Log.w(TAG, "Unable to update launcher icon", e);
            return false;
        }
    }

    @JavascriptInterface
    public String getAppUrl() {
        String url = prefs.getString(KEY_APP_URL, DEFAULT_APP_URL);
        if (url != null && url.contains("notka.duckdns.org")) {
            url = url.replace("notka.duckdns.org", "notka.site");
            prefs.edit().putString(KEY_APP_URL, url).apply();
            Log.i(TAG, "Migrated stored app URL to notka.site: " + url);
        }
        return url;
    }

    @JavascriptInterface
    public void setAppUrl(String url) {
        if (AppUpdater.isTrustedServerUrl(url)) {
            String clean = url.trim();
            prefs.edit().putString(KEY_APP_URL, clean).apply();
            Log.d(TAG, "Saved App URL: " + clean);
        }
    }

    @JavascriptInterface
    public String getApiBaseUrl() {
        String url = prefs.getString(KEY_API_URL, DEFAULT_API_URL);
        if (url == null || url.trim().isEmpty() || url.contains("notka.duckdns.org")) {
            if (url != null && url.contains("notka.duckdns.org")) {
                url = url.replace("notka.duckdns.org", "notka.site");
            } else {
                url = DEFAULT_API_URL;
            }
            prefs.edit().putString(KEY_API_URL, url).apply();
            Log.i(TAG, "Migrated stored API base URL to notka.site: " + url);
        }
        return url;
    }

    @JavascriptInterface
    public void setApiBaseUrl(String url) {
        if (AppUpdater.isTrustedServerUrl(url)) {
            String clean = url.trim();
            if (clean.endsWith("/")) {
                clean = clean.substring(0, clean.length() - 1);
            }
            prefs.edit().putString(KEY_API_URL, clean).apply();
            Log.d(TAG, "Saved API Base URL: " + clean);
        }
    }

    @JavascriptInterface
    public void reload() {
        activity.runOnUiThread(() -> {
            activity.loadAppUrl();
        });
    }

    @JavascriptInterface
    public String getAppVersion() {
        try {
            String vn = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
            if (vn != null && !vn.isEmpty()) return vn;
        } catch (Exception ignored) {}
        return APP_VERSION;
    }

    @JavascriptInterface
    public String getPlatform() {
        return "android";
    }

    @JavascriptInterface
    public void updateTrack(String title, String artist, String album, String artworkUrl, boolean isPlaying) {
        if (artworkUrl != null && !artworkUrl.trim().isEmpty()) {
            CoverCache cache = CoverCache.getInstance();
            if (cache != null) {
                cache.prefetchAsync(artworkUrl);
            }
        }
        MediaPlaybackService.updateMetadata(activity, title, artist, album, artworkUrl, isPlaying);
    }

    @JavascriptInterface
    public void updatePlaybackState(boolean isPlaying) {
        MediaPlaybackService.updateState(activity, isPlaying);
    }

    @JavascriptInterface
    public void updatePosition(double durationSec, double positionSec, boolean isPlaying) {
        MediaPlaybackService.updatePosition(activity, durationSec, positionSec, isPlaying);
    }

    @JavascriptInterface
    public void hapticSelection() {
        hapticImpact("light");
    }

    @JavascriptInterface
    public void startAppUpdate() {
        AppUpdater.startDownload(activity);
    }

    @JavascriptInterface
    public void openUpdateDownloads() {
        AppUpdater.openDownloads(activity);
    }

    @JavascriptInterface
    public void cancelAppUpdate() {
        AppUpdater.cancelDownload(activity);
    }

    @JavascriptInterface
    public void dismissAppUpdate() {
        AppUpdater.dismissPrompt();
    }

    @JavascriptInterface
    public void checkAppUpdate() {
        AppUpdater.checkForUpdatesAsync(activity, true);
    }

    @JavascriptInterface
    public void setHeaderColor(String hexColor) {
        activity.setHeaderColor(hexColor);
    }

    @JavascriptInterface
    public void setBackgroundColor(String hexColor) {
        activity.setBackgroundColor(hexColor);
    }

    @JavascriptInterface
    public void setBackButtonVisible(boolean visible) {
        activity.setBackButtonState(visible);
    }

    @JavascriptInterface
    public void hapticImpact(String style) {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        try {
            long duration;
            int amplitude = 180;
            if ("heavy".equalsIgnoreCase(style)) {
                duration = 55;
                amplitude = 255;
            } else if ("medium".equalsIgnoreCase(style)) {
                duration = 35;
                amplitude = 200;
            } else if ("rigid".equalsIgnoreCase(style)) {
                duration = 20;
                amplitude = 240;
            } else if ("soft".equalsIgnoreCase(style)) {
                duration = 30;
                amplitude = 120;
            } else {
                duration = 15;
                amplitude = 150;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitude));
            } else {
                vibrator.vibrate(duration);
            }
        } catch (Exception e) {
            Log.e(TAG, "Haptic error", e);
        }
    }

    @JavascriptInterface
    public void hapticNotification(String type) {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        try {
            long[] pattern;
            if ("error".equalsIgnoreCase(type)) {
                pattern = new long[]{0, 40, 50, 40, 50, 60};
            } else if ("warning".equalsIgnoreCase(type)) {
                pattern = new long[]{0, 35, 60, 45};
            } else { // success
                pattern = new long[]{0, 25, 40, 30};
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
            } else {
                vibrator.vibrate(pattern, -1);
            }
        } catch (Exception e) {
            Log.e(TAG, "Haptic notification error", e);
        }
    }

    @JavascriptInterface
    public void downloadFile(String url, String fileName) {
        activity.handleDownload(url, null, null, fileName);
    }
}
