package net.gotev.sipservice;

import java.util.ArrayList;
import java.util.List;

/**
 * The remote party a received UPDATE asserts in its P-Asserted-Identity header (RFC 3325),
 * e.g. the new party after the PBX transferred the call. pjsua doesn't expose it: the
 * remote info of a call stays the dialog's From/To.
 */
final class AssertedIdentity {

    /** Display name, empty when the header has none. */
    final String displayName;
    /** {@code user@host} of the asserted sip/sips URI, without port and parameters. */
    final String remoteUri;

    AssertedIdentity(String displayName, String remoteUri) {
        this.displayName = displayName;
        this.remoteUri = remoteUri;
    }

    /**
     * The identity asserted by {@code wholeMsg} when it's an UPDATE request: the first
     * sip/sips P-Asserted-Identity with a user part. Null for anything else.
     */
    static AssertedIdentity fromUpdate(String wholeMsg) {
        if (wholeMsg == null || wholeMsg.isEmpty()) return null;

        String[] lines = wholeMsg.split("\\r?\\n");
        // The request line: only an UPDATE (re-INVITEs and responses are left out)
        if (!lines[0].regionMatches(true, 0, "UPDATE ", 0, 7)) return null;

        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            // An empty line ends the headers: what follows is the body
            if (line.isEmpty()) break;
            int colon = line.indexOf(':');
            if (colon < 0 || !line.substring(0, colon).trim().equalsIgnoreCase(HEADER)) continue;

            // RFC 3325 allows two values in one header (e.g. sip + tel)
            for (String value : splitValues(line.substring(colon + 1))) {
                AssertedIdentity identity = parseValue(value.trim());
                if (identity != null) return identity;
            }
        }
        return null;
    }

    private static final String HEADER = "P-Asserted-Identity";

    // Splits on the commas outside a quoted name and outside <...>
    private static List<String> splitValues(String header) {
        List<String> values = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean bracketed = false;
        for (int i = 0; i < header.length(); i++) {
            char c = header.charAt(i);
            if (quoted && c == '\\' && i + 1 < header.length()) {
                current.append(c).append(header.charAt(++i));
                continue;
            }
            if (c == '"' && !bracketed) quoted = !quoted;
            else if (c == '<' && !quoted) bracketed = true;
            else if (c == '>' && !quoted) bracketed = false;
            else if (c == ',' && !quoted && !bracketed) {
                values.add(current.toString());
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        values.add(current.toString());
        return values;
    }

    // name-addr ("Name" <uri>, Name <uri>) or addr-spec (uri)
    private static AssertedIdentity parseValue(String value) {
        String displayName = "";
        String rest = value;
        if (value.startsWith("\"")) {
            StringBuilder name = new StringBuilder();
            int i = 1;
            for (; i < value.length() && value.charAt(i) != '"'; i++) {
                char c = value.charAt(i);
                if (c == '\\' && i + 1 < value.length()) c = value.charAt(++i);
                name.append(c);
            }
            if (i >= value.length()) return null;
            displayName = name.toString();
            rest = value.substring(i + 1);
        }

        String uri;
        int open = rest.indexOf('<');
        if (open >= 0) {
            int close = rest.indexOf('>', open);
            if (close < 0) return null;
            if (displayName.isEmpty()) displayName = rest.substring(0, open).trim();
            uri = rest.substring(open + 1, close);
        } else {
            // addr-spec: what follows ';' are header parameters
            int semicolon = rest.indexOf(';');
            uri = (semicolon >= 0 ? rest.substring(0, semicolon) : rest).trim();
        }
        return fromSipUri(displayName, uri);
    }

    // user@host of a sip/sips URI with a user part, without port, parameters and headers
    private static AssertedIdentity fromSipUri(String displayName, String uri) {
        int colon = uri.indexOf(':');
        if (colon < 0) return null;
        String scheme = uri.substring(0, colon);
        if (!scheme.equalsIgnoreCase("sip") && !scheme.equalsIgnoreCase("sips")) return null;

        String rest = uri.substring(colon + 1);
        int end = indexOfAny(rest, ';', '?');
        if (end >= 0) rest = rest.substring(0, end);
        int at = rest.indexOf('@');
        if (at <= 0) return null;

        String user = rest.substring(0, at);
        int password = user.indexOf(':');
        if (password >= 0) user = user.substring(0, password);
        if (user.isEmpty()) return null;

        String host = rest.substring(at + 1);
        if (host.startsWith("[")) {
            int bracket = host.indexOf(']');
            if (bracket >= 0) host = host.substring(0, bracket + 1);
        } else {
            int port = host.indexOf(':');
            if (port >= 0) host = host.substring(0, port);
        }
        if (host.isEmpty()) return null;

        return new AssertedIdentity(displayName, user + "@" + host);
    }

    private static int indexOfAny(String s, char a, char b) {
        int ia = s.indexOf(a);
        int ib = s.indexOf(b);
        if (ia < 0) return ib;
        if (ib < 0) return ia;
        return Math.min(ia, ib);
    }
}
