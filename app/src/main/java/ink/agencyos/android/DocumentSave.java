package ink.agencyos.android;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Base64;
import android.webkit.WebMessage;
import android.webkit.WebMessagePort;
import android.webkit.WebView;
import android.widget.Toast;
import java.io.IOException;
import java.io.OutputStream;

/** A single, user-directed SAF export. The page never gets a URI or a file handle. */
final class DocumentSave {
    // A result from an expired picker must not target the next export or WebView.
    private static int nextRequest;
    private int request = -1;
    private final Activity activity;
    private final WebView web;
    private final String origin;
    private final Handler ui = new Handler(android.os.Looper.getMainLooper());
    private HandlerThread io;
    private volatile WebMessagePort port;
    private Runnable closeStream;
    private String id;
    private int remaining;
    private volatile boolean closed;
    private final Runnable timeout = () -> finish(request >= 0 ? "选择保存位置超时，请重试"
            : "保存超时，文件可能不完整，请重试");

    DocumentSave(Activity a, WebView page, String selected) {
        activity = a; web = page; origin = selected;
    }

    void begin(Uri action) {
        String key = action.getQueryParameter("id"), name = action.getQueryParameter("name");
        if (closed || key == null || !key.matches("[a-f0-9]{24}")) return;
        if (id != null) {
            if (!id.equals(key)) {
                notifyStop(key);
                Toast.makeText(activity, "请先完成上一个文件的保存", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        id = key;
        try { remaining = Integer.parseInt(action.getQueryParameter("size")); }
        catch (NumberFormatException bad) { remaining = 0; }
        if (remaining <= 0 || remaining > 64 * 1024 * 1024 || name == null || name.isEmpty() || name.length() > 240) {
            finish("无法保存，请检查文件名及文件大小（上限 64 MiB）");
            return;
        }
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name.replaceAll("[\\\\/\\p{C}]", "_"));
        request = 0x2000 | (nextRequest++ & 0x1fff);
        ui.postDelayed(timeout, 300000);
        try { activity.startActivityForResult(create, request); }
        catch (RuntimeException unavailable) { finish("无法打开系统文档选择器，请重试"); }
    }

    boolean result(int code, int result, Intent data) {
        if (request < 0 || code != request || id == null) return false;
        request = -1;
        ui.removeCallbacks(timeout);
        if (result == Activity.RESULT_CANCELED) {
            finish("已取消保存");
            return true;
        }
        try {
            Uri target = result == Activity.RESULT_OK && data != null ? data.getData() : null;
            if (target == null || !"content".equals(target.getScheme()) || target.getHost() == null ||
                    (data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0) {
                finish("无法写入，请重新选择保存位置");
            } else {
                connect(target);
            }
        } catch (RuntimeException unavailable) {
            finish("无法开始保存，请重试");
        }
        return true;
    }

    private void connect(Uri target) {
        io = new HandlerThread("save-document");
        io.start();
        Handler writer = new Handler(io.getLooper());
        WebMessagePort[] pair = web.createWebMessageChannel();
        try {
            registerWriter(pair[0], target, writer);
            port = pair[0];
            web.postWebMessage(new WebMessage("save:" + id, new WebMessagePort[]{pair[1]}), Uri.parse(origin));
        } catch (RuntimeException detached) {
            port = null;
            closePort(pair[0]);
            closePort(pair[1]);
            throw detached;
        }
    }

    private void registerWriter(WebMessagePort channel, Uri target, Handler writer) {
        final int size = remaining;
        ui.postDelayed(timeout, 30000);
        channel.setWebMessageCallback(new WebMessagePort.WebMessageCallback() {
            boolean done;
            int remaining = size;
            OutputStream out;
            { closeStream = () -> {
                try { if (out != null) out.close(); } catch (IOException | RuntimeException ignored) { }
                out = null;
            }; }
            @Override public void onMessage(WebMessagePort p, WebMessage msg) {
                if (done || closed || port != p) return;
                try {
                    String part = msg.getData();
                    if (out == null) {
                        if (!"ready".equals(part)) throw new IOException();
                        out = activity.getContentResolver().openOutputStream(target, "wt");
                        if (out == null) throw new IOException();
                    } else {
                        if (part == null || "error".equals(part) || part.length() > 44000) throw new IOException();
                        byte[] bytes = Base64.decode(part, Base64.NO_WRAP);
                        if (bytes.length != Math.min(32768, remaining)) throw new IOException();
                        out.write(bytes);
                        remaining -= bytes.length;
                        if (remaining == 0) {
                            done = true; out.close(); out = null;
                            ui.post(() -> { if (port == p) finish("文件已保存"); });
                            return;
                        }
                    }
                    ui.post(() -> {
                        if (port != p || closed) return;
                        ui.removeCallbacks(timeout); ui.postDelayed(timeout, 30000);
                        try { p.postMessage(new WebMessage("next")); }
                        catch (RuntimeException detached) { finish("保存中断，文件可能不完整，请重试"); }
                    });
                } catch (IOException | RuntimeException e) {
                    done = true;
                    ui.post(() -> { if (port == p) finish("写入失败，文件可能不完整，请重新选择位置保存"); });
                }
            }
        }, writer);
    }

    private void notifyStop(String key) {
        try { web.postWebMessage(new WebMessage("save-stop:" + key), Uri.parse(origin)); }
        catch (RuntimeException detached) { /* The page also has its own timeout. */ }
    }

    private static void closePort(WebMessagePort p) {
        try { p.close(); } catch (RuntimeException detached) { /* Already closed or transferred. */ }
    }

    private void finish(String note) {
        ui.removeCallbacks(timeout);
        String key = id;
        id = null;
        request = -1;
        WebMessagePort previous = port;
        port = null;
        if (!closed && key != null) {
            if (previous == null) notifyStop(key);
            else {
                try { previous.postMessage(new WebMessage("stop")); }
                catch (RuntimeException detached) { notifyStop(key); }
            }
        }
        if (previous != null) closePort(previous);
        if (io != null) {
            if (closeStream != null) new Handler(io.getLooper()).post(closeStream);
            closeStream = null;
            io.quitSafely();
            io = null;
        }
        if (!closed && key != null) Toast.makeText(activity, note, Toast.LENGTH_LONG).show();
    }

    void dispose() { closed = true; finish(null); }
}
