package ink.agencyos.android;

/** Standalone Java 8 checks: no Android runtime, external dependencies or network. */
public final class OriginPolicyTest {
    private static int checks;

    public static void main(String[] args) {
        String site = "https://example.org";
        String loopback = "http://127.0.0.1:5378";
        String idn = "https://xn--fsqu00a.xn--0zwm56d";
        check(site.equals(OriginPolicy.normalize("HTTPS://EXAMPLE.org:443/", false)), "canonical HTTPS");
        check(site.equals(OriginPolicy.normalize(site, true)), "HTTPS in debug");
        check(idn.equals(OriginPolicy.normalize("https://例子.测试/", false)), "IDN");
        check(idn.equals(OriginPolicy.normalize(idn, false)), "ASCII IDN");
        for (String origin : new String[] {"https://192.168.1.1:8443", "https://localhost:1",
                "https://my-server.example:65535", "https://127.0.0.1:5378"}) {
            check(origin.equals(OriginPolicy.normalize(origin + "/", false)), origin);
            check(OriginPolicy.sameOrigin(origin, origin + "/tables?room=42#now"), origin);
        }
        check(loopback.equals(OriginPolicy.normalize(loopback, true)), "debug");
        check(loopback.equals(OriginPolicy.normalize(loopback + "/", true)), "debug slash");
        check(OriginPolicy.normalize(loopback, false) == null, "release HTTP");
        check(OriginPolicy.sameOrigin(loopback, loopback + "/table/7"), "debug path");
        check(!OriginPolicy.external(loopback), "no external debug HTTP");
        check(!OriginPolicy.sameOrigin(site, loopback), "release to debug");
        check(!OriginPolicy.sameOrigin(loopback, "https://127.0.0.1:5378"), "scheme mismatch");
        check(!OriginPolicy.sameOrigin(null, null), "null origin");
        check(OriginPolicy.sameOrigin(site, "HTTPS://EXAMPLE.ORG:443/a?b=%20#c"), "default port");
        check(OriginPolicy.sameOrigin(idn, "https://例子.测试/房间"), "IDN path");
        check(OriginPolicy.external("https://例子.测试/a?b=2#c"), "external IDN");
        for (String suffix : new String[] {"?", "#", "/?x=1", "/#fragment", "/table", "//", "/../"}) {
            check(OriginPolicy.normalize(site + suffix, false) == null, "origin only " + suffix);
            check(OriginPolicy.sameOrigin(site, site + suffix), "same origin " + suffix);
            check(OriginPolicy.external(site + suffix), "HTTPS link " + suffix);
        }
        for (String other : new String[] {"https://sub.example.org", "https://example.org.other",
                "https://example.org:8443/path", "https://other.org/?next=https://example.org"}) {
            check(!OriginPolicy.sameOrigin(site, other), "different origin " + other);
            check(OriginPolicy.external(other), "allowed external " + other);
        }
        for (String invalid : new String[] {null, "", " ", "/relative", "//example.org", "https:example.org",
                "https:///example.org", "https:////example.org", "file:///table", "javascript:void(0)",
                "http://example.org", "http://127.0.0.1", "http://localhost:5378", "http://127.0.0.1:5379",
                "http://127.0.0.1:05378", "http://127.1:5378", "http://127.0.0.1:5378.example.org",
                "https://user:pass@example.org", "https://@example.org", "https://example.org@other.org",
                "https://example.org\\other", "https://example.org/a\\b", "https://example.org/%5Cfoo",
                "https://example.org/%0a", "https://example.org/%zz", "https://ex%61mple.org",
                "https://example.org ", " https://example.org", "https://example.org/\n", "https://example.org/\u202e",
                "https://example.org:", "https://example.org:0", "https://example.org:-1", "https://example.org:+1",
                "https://example.org:0443", "https://example.org:65536", "https://example.org:99999999999",
                "https://example.org:443:443", "https://example.org:４４３", "https://[::1]", "https://.org",
                "https://example.org.", "https://a..org", "https://-a.org", "https://a-.org", "https://a_b.org",
                "https://ſite.example", "https://faß.example", "https://example。org", "https://ｅxample.org",
                "https://example\u200b.org", "https://xn--a.example",
                "https://256.1.1.1", "https://127.0.1", "https://0177.0.0.1", "https://0x7f.0.0.1",
                "https://2130706433", "https://0x7f000001", "https://example.1"}) {
            check(OriginPolicy.normalize(invalid, true) == null, "invalid server: " + invalid);
            check(!OriginPolicy.sameOrigin(site, invalid), "invalid navigation: " + invalid);
            check(!OriginPolicy.external(invalid), "invalid link: " + invalid);
        }
        System.out.println("OriginPolicyTest: " + checks + " checks passed");
    }

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }
}
