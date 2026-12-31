package ink.agencyos.android;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.webkit.WebMessage;
import android.webkit.WebMessagePort;
import android.webkit.WebView;

/** One top-frame capability per document. No interface on embedded module frames. */
final class TablePreferences {
    private final Activity activity;
    private final WebView page;
    private final Uri target;
    private final int initialOrientation;
    private WebMessagePort channel;
    private boolean visible = true, awake;
    private long lastFeedback;

    TablePreferences(Activity activity, WebView page, String origin) {
        this.activity = activity;
        this.page = page;
        this.target = Uri.parse(origin);
        initialOrientation = activity.getRequestedOrientation();
    }

    void attach() {
        if (channel != null) channel.close();
        WebMessagePort[] pair = page.createWebMessageChannel();
        channel = pair[0];
        channel.setWebMessageCallback(new WebMessagePort.WebMessageCallback() {
            @Override public void onMessage(WebMessagePort port, WebMessage message) {
                if (port != channel || message.getData() == null) return;
                switch (message.getData()) {
                    case "awake": awake = true; break;
                    case "release": awake = false; break;
                    case "system": orient(initialOrientation); return;
                    case "landscape": orient(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE); return;
                    case "portrait": orient(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT); return;
                    case "font:100": page.getSettings().setTextZoom(100); return;
                    case "font:110": page.getSettings().setTextZoom(110); return;
                    case "font:120": page.getSettings().setTextZoom(120); return;
                    case "success": case "failure":
                        if (visible && page.hasWindowFocus() && SystemClock.elapsedRealtime() - lastFeedback > 180) {
                            lastFeedback = SystemClock.elapsedRealtime();
                            int effect = HapticFeedbackConstants.VIRTUAL_KEY;
                            if (Build.VERSION.SDK_INT >= 30) effect = "success".equals(message.getData())
                                    ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.REJECT;
                            page.performHapticFeedback(effect);
                        }
                        return;
                    default: return;
                }
                page.setKeepScreenOn(visible && awake);
            }
        });
        page.postWebMessage(new WebMessage("agency:preferences", new WebMessagePort[]{pair[1]}), target);
    }

    private void orient(int mode) {
        if (activity.getRequestedOrientation() != mode) activity.setRequestedOrientation(mode);
    }

    void foreground(boolean active) {
        visible = active;
        page.setKeepScreenOn(visible && awake);
    }

    void close() {
        foreground(false);
        if (channel != null) channel.close();
        channel = null;
        if (!activity.isFinishing() && !activity.isDestroyed()) orient(initialOrientation);
    }
}
