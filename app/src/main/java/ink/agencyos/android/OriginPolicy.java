package ink.agencyos.android;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Shared, network-free address policy for server selection and WebView navigation. */
public final class OriginPolicy {
    private static final String DEBUG_ORIGIN = "http://127.0.0.1:5378";
    private static final Pattern UNSAFE = Pattern.compile(
            "[\\\\\\p{Cc}\\p{Cf}\\p{Z}]|%(?:0[0-9a-fA-F]|1[0-9a-fA-F]|5[cC]|7[fF])");
    private static final Pattern NUMERIC_END = Pattern.compile("[0-9]+|0x[0-9a-f]*");

    private OriginPolicy() {}

    /** Returns a canonical ASCII origin without a trailing slash, or null on invalid input. */
    public static String normalize(String raw, boolean debug) {
        return parse(raw, true, debug);
    }

    /** The trusted origin must already be the result of normalize(raw, buildIsDebug). */
    public static boolean sameOrigin(String origin, String url) {
        return origin != null && origin.equals(parse(url, false, DEBUG_ORIGIN.equals(origin)));
    }

    /** Only absolute HTTPS URLs can be sent to an external browser. */
    public static boolean external(String url) {
        return parse(url, false, false) != null;
    }

    private static String parse(String raw, boolean originOnly, boolean debug) {
        if (raw == null || UNSAFE.matcher(raw).find()) return null;
        try {
            URI uri = new URI(raw);
            String authority = uri.getRawAuthority();
            if (authority == null || authority.isEmpty() || authority.indexOf('@') >= 0
                    || authority.indexOf('%') >= 0) return null;
            if (originOnly && (uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !("".equals(uri.getRawPath()) || "/".equals(uri.getRawPath())))) return null;
            if (!"https".equalsIgnoreCase(uri.getScheme())) {
                return debug && "http".equals(uri.getScheme()) && "127.0.0.1:5378".equals(authority)
                        ? DEBUG_ORIGIN : null;
            }

            int colon = authority.indexOf(':');
            String host = colon < 0 ? authority : authority.substring(0, colon);
            int port = colon < 0 ? 443 : decimal(authority.substring(colon + 1), 65535);
            if (port < 1) return null;
            String ascii = asciiHost(host);
            return ascii == null ? null : "https://" + ascii + (port == 443 ? "" : ":" + port);
        } catch (URISyntaxException | IllegalArgumentException invalid) {
            return null;
        }
    }

    private static String asciiHost(String host) {
        String[] labels = host.split("\\.", -1);
        StringBuilder result = new StringBuilder();
        for (String label : labels) {
            if (label.isEmpty()) return null;
            String ascii = IDN.toASCII(label, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
            if (ascii.isEmpty() || ascii.length() > 63 || ascii.indexOf('.') >= 0) return null;
            // Do not let IDNA compatibility mappings silently select a different WebView host.
            String lower = label.toLowerCase(Locale.ROOT);
            if (!ascii.equals(lower)) {
                String normalized = Normalizer.normalize(lower, Normalizer.Form.NFC);
                if (!IDN.toUnicode(ascii).equals(normalized)) return null;
            }
            if (ascii.startsWith("xn--") && IDN.toUnicode(ascii).equals(ascii)) return null;
            if (result.length() > 0) result.append('.');
            result.append(ascii);
            if (result.length() > 253) return null;
        }
        // Browsers can reinterpret numbers, octal, hex or short forms as IPv4 addresses.
        String name = result.toString();
        if (NUMERIC_END.matcher(name.substring(name.lastIndexOf('.') + 1)).matches()) {
            if (labels.length != 4) return null;
            for (String label : labels) if (decimal(label, 255) < 0) return null;
        }
        return name;
    }

    private static int decimal(String value, int max) {
        if (value.isEmpty() || (value.length() > 1 && value.charAt(0) == '0')) return -1;
        int result = 0;
        for (int i = 0; i < value.length(); i++) {
            char digit = value.charAt(i);
            if (digit < '0' || digit > '9') return -1;
            result = result * 10 + (digit - '0');
            if (result > max) return -1;
        }
        return result;
    }
}
