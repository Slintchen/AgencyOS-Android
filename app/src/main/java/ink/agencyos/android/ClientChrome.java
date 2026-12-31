package ink.agencyos.android;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.webkit.MimeTypeMap;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

/** One per WebView. All calls, including dispose before WebView.destroy(), run on the UI thread. */
public final class ClientChrome extends WebChromeClient {
    private final Activity activity;
    private final FrameLayout root;
    private final WebView web;
    private final ProgressBar progress;
    private boolean disposed;
    private FrameLayout overlay;
    private CustomViewCallback fullscreenCallback;
    private Runnable restoreBars;
    private Runnable restoreFocus;
    private int previousOrientation;

    // Shared across page replacements and Activity recreation; never retain a callback statically.
    private static int nextRequest;
    private int pickerRequest = -1;
    private boolean multiple;
    private ValueCallback<Uri[]> picker;

    public ClientChrome(Activity activity, FrameLayout root, WebView web, ProgressBar progress) {
        this.activity = activity;
        this.root = root;
        this.web = web;
        this.progress = progress;
        progress.setMax(100);
        progress.setVisibility(View.GONE);
    }

    private boolean inactive() {
        return disposed || activity.isFinishing() || activity.isDestroyed();
    }

    @Override public void onProgressChanged(WebView view, int value) {
        if (view != web || inactive()) return;
        progress.setProgress(value);
        progress.setVisibility(value < 100 && overlay == null ? View.VISIBLE : View.GONE);
    }

    @Override public void onShowCustomView(View view, CustomViewCallback callback) {
        // Maps and images should follow the user's rotation setting, not force landscape.
        onShowCustomView(view, activity.getRequestedOrientation(), callback);
    }

    @SuppressWarnings("deprecation")
    @Override public void onShowCustomView(View view, int orientation, CustomViewCallback callback) {
        if (inactive() || overlay != null || view == null || view.getParent() != null) {
            callback.onCustomViewHidden();
            return;
        }
        cancelFocusRestore();
        previousOrientation = activity.getRequestedOrientation();
        fullscreenCallback = callback;
        overlay = new FrameLayout(activity);
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setClickable(true);
        overlay.addView(view, MATCH_PARENT, MATCH_PARENT);
        root.addView(overlay, MATCH_PARENT, MATCH_PARENT);
        progress.setVisibility(View.GONE);
        InputMethodManager ime = activity.getSystemService(InputMethodManager.class);
        if (ime != null) ime.hideSoftInputFromWindow(web.getWindowToken(), 0);
        restoreBars = hideBars(activity.getWindow().getDecorView());
        view.requestFocus();
        if (orientation != previousOrientation) activity.setRequestedOrientation(orientation);
    }

