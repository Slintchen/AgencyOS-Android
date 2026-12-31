package ink.agencyos.android;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** OEM WebView package versions (e.g. Huawei 12.1) do not identify Chromium. */
final class WebViewCompatibility {
    private static final Pattern ENGINE = Pattern.compile("(?:^|\\s)(?:Chrome|Chromium)/(\\d{1,4})(?=\\.|\\s|$)");

    static int major(String userAgent) {
        if (userAgent == null) return -1;
        Matcher match = ENGINE.matcher(userAgent);
        return match.find() ? Integer.parseInt(match.group(1)) : -1;
    }

    static boolean tooOld(int major) {
        return major >= 0 && major < 87;
    }

    // Only evaluated on the initial empty page. Keep it parseable even on old engines.
    static final String PROBE = "typeof fetch==='function' && typeof AbortController==='function'"
            + " && typeof Promise==='function' && typeof WebSocket==='function'"
            + " && typeof ResizeObserver==='function' && typeof globalThis==='object'"
            + " && typeof String.prototype.replaceAll==='function' && 'noModule' in document.createElement('script')";
}
