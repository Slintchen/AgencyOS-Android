package ink.agencyos.android;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import static android.view.ViewGroup.LayoutParams.*;

public final class MainActivity extends Activity {
    private FrameLayout root;
    private WebView web;
    private ClientChrome chrome;
    private DocumentSave save;
    private TablePreferences preferences;
    private Network lastNetwork;
    private TextView offline;
    private String origin;
    private boolean usb, paused, handlingBack;
    private ConnectivityManager connectivity;
    private final ConnectivityManager.NetworkCallback network = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { runOnUiThread(MainActivity.this::updateNetwork); }
        @Override public void onLost(Network n) { runOnUiThread(MainActivity.this::updateNetwork); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        usb = getPackageName().equals("ink.agencyos.android.usb");
        root = new FrameLayout(this);
        root.setBackgroundColor(0xff102521);
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets margins = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                view.setPadding(margins.left, margins.top, margins.right, margins.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        if (WebView.getCurrentWebViewPackage() == null) {
            engineWarning("未找到可用的 WebView。");
            return;
        }
        WebView.setWebContentsDebuggingEnabled(usb);
        connectivity = getSystemService(ConnectivityManager.class);
        connectivity.registerDefaultNetworkCallback(network);
        origin = OriginPolicy.normalize(getPreferences(0).getString("origin", null), usb);
        if (origin == null) choose(); else connect(origin);
    }

    private void engineWarning(String reason) {
        new AlertDialog.Builder(this).setTitle("需要更新网页内核")
            .setMessage(reason + "请启用或更新系统网页内核（WebView）后重新打开。")
            .setCancelable(false).setPositiveButton("退出", (d, i) -> finish()).show();
    }

    private void updateNetwork() {
        Network current = connectivity.getActiveNetwork();
        if (offline != null) offline.setVisibility(!usb && current == null ? View.VISIBLE : View.GONE);
        if (current != null && !current.equals(lastNetwork) && web != null && !paused) {
            web.evaluateJavascript("window.dispatchEvent(new Event('agency:network-restored'))", null);
        }
        lastNetwork = current;
    }

    private void choose() {
        disposePage();
        getPreferences(0).edit().remove("origin").apply();
        root.removeAllViews();
        root.addView(ServerScreen.create(this, origin, usb, this::connect));
    }

    private void switchServer() {
        new AlertDialog.Builder(this).setTitle("切换服务器？")
            .setMessage("即将关闭当前页面，未保存的内容将丢失。若要注销，请先在“我的”中退出登录。")
            .setNegativeButton("取消", null).setPositiveButton("切换", (d, i) -> choose()).show();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void connect(String address) {
        String selected = OriginPolicy.normalize(address, usb);
        if (selected == null) return;
        origin = selected;
        getPreferences(0).edit().putString("origin", selected).apply();
        root.removeAllViews();
        WebView page = web = new WebView(this);
        page.setSaveEnabled(false);
        WebSettings settings = page.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        String engineAgent = settings.getUserAgentString();
        int major = WebViewCompatibility.major(engineAgent);
        settings.setUserAgentString((engineAgent == null ? "" : engineAgent) + " AgencyOSAndroid/0.3.1");
        root.addView(page, MATCH_PARENT, MATCH_PARENT);
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(progress, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP));
        offline = new TextView(this);
        offline.setText("网络已断开 · 恢复连接后请核对团桌状态");
        offline.setTextColor(0xffffffff);
        offline.setBackgroundColor(0xff912e36);
        offline.setGravity(Gravity.CENTER);
        root.addView(offline, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP));
        updateNetwork();
        chrome = new ClientChrome(this, root, page, progress);
        save = new DocumentSave(this, page, selected);
        preferences = new TablePreferences(this, page, selected);
        page.setWebChromeClient(chrome);
        LocalAssets assets = new LocalAssets(getAssets(), selected);
        page.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                if (view == web && OriginPolicy.sameOrigin(selected, url)) preferences.attach();
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return assets.intercept(r);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (v != web) return true;
                if (!r.isForMainFrame()) return false;
                Uri uri = r.getUrl();
                if (OriginPolicy.sameOrigin(selected, uri.toString())) {
                    if ("/__android__/save".equals(uri.getPath())) { save.begin(uri); return true; }
                    if (!"/__android__/server".equals(uri.getPath())) return false;
                    switchServer();
                } else if (r.hasGesture() && OriginPolicy.external(uri.toString())) {
                    new AlertDialog.Builder(MainActivity.this).setTitle("用浏览器打开外部链接？")
                        .setMessage(uri.getHost()).setNegativeButton("取消", null)
                        .setPositiveButton("打开", (dialog, which) -> {
                            try { startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)); }
                            catch (ActivityNotFoundException e) { notice("未找到浏览器"); }
                        }).show();
                }
                return true;
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError error) {
                if (v == web && r.isForMainFrame()) failure("无法加载页面");
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail details) {
                if (v == web) { disposePage(); failure("页面已被系统关闭"); }
                return true;
            }
        });
        page.setDownloadListener((url, ua, disposition, mime, size) -> notice("此版本暂不支持文件下载，请使用浏览器导出。"));
        if (WebViewCompatibility.tooOld(major)) {
            engineWarning("当前 Chromium " + major + "，最低要求为 87。");
        } else if (major < 0) {
            page.evaluateJavascript(WebViewCompatibility.PROBE, value -> {
                if (web != page || isFinishing() || isDestroyed()) return;
                if ("true".equals(value)) page.loadUrl(selected + "/mobile");
                else engineWarning("此 WebView 未通过必要功能检测。");
            });
        } else {
            page.loadUrl(selected + "/mobile");
        }
    }

    private void notice(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private void failure(String reason) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this).setTitle(reason).setMessage(origin).setCancelable(false)
            .setNegativeButton("换服务器", (d,i) -> choose())
            .setPositiveButton("重新打开", (d,i) -> { disposePage(); connect(origin); }).show();
    }

    @Override public void onBackPressed() {
        WebView page = web;
        if (page == null) { finish(); return; }
        if (chrome.exitFullscreen() || handlingBack) return;
        handlingBack = true;
        page.evaluateJavascript("typeof window.__agencyAndroidBack==='function' && window.__agencyAndroidBack()", value -> {
            handlingBack = false;
            if (web != page || "true".equals(value)) return;
            if (page.canGoBack()) page.goBack();
            else new AlertDialog.Builder(this).setTitle("AgencyOS").setMessage(origin)
                .setNegativeButton("留在这里", null).setNeutralButton("切换服务器", (d,i) -> switchServer())
                .setPositiveButton("回到后台", (d,i) -> moveTaskToBack(true)).show();
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (save != null && save.result(request, result, data)) return;
        if (chrome == null || !chrome.result(request, result, data)) super.onActivityResult(request, result, data);
    }
    @Override protected void onPause() {
        if (web != null) { paused = true; preferences.foreground(false); web.onPause(); }
        super.onPause();
    }
    @Override protected void onResume() {
        super.onResume();
        if (web != null && paused) {
            paused = false;
            web.onResume();
            preferences.foreground(true);
            web.evaluateJavascript("window.dispatchEvent(new Event('agency:resume'))", null);
        }
    }
    private void disposePage() {
        if (web == null) return;
        WebView page = web;
        web = null;
        paused = handlingBack = false;
        offline = null;
        preferences.close();
        preferences = null;
        chrome.dispose();
        save.dispose();
        save = null;
        chrome = null;
        root.removeView(page);
        page.destroy();
    }
    @Override protected void onDestroy() {
        if (connectivity != null) connectivity.unregisterNetworkCallback(network);
        disposePage();
        super.onDestroy();
    }
}
