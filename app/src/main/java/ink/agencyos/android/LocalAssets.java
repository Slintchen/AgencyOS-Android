package ink.agencyos.android;

import android.content.res.AssetManager;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Serves the bundled Vite dist under the selected server's origin, without a local HTTP server. */
public final class LocalAssets {
    private final AssetManager assets;
    private final String origin;

    public LocalAssets(AssetManager assets, String origin) {
        this.assets = assets;
        this.origin = origin;
    }

    /** Called on WebView's request threads. Only a subresource may fall through to the network. */
    public WebResourceResponse intercept(WebResourceRequest request) {
        boolean main = request.isForMainFrame();
        Uri url = request.getUrl();
        // Check the authority independently: a query or an invalid path must not turn an
        // otherwise local request into a remote one. Queries and fragments never name files.
        String authority = url.getEncodedAuthority();
        if (authority == null || !OriginPolicy.sameOrigin(origin, url.getScheme() + "://" + authority)) {
            return main ? error(403, "Forbidden") : null;
        }

        String path = url.getPath();
        if (path == null || path.isEmpty()) path = "/";
        // Native navigation consumes this in shouldOverrideUrlLoading, never on this thread.
        if (path.equals("/__android__/server")) return error(403, "Forbidden");
        if (under(path, "/api") || under(path, "/socket.io")) {
            return main ? error(403, "Forbidden") : null;
        }
        boolean bundled = isBundled(path);
        // In particular, do not infer ownership from a media extension: player URLs,
        // attachments, and other server-provided resources may live outside /api.
        if (!main && !bundled) return null;
        if (!"GET".equals(request.getMethod())) return error(405, "Method Not Allowed");
        if (!safePath(path, url.getEncodedPath())) return error(400, "Bad Request");

        String file = bundled ? path : "/index.html";
        try {
            InputStream data = assets.open("web" + file, AssetManager.ACCESS_STREAMING);
            String mime = mimeType(file);
            boolean text = mime.startsWith("text/") || mime.endsWith("json")
                    || mime.equals("image/svg+xml");
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-store");
            headers.put("X-Content-Type-Options", "nosniff");
            return new WebResourceResponse(mime, text ? "UTF-8" : null, 200, "OK", headers, data);
        } catch (IOException missing) {
            // An incomplete APK must not silently mix in code from a different server release.
            return error(404, "Not Found");
        }
    }

    private static boolean under(String path, String root) {
        return path.equals(root) || path.startsWith(root + "/");
    }

    private static boolean isBundled(String path) {
        // The .html entries include the legacy /plans/character-lab.html alias. Dist also
        // contains Vite plugin output (pdfjs and character-packs) and web/public files.
        return path.endsWith(".html") || under(path, "/assets") || under(path, "/pdfjs")
                || under(path, "/character-packs") || under(path, "/downloads")
                || under(path, "/fonts") || under(path, "/licenses") || under(path, "/module-cards")
                || path.equals("/favicon.svg") || path.equals("/favicon.ico")
                || path.equals("/manifest.webmanifest") || path.equals("/module.json")
                || path.equals("/agencyos-192.png") || path.equals("/agencyos-512.png");
    }

    private static boolean safePath(String path, String encoded) {
        if (!path.startsWith("/") || path.contains("//") || path.indexOf('\\') >= 0
                || path.indexOf('%') >= 0 || path.indexOf('\uFFFD') >= 0) return false;
        if (encoded != null && (encoded.contains("%2F") || encoded.contains("%2f"))) return false;
        for (int i = 0; i < path.length(); i++) {
            if (Character.isISOControl(path.charAt(i))) return false;
        }
        for (String segment : path.split("/")) {
            if (segment.equals(".") || segment.equals("..")) return false;
        }
        return true;
    }

    private static String mimeType(String file) {
        switch (file.substring(file.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)) {
            case "html": return "text/html";
            case "js":
            case "mjs": return "text/javascript";
            case "css": return "text/css";
            case "json":
            case "map": return "application/json";
            case "webmanifest": return "application/manifest+json";
            case "svg": return "image/svg+xml";
            case "ico": return "image/x-icon";
            case "png": return "image/png";
            case "jpg":
            case "jpeg": return "image/jpeg";
            case "webp": return "image/webp";
            case "gif": return "image/gif";
            case "avif": return "image/avif";
            case "woff": return "font/woff";
            case "woff2": return "font/woff2";
            case "ttf": return "font/ttf";
            case "otf": return "font/otf";
            case "pfb": return "application/x-font-type1";
            case "icc": return "application/vnd.iccprofile";
            case "bcmap": return "application/octet-stream";
            case "wasm": return "application/wasm";
            case "zip": return "application/zip";
            case "pdf": return "application/pdf";
            case "md": return "text/markdown";
            case "txt": return "text/plain";
            default: return file.contains("/LICENSE") ? "text/plain" : "application/octet-stream";
        }
    }

    private static WebResourceResponse error(int status, String reason) {
        return new WebResourceResponse("text/plain", "UTF-8", status, reason,
                Collections.singletonMap("Cache-Control", "no-store"),
                new ByteArrayInputStream(new byte[0]));
    }
}