    @SuppressWarnings("deprecation")
    private static Runnable hideBars(View decor) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = decor.getWindowInsetsController();
            WindowInsets insets = decor.getRootWindowInsets();
            if (controller != null && insets != null) {
                int status = WindowInsets.Type.statusBars();
                int navigation = WindowInsets.Type.navigationBars();
                int visible = (insets.isVisible(status) ? status : 0)
                        | (insets.isVisible(navigation) ? navigation : 0);
                int behavior = controller.getSystemBarsBehavior();
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(status | navigation);
                return () -> {
                    controller.setSystemBarsBehavior(behavior);
                    if (visible != 0) controller.show(visible);
                };
            }
        }
        int flags = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(flags | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        return () -> decor.setSystemUiVisibility(flags);
    }

    @Override public void onHideCustomView() {
        exitFullscreen();
    }

    public boolean exitFullscreen() {
        if (overlay == null) return false;
        FrameLayout old = overlay;
        CustomViewCallback callback = fullscreenCallback;
        Runnable restore = restoreBars;
        overlay = null;
        fullscreenCallback = null;
        restoreBars = null;
        root.removeView(old);
        old.removeAllViews();
        restore.run();
        if (!activity.isDestroyed() && activity.getRequestedOrientation() != previousOrientation) {
            activity.setRequestedOrientation(previousOrientation);
        }
        callback.onCustomViewHidden();
        if (!inactive() && overlay == null) {
            if (progress.getProgress() < 100) progress.setVisibility(View.VISIBLE);
            // Chromium 92 may detach the fullscreen IME proxy after onCustomViewHidden.
            // Return focus via the attached parent on the next frame, not while the old
            // view is being removed. Do not force the keyboard open on a map or video.
            int focusable = root.getFocusable();
            boolean touch = root.isFocusableInTouchMode();
            restoreFocus = () -> {
                root.setFocusableInTouchMode(touch);
                root.setFocusable(focusable);
            };
            root.setFocusableInTouchMode(true);
            root.requestFocus();
            web.postOnAnimation(returnFocus);
        }
        return true;
    }

    private final Runnable returnFocus = this::returnFocusToPage;

    private void returnFocusToPage() {
        if (restoreFocus == null) return;
        cancelFocusRestore();
        if (inactive() || overlay != null || !web.isAttachedToWindow() || !web.requestFocus()) return;
        InputMethodManager ime = activity.getSystemService(InputMethodManager.class);
        if (ime != null) ime.restartInput(web);
    }

    private void cancelFocusRestore() {
        if (restoreFocus == null) return;
        web.removeCallbacks(returnFocus);
        restoreFocus.run();
        restoreFocus = null;
    }

    @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                               FileChooserParams params) {
        int mode = params.getMode();
        if (inactive() || view != web || picker != null || (mode != FileChooserParams.MODE_OPEN
                && mode != FileChooserParams.MODE_OPEN_MULTIPLE)) {
            callback.onReceiveValue(null);
            return true;
        }
        multiple = mode == FileChooserParams.MODE_OPEN_MULTIPLE;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
        setAcceptTypes(intent, params.getAcceptTypes());
        picker = callback;
        pickerRequest = 0x4000 | (nextRequest++ & 0x3fff);
        try {
            activity.startActivityForResult(intent, pickerRequest);
        } catch (RuntimeException unavailable) {
            finishPicker(null);
            Toast.makeText(activity, "无法打开系统文档选择器，请重试", Toast.LENGTH_LONG).show();
        }
        return true;
    }

    private static void setAcceptTypes(Intent intent, String[] accept) {
        Set<String> types = new LinkedHashSet<>();
        if (accept != null) {
            for (String entry : accept) {
                if (entry == null) continue;
                for (String token : entry.split(",")) {
                    String type = token.trim().toLowerCase(Locale.ROOT);
                    if (type.isEmpty()) continue;
                    if (type.startsWith(".")) {
                        String ext = type.substring(type.lastIndexOf('.') + 1);
                        type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                    }
                    // Unknown extensions and generic document providers must remain selectable.
                    if (type == null || type.equals("*/*") || !type.contains("/")) {
                        intent.setType("*/*");
                        return;
                    }
                    types.add(type);
                    if (type.equals("application/json")) types.add("text/plain");
                    if (type.equals("application/zip")) types.add("application/x-zip-compressed");
                    if (type.equals("application/json") || type.equals("application/zip")) {
                        types.add("application/octet-stream");
                    }
                }
            }
        }
        intent.setType(types.size() == 1 ? types.iterator().next() : "*/*");
        if (types.size() > 1) intent.putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
    }

    public boolean result(int requestCode, int resultCode, Intent data) {
        if (picker == null || requestCode != pickerRequest) return false;
        Uri[] selection = null;
        if (!inactive() && resultCode == Activity.RESULT_OK && data != null) {
            try {
                Set<Uri> uris = new LinkedHashSet<>();
                ClipData clip = data.getClipData();
                if (clip != null) {
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        addGranted(uris, clip.getItemAt(i).getUri());
                        if (!multiple && !uris.isEmpty()) break;
                    }
                }
                if (uris.isEmpty()) addGranted(uris, data.getData());
                if (!uris.isEmpty()) selection = uris.toArray(new Uri[0]);
            } catch (RuntimeException malformedResult) {
                // Bad parcel or revoked grant: finish the pending input as cancelled.
            }
        }
        if (!inactive() && resultCode == Activity.RESULT_OK && selection == null) {
            Toast.makeText(activity, "无法读取所选文件，请重新选择", Toast.LENGTH_LONG).show();
        }
        finishPicker(selection);
        return true;
    }

    private void addGranted(Set<Uri> uris, Uri uri) {
        if (uri != null && "content".equals(uri.getScheme()) && uri.getHost() != null
                && activity.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            uris.add(uri);
        }
    }

    private void finishPicker(Uri[] selection) {
        ValueCallback<Uri[]> callback = picker;
        picker = null;
        pickerRequest = -1;
        if (callback != null) callback.onReceiveValue(selection);
    }

    public void dispose() {
        if (disposed) return;
        disposed = true;
        cancelFocusRestore();
        progress.setVisibility(View.GONE);
        finishPicker(null);
        exitFullscreen();
    }
}
