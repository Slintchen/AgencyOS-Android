package ink.agencyos.android;

/** Standalone Java 8 checks; no WebView, network, or Android runtime. */
public final class CompanionLinkTest {
    private static final String PREFIX = "agencyos://companion/v1#1798737400!";
    private static final String SITE = "https://example.org:8443";
    private static final String USB = "http://127.0.0.1:5378";
    private static final String BRANCH = "!1234567890abcdef1234567890abcdef";
    private static int checks;

    public static void main(String[] args) {
        String link = PREFIX + "map!" + SITE + "!/workspace/tables/t1";
        CompanionLink parsed = CompanionLink.parse(link, false);
        check(parsed != null && link.equals(parsed.value), "unchanged full URI");
        check(parsed.matches(SITE), "same server");
        check(!parsed.matches(null) && !parsed.matches("https://example.org")
                && !parsed.matches("https://other.org:8443"), "no server, different port or host");
        long issued = 1798737400L;
        check(!parsed.fresh(issued - 31) && parsed.fresh(issued - 30), "clock drift");
        check(parsed.fresh(issued) && parsed.fresh(issued + 299) && !parsed.fresh(issued + 300), "expiry");
        String local = link.replace(SITE, USB);
        check(CompanionLink.parse(local, true).matches(USB), "USB loopback");
        check(CompanionLink.parse(local, false) == null && CompanionLink.parse(link, true) == null, "package split");
        check(CompanionLink.parse(local.replace(":5378", ":5379"), true) == null, "USB port");

        for (String mode : new String[] {"map", "sheet", "dice", "clues", "combat", "keeper"}) {
            for (String path : new String[] {"/workspace/tables/t1", "/coc/rooms/A_b-1", "/field/room", "/field/room" + BRANCH}) {
                check(CompanionLink.parse(PREFIX + mode + "!" + SITE + "!" + path, false) != null, mode + path);
            }
        }
        String id = new String(new char[64]).replace('\0', 'x');
        String shortPath = PREFIX + "map!" + SITE + "!/field/";
        check(CompanionLink.parse(shortPath + id, false) != null, "64 character id");
        check(CompanionLink.parse(shortPath + id + "x", false) == null, "long id");
        String exact = shortPath + id.substring(0, 150 - shortPath.length() - BRANCH.length()) + BRANCH;
        check(exact.length() == 150 && CompanionLink.parse(exact, false) != null, "150 bytes");
        check(CompanionLink.parse(exact.replace("/field/", "/field/x"), false) == null, "151 bytes");

        for (String invalid : new String[] {null, "", SITE, link.replace("agencyos:", "https:"),
                link.replace("companion", "companion.example"), link.replace("/v1#", "/v1?redirect=#"),
                link.replace("/v1#", "/v2#"), link.replace("1798737400", "179873740"),
                link.replace("map!", "login!"), link.replace(SITE, "https://user:pass@example.org"),
                link.replace(SITE, "https://example.org:443"), link.replace(SITE, SITE + "/"),
                link.replace(SITE, "https://example.org:65536"), link.replace(SITE, "https://EXAMPLE.org"),
                link.replace("/workspace/tables/", "/api/"), link.replace("/t1", "/"),
                link + BRANCH, link + "?token=123", link + "#hash", link + "%20", link + "\n", link + "中",
                link + "'", link + "/extra", shortPath + "x!abcd", shortPath + "x" + BRANCH.toUpperCase()}) {
            check(CompanionLink.parse(invalid, false) == null, "rejected unexpected syntax: " + invalid);
        }
        System.out.println("CompanionLinkTest: " + checks + " checks passed");
    }

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }
}
