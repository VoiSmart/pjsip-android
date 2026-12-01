package net.gotev.sipservice;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.pjsip.pjsua2.pjsip_inv_state;
import org.pjsip.pjsua2.pjsip_role_e;
import org.pjsip.pjsua2.pjsua_call_media_status;

/**
 * Tests for {@link SipCall#isEarlyMedia(int, int, int)}: when an outgoing call that is still
 * ringing already has audio (an 18x with SDP), so the app can send DTMF before the answer.
 */
public class SipCallEarlyMediaTest {

    private static final int EARLY = pjsip_inv_state.PJSIP_INV_STATE_EARLY;
    private static final int UAC = pjsip_role_e.PJSIP_ROLE_UAC;
    private static final int ACTIVE = pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE;

    @Test
    public void anOutgoingRingingCallWithActiveAudioHasEarlyMedia() {
        assertTrue(SipCall.isEarlyMedia(EARLY, UAC, ACTIVE));
    }

    @Test
    public void aRingingCallWithoutAudioHasNoEarlyMedia() {
        // 180, or an 18x without SDP: no stream yet
        assertFalse(SipCall.isEarlyMedia(EARLY, UAC, pjsua_call_media_status.PJSUA_CALL_MEDIA_NONE));
    }

    @Test
    public void anEarlyAnnouncementTheRemoteOnlySendsHasNoEarlyMedia() {
        // a=sendonly from the remote: our side is on remote hold, DTMF wouldn't go anywhere
        assertFalse(SipCall.isEarlyMedia(EARLY, UAC, pjsua_call_media_status.PJSUA_CALL_MEDIA_REMOTE_HOLD));
    }

    @Test
    public void anIncomingCallStillEarlyWithActiveAudioHasNoEarlyMedia() {
        // an incoming call answered with 2xx negotiates its SDP while still EARLY
        assertFalse(SipCall.isEarlyMedia(EARLY, pjsip_role_e.PJSIP_ROLE_UAS, ACTIVE));
    }

    @Test
    public void anAnsweredCallHasNoEarlyMedia() {
        assertFalse(SipCall.isEarlyMedia(pjsip_inv_state.PJSIP_INV_STATE_CONNECTING, UAC, ACTIVE));
        assertFalse(SipCall.isEarlyMedia(pjsip_inv_state.PJSIP_INV_STATE_CONFIRMED, UAC, ACTIVE));
    }
}
