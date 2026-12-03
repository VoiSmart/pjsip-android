package net.gotev.sipservice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * Tests for {@link AssertedIdentity#fromUpdate(String)}: the new remote party a PBX asserts in
 * an UPDATE, e.g. after a transfer.
 */
public class AssertedIdentityTest {

    // An UPDATE as Orchestra sends it after a blind transfer (with SDP)
    private static String update(String... paiHeaders) {
        StringBuilder msg = new StringBuilder()
                .append("UPDATE sip:201@192.168.3.1:10675;transport=TCP;ob SIP/2.0\r\n")
                .append("Via: SIP/2.0/TCP 192.168.3.91;branch=z9hG4bK1\r\n")
                .append("From: <sip:200@example.com>;tag=a\r\n")
                .append("To: \"Luigi Pecchia\" <sip:201@example.com>;tag=b\r\n")
                .append("CSeq: 123517131 UPDATE\r\n");
        for (String pai : paiHeaders) {
            msg.append(pai).append("\r\n");
        }
        return msg.append("Content-Type: application/sdp\r\n")
                .append("\r\n")
                .append("v=0\r\n")
                .append("m=audio 31426 RTP/AVP 8 121\r\n")
                .toString();
    }

    private static void assertIdentity(String displayName, String remoteUri, AssertedIdentity identity) {
        assertNotNull(identity);
        assertEquals(displayName, identity.displayName);
        assertEquals(remoteUri, identity.remoteUri);
    }

    @Test
    public void anUpdateAssertingTheNewPartyGivesItsNameAndUri() {
        assertIdentity("Jon Snow", "203@192.168.3.91", AssertedIdentity.fromUpdate(
                update("P-Asserted-Identity: \"Jon Snow\" <sip:203@192.168.3.91>")));
    }

    @Test
    public void aNameWithoutQuotesIsKept() {
        assertIdentity("Jon Snow", "203@192.168.3.91", AssertedIdentity.fromUpdate(
                update("P-Asserted-Identity: Jon Snow <sip:203@192.168.3.91>")));
    }

    @Test
    public void anIdentityWithoutNameHasAnEmptyName() {
        assertIdentity("", "203@192.168.3.91", AssertedIdentity.fromUpdate(
                update("P-Asserted-Identity: <sip:203@192.168.3.91>")));
        assertIdentity("", "203@192.168.3.91", AssertedIdentity.fromUpdate(
                update("P-Asserted-Identity: sip:203@192.168.3.91")));
    }

    @Test
    public void anEscapedQuoteInTheNameIsUnescaped() {
        assertIdentity("Jon \"King\" Snow", "203@192.168.3.91", AssertedIdentity.fromUpdate(
                update("P-Asserted-Identity: \"Jon \\\"King\\\" Snow\" <sip:203@192.168.3.91>")));
    }

    @Test
    public void portAndParametersAreLeftOutOfTheUri() {
        assertIdentity("Jon Snow", "203@192.168.3.91", AssertedIdentity.fromUpdate(
                update("P-Asserted-Identity: \"Jon Snow\" <sip:203@192.168.3.91:5060;user=phone>")));
    }

    @Test
    public void aSipsIdentityIsRead() {
        assertIdentity("Jon Snow", "203@example.com", AssertedIdentity.fromUpdate(
                update("P-Asserted-Identity: \"Jon Snow\" <sips:203@example.com>")));
    }

    @Test
    public void theHeaderNameIsCaseInsensitive() {
        assertIdentity("Jon Snow", "203@192.168.3.91", AssertedIdentity.fromUpdate(
                update("p-asserted-identity: \"Jon Snow\" <sip:203@192.168.3.91>")));
    }

    @Test
    public void theFirstSipIdentityWinsOverTelAcrossHeaders() {
        assertIdentity("Jon Snow", "203@192.168.3.91", AssertedIdentity.fromUpdate(update(
                "P-Asserted-Identity: <tel:+390212345>",
                "P-Asserted-Identity: \"Jon Snow\" <sip:203@192.168.3.91>",
                "P-Asserted-Identity: \"Arya Stark\" <sip:204@192.168.3.91>")));
    }

    @Test
    public void theFirstSipIdentityWinsOverTelInOneHeader() {
        // RFC 3325 allows two comma-separated values; a comma in a quoted name isn't one
        assertIdentity("Snow, Jon", "203@192.168.3.91", AssertedIdentity.fromUpdate(update(
                "P-Asserted-Identity: <tel:+390212345>, \"Snow, Jon\" <sip:203@192.168.3.91>")));
    }

    @Test
    public void onlyATelIdentityGivesNothing() {
        assertNull(AssertedIdentity.fromUpdate(update("P-Asserted-Identity: <tel:+390212345>")));
    }

    @Test
    public void anIdentityWithoutUserGivesNothing() {
        assertNull(AssertedIdentity.fromUpdate(
                update("P-Asserted-Identity: \"PBX\" <sip:192.168.3.91>")));
    }

    @Test
    public void anUpdateWithoutIdentityGivesNothing() {
        assertNull(AssertedIdentity.fromUpdate(update()));
    }

    @Test
    public void anIdentityInTheBodyIsIgnored() {
        String msg = update() + "P-Asserted-Identity: \"Jon Snow\" <sip:203@192.168.3.91>\r\n";
        assertNull(AssertedIdentity.fromUpdate(msg));
    }

    @Test
    public void otherRequestsAndResponsesGiveNothing() {
        String pai = "P-Asserted-Identity: \"Jon Snow\" <sip:203@192.168.3.91>";
        // re-INVITE: out of scope for now
        assertNull(AssertedIdentity.fromUpdate(update(pai)
                .replaceFirst("^UPDATE sip:", "INVITE sip:")));
        // a response to our own UPDATE
        assertNull(AssertedIdentity.fromUpdate(update(pai)
                .replaceFirst("^UPDATE [^\r]*", "SIP/2.0 200 OK")));
    }

    @Test
    public void noMessageGivesNothing() {
        assertNull(AssertedIdentity.fromUpdate(null));
        assertNull(AssertedIdentity.fromUpdate(""));
    }
}
