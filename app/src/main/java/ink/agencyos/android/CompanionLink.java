package ink.agencyos.android;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** An in-memory navigation request, never a server selection or a login credential. */
final class CompanionLink {
    private static final String USB_ORIGIN = "http://127.0.0.1:5378";
    private static final String ID = "[A-Za-z0-9_-]{1,64}";
    private static final Pattern LINK = Pattern.compile(
            "agencyos://companion/v1#([0-9]{10})!(?:map|sheet|dice|clues|combat|keeper)!"
            + "(https?://[a-z0-9.-]+(?::[0-9]{1,5})?)!"
            + "(?:/(?:workspace/tables|coc/rooms)/" + ID + "|/field/" + ID + "(?:![a-f0-9]{32})?)");

    final String value;
    private final String origin;
    private final long issued;

    private CompanionLink(String value, String origin, long issued) {
        this.value = value;
        this.origin = origin;
        this.issued = issued;
    }

    static CompanionLink parse(String raw, boolean usb) {
        if (raw == null || raw.length() > 150) return null;
        Matcher match = LINK.matcher(raw);
        if (!match.matches()) return null;
        String origin = match.group(2);
        if (usb ? !USB_ORIGIN.equals(origin) : !origin.equals(OriginPolicy.normalize(origin, false))) return null;
        return new CompanionLink(raw, origin, Long.parseLong(match.group(1)));
    }

    boolean fresh(long nowSeconds) {
        long age = nowSeconds - issued;
        return age >= -30 && age < 300;
    }

    boolean matches(String selected) {
        return origin.equals(selected);
    }
}
