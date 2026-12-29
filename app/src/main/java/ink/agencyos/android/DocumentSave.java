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
    private static final int REQUEST = 0x2810;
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
    private final Runnable timeout = () -> finish("保存超时，请重试");

    DocumentSave(Activity a, WebView page, String selected) {
        activity = a; web = page; origin = selected;
    }

    void begin(Uri action) {
        String key = action.getQueryParameter("id"), name = action.getQueryParameter("name");
        if (id != null || closed || name == null || name.length() > 240 || key == null || !key.matches("[a-f0-9]{24}")) return;
        try { remaining = Integer.parseInt(action.getQueryParameter("size")); }
        catch (NumberFormatException bad) { return; }
        if (remaining <= 0 || remaining > 64 * 1024 * 1024) return;
        id = key;
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name.replaceAll("[\\\\/\\p{C}]", "_"));
        try { activity.startActivityForResult(create, REQUEST); }
        catch (RuntimeException unavailable) { connect(null); }
    }

    boolean result(int code, int result, Intent data) {
        if (code != REQUEST || id == null) return false;
        Uri target = result == Activity.RESULT_OK && data != null ? data.getData() : null;
        connect(target != null && "content".equals(target.getScheme()) &&
                (data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0 ? target : null);
        return true;
    }

    private void connect(Uri target) {
        WebMessagePort[] pair = web.createWebMessageChannel();
        port = pair[0];
        io = new HandlerThread("save-document");
        io.start();
        Handler writer = new Handler(io.getLooper());
        final int size = remaining;
        ui.postDelayed(timeout, 30000);
        port.setWebMessageCallback(new WebMessagePort.WebMessageCallback() {
            boolean done;
            int remaining = size;
            OutputStream out;
            { closeStream = () -> {
                try { if (out != null) out.close(); } catch (IOException ignored) { }
                out = null;
            }; }
            @Override public void onMessage(WebMessagePort p, WebMessage msg) {
                if (done || closed || port != p) return;
                try {
                    if (target == null) { done = true; ui.post(() -> finish("已取消保存")); return; }
                    String part = msg.getData();
                    if (out == null) {
                        if (!"ready".equals(part)) throw new IOException();
                        out = activity.getContentResolver().openOutputStream(target, "wt");
                        if (out == null) throw new IOException();
                    } else {
                        if (part == null || part.length() > 44000) throw new IOException();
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
                        p.postMessage(new WebMessage("next"));
                    });
                } catch (IOException | RuntimeException e) {
                    done = true;
                    ui.post(() -> { if (port == p) finish("写入失败，文件可能不完整"); });
                }
            }
        }, writer);
        web.postWebMessage(new WebMessage("save:" + id, new WebMessagePort[]{pair[1]}), Uri.parse(origin));
    }

    private void finish(String note) {
        ui.removeCallbacks(timeout);
        id = null;
        if (port != null) {
            WebMessagePort previous = port;
            port = null;
            if (!closed) previous.postMessage(new WebMessage("stop"));
            previous.close();
            HandlerThread worker = io;
            new Handler(worker.getLooper()).post(closeStream);
            closeStream = null;
            worker.quitSafely();
        }
        if (!closed) Toast.makeText(activity, note, Toast.LENGTH_SHORT).show();
    }

    void dispose() { closed = true; finish(null); }
}
