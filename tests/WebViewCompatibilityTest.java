package ink.agencyos.android;

public final class WebViewCompatibilityTest {
    private static void check(String ua, int expected) {
        int actual = WebViewCompatibility.major(ua);
        if (actual != expected) throw new AssertionError(ua + ": " + actual);
    }

    public static void main(String[] args) {
        check("Mozilla/5.0 (Linux; Android 9; COR-AL00; wv) Version/4.0 Chrome/92.0.4515.166 Mobile HuaweiBrowser/12.1.2.326", 92);
        check("HuaweiWebView/12.1.2.326", -1);
        check("12.1.2.326", -1);
        check(null, -1);
        check("NotChrome/80.1", -1);
        check("Chrome/86beta", -1);
        check("Chromium/87.0.4280.88", 87);
        check("Chrome/110.0.5481.65", 110);
        if (!WebViewCompatibility.tooOld(86) || WebViewCompatibility.tooOld(87)
                || WebViewCompatibility.tooOld(-1)) throw new AssertionError("Chromium threshold");
        System.out.println("WebView UA and version boundary passed");
    }
}
