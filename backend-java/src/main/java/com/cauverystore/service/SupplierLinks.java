package com.cauverystore.service;

import java.net.InetAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rules for supplier links and the hosts the store may fetch from on a supplier's behalf.
 *
 * Any wholesale site's single-product page can be queued. Ad-tracking tags (gclid, utm_* ...) are
 * removed, a home page is refused, and only public website names over https are accepted: never an
 * IP address, a private name or another port. The agents service applies the same rules again
 * before it reads a page.
 */
public final class SupplierLinks {

    private SupplierLinks() {}

    /** The suppliers the store started with; their links must be /products/ links. */
    static final Set<String> SHOPIFY_HOSTS = Set.of("deodap.in", "www.deodap.in", "baapstore.com", "www.baapstore.com");
    private static final Pattern HANDLE = Pattern.compile("/products/([A-Za-z0-9\\-_%.]+?)(?:\\.js|\\.json)?/?$");
    private static final Pattern TRACKING = Pattern.compile(
            "(?i)utm_.*|gclid|gclsrc|gad_source|gad_campaignid|gbraid|wbraid|dclid|fbclid|msclkid|yclid|"
                    + "igshid|mc_cid|mc_eid|_ga|_gl|_hsenc|_hsmi|srsltid|ref|ref_src|spm|scm|trk|si");
    private static final List<String> PRIVATE_SUFFIXES = List.of(".local", ".localhost", ".internal", ".lan", ".home", ".corp", ".intranet");
    private static final Set<String> SECOND_LEVEL = Set.of("co", "com", "net", "org", "gov", "ac", "edu", "firm", "gen", "ind", "res");
    private static final Pattern IP_LIKE = Pattern.compile("^[0-9.]+$|.*:.*");

    /** A clean link to one product page, or null if the link cannot be queued. */
    public static String normalise(String link) {
        try {
            URI u = URI.create(link.trim().replace(" ", "%20").replace("|", "%7C"));
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !scheme.equals("http")) return null;
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            if (!isPublicName(host) || u.getRawUserInfo() != null || (u.getPort() != -1 && u.getPort() != 443)) return null;
            String path = u.getRawPath() == null ? "" : u.getRawPath();

            if (SHOPIFY_HOSTS.contains(host)) {
                Matcher m = HANDLE.matcher(path);
                if (!m.find()) return null;
                return "https://" + host.replaceFirst("^www\\.", "") + "/products/" + m.group(1);
            }
            String query = cleanQuery(u.getRawQuery());
            if ((path.isEmpty() || path.equals("/")) && query.isEmpty()) return null;   // the home page
            return "https://" + host + (path.isEmpty() ? "/" : path) + (query.isEmpty() ? "" : "?" + query);
        } catch (Exception e) {
            return null;
        }
    }

    /** The query without ad-tracking tags, in its original order. */
    static String cleanQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) return "";
        StringJoiner out = new StringJoiner("&");
        for (String pair : rawQuery.split("&")) {
            if (pair.isEmpty()) continue;
            String key = URLDecoder.decode(pair.split("=", 2)[0], StandardCharsets.UTF_8);
            if (!TRACKING.matcher(key).matches()) out.add(pair);
        }
        return out.toString();
    }

    /** True for a public-looking website name: not an IP address, a single word or a private name. */
    static boolean isPublicName(String host) {
        if (host == null || host.isBlank() || !host.contains(".") || IP_LIKE.matcher(host).matches()) return false;
        if (host.equals("localhost")) return false;
        for (String s : PRIVATE_SUFFIXES) if (host.endsWith(s)) return false;
        return host.matches("[a-z0-9.-]+");
    }

    /** True only if every address the name points to is on the public internet. */
    static boolean resolvesPublic(String host) {
        try {
            InetAddress[] all = InetAddress.getAllByName(host);
            if (all.length == 0) return false;
            for (InetAddress a : all) {
                if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
                        || a.isMulticastAddress() || isCarrierOrUniqueLocal(a)) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isCarrierOrUniqueLocal(InetAddress a) {
        byte[] b = a.getAddress();
        if (b.length == 4) return (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64;   // 100.64.0.0/10
        return (b[0] & 0xfe) == 0xfc;                                              // fc00::/7
    }

    /** retailing.factori.com -> factori.com, shop.example.co.in -> example.co.in. */
    static String baseDomain(String host) {
        String[] p = (host == null ? "" : host.toLowerCase(Locale.ROOT)).split("\\.");
        if (p.length >= 3 && p[p.length - 1].length() == 2 && SECOND_LEVEL.contains(p[p.length - 2])) {
            return p[p.length - 3] + "." + p[p.length - 2] + "." + p[p.length - 1];
        }
        return p.length >= 2 ? p[p.length - 2] + "." + p[p.length - 1] : String.join(".", p);
    }

    /** The supplier's site name from a link: https://retailing.factori.com/p/1 -> "factori". */
    static String siteWord(String link) {
        try {
            String host = URI.create(link).getHost();
            return host == null ? "" : baseDomain(host).split("\\.")[0];
        } catch (Exception e) {
            return "";
        }
    }
}
