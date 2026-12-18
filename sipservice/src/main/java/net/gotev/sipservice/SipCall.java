package net.gotev.sipservice;

import android.media.ToneGenerator;
import android.view.Surface;

import org.pjsip.pjsua2.AudDevManager;
import org.pjsip.pjsua2.AudioMedia;
import org.pjsip.pjsua2.Call;
import org.pjsip.pjsua2.CallInfo;
import org.pjsip.pjsua2.CallMediaInfo;
import org.pjsip.pjsua2.CallOpParam;
import org.pjsip.pjsua2.CallSetting;
import org.pjsip.pjsua2.CallVidSetStreamParam;
import org.pjsip.pjsua2.Media;
import org.pjsip.pjsua2.MediaFmtChangedEvent;
import org.pjsip.pjsua2.OnCallMediaEventParam;
import org.pjsip.pjsua2.OnCallMediaStateParam;
import org.pjsip.pjsua2.OnCallStateParam;
import org.pjsip.pjsua2.OnCallTsxStateParam;
import org.pjsip.pjsua2.OnStreamDestroyedParam;
import org.pjsip.pjsua2.RtcpStreamStat;
import org.pjsip.pjsua2.SipHeader;
import org.pjsip.pjsua2.SipHeaderVector;
import org.pjsip.pjsua2.SipRxData;
import org.pjsip.pjsua2.StreamInfo;
import org.pjsip.pjsua2.StreamStat;
import org.pjsip.pjsua2.TsxStateEvent;
import org.pjsip.pjsua2.VideoPreview;
import org.pjsip.pjsua2.VideoPreviewOpParam;
import org.pjsip.pjsua2.VideoWindow;
import org.pjsip.pjsua2.VideoWindowHandle;
import org.pjsip.pjsua2.pjmedia_dir;
import org.pjsip.pjsua2.pjmedia_event_type;
import org.pjsip.pjsua2.pjmedia_rtcp_fb_type;
import org.pjsip.pjsua2.pjmedia_type;
import org.pjsip.pjsua2.pjsip_event_id_e;
import org.pjsip.pjsua2.pjsip_inv_state;
import org.pjsip.pjsua2.pjsip_role_e;
import org.pjsip.pjsua2.pjsip_status_code;
import org.pjsip.pjsua2.pjsua2;
import org.pjsip.pjsua2.pjsua_call_flag;
import org.pjsip.pjsua2.pjsua_call_media_status;
import org.pjsip.pjsua2.pjsua_call_vid_strm_op;
import org.pjsip.pjsua2.pjsua_vid_req_keyframe_method;

import java.util.regex.Pattern;

/**
 * Wrapper around PJSUA2 Call object.
 * @author gotev (Aleksandar Gotev)
 */
@SuppressWarnings("unused")
public class SipCall extends Call {

    private static final String LOG_TAG = SipCall.class.getSimpleName();

    // Matches the SIP cause code 200 inside an RFC 3326 Reason header value
    // (e.g. "cause=200"). \b prevents matching 2000, 2001, etc.
    private static final Pattern REASON_CAUSE_200 = Pattern.compile("cause\\s*=\\s*200\\b");

    private final SipAccount account;
    // Set when an incoming CANCEL carries a "Reason: SIP;cause=200" header,
    // meaning the call was answered on another device. Surfaced on the
    // DISCONNECTED state broadcast so the app can skip the missed-call notification.
    // volatile: written on the transaction worker thread (onCallTsxState) and read
    // on the call-state callback (onCallState); makes the visibility explicit.
    private volatile boolean completedElsewhere = false;
    private boolean localHold = false;
    private boolean localMute = false;
    private boolean localVideoMute = false;
    private long connectTimestamp = 0;
    private ToneGenerator toneGenerator;
    private boolean videoCall = false;
    private boolean videoConference = false;
    private boolean frontCamera = true;

    private VideoWindow mVideoWindow;
    private VideoPreview mVideoPreview;

    private StreamInfo streamInfo = null;
    private StreamStat streamStat = null;

    /**
     * Incoming call constructor.
     * @param account the account which own this call
     * @param callID the id of this call
     */
    public SipCall(SipAccount account, int callID) {
        super(account, callID);
        this.account = account;
        mVideoPreview = null;
        mVideoWindow = null;
    }

    /**
     * Outgoing call constructor.
     * @param account account which owns this call
     */
    public SipCall(SipAccount account) {
        super(account);
        this.account = account;
    }

    public int getCurrentState() {
        try {
            CallInfo info = getInfo();
            return info.getState();
        } catch (Exception exc) {
            Logger.error(getClass().getSimpleName(), "Error while getting call Info", exc);
            return pjsip_inv_state.PJSIP_INV_STATE_DISCONNECTED;
        }
    }

    @Override
    public void onCallState(OnCallStateParam prm) {
        try {
            CallInfo info = getInfo();
            int callID = info.getId();
            int callState = info.getState();
            int callStatus = pjsip_status_code.PJSIP_SC_NULL;

            /*
             * From: http://www.pjsip.org/docs/book-latest/html/call.html#call-disconnection
             *
             * Call disconnection event is a special event since once the callback that
             * reports this event returns, the call is no longer valid and any operations
             * invoked to the call object will raise error exception.
             * Thus, it is recommended to delete the call object inside the callback.
             */

            try {
                callStatus = info.getLastStatusCode();
                account.getService().setLastCallStatus(callStatus);
            } catch(Exception ex) {
                Logger.error(LOG_TAG, "Error while getting call status", ex);
            }

            if (callState == pjsip_inv_state.PJSIP_INV_STATE_DISCONNECTED) {
                account.getService().stopPjsipRingbackTone();
                stopVideoFeeds();
                account.removeCall(callID);
                if (connectTimestamp > 0 && streamInfo != null && streamStat != null) {
                    try {
                        sendCallStats(callID, info.getConnectDuration().getSec(), callStatus);
                    } catch (Exception ex) {
                        Logger.error(LOG_TAG, "Error while sending call stats", ex);
                        throw ex;
                    }
                }
            } else if (callState == pjsip_inv_state.PJSIP_INV_STATE_CONFIRMED) {
                account.getService().stopPjsipRingbackTone();
                connectTimestamp = System.currentTimeMillis();
                if (videoCall) {
                    setVideoMute(false);
                }

                // check whether the 183 has arrived or not
            } else if (callState == pjsip_inv_state.PJSIP_INV_STATE_EARLY) {
                int statusCode = info.getLastStatusCode();
                // check if 180 && call is outgoing (ROLE UAC)
                if (statusCode == pjsip_status_code.PJSIP_SC_RINGING && info.getRole() == pjsip_role_e.PJSIP_ROLE_UAC){
                    account.getService().startPjsipRingbackTone();
                    // check if 183
                } else if (statusCode == pjsip_status_code.PJSIP_SC_PROGRESS){
                    account.getService().stopPjsipRingbackTone();
                }
            }

            account.getService().getBroadcastEmitter()
                    .callState(account.getData().getIdUri(), callID, callState, callStatus, connectTimestamp, completedElsewhere);

            if (callState == pjsip_inv_state.PJSIP_INV_STATE_DISCONNECTED) {
                account.getService().setLastCallStatus(0);
                delete();
            }

        } catch (Exception exc) {
            Logger.error(LOG_TAG, "onCallState: error while getting call info", exc);
        }

    }

    /**
     * Transaction-level callback. We use it to inspect the raw incoming SIP
     * messages for a CANCEL carrying an RFC 3326 "Reason: SIP;cause=200" header,
     * which signals the call was answered on another device (shared/forked call
     * appearance). PJSIP does not expose this header through {@link CallInfo}, so
     * reading the raw message here is the only way to tell it apart from a genuine
     * missed call (both terminate the INVITE with 487 Request Terminated).
     * <p>
     * Heavily guarded: not every transaction event carries an incoming message,
     * the underlying objects are short-lived, and a failure here must never
     * disrupt normal call handling.
     */
    @Override
    public void onCallTsxState(OnCallTsxStateParam prm) {
        try {
            TsxStateEvent tsxState = prm.getE().getBody().getTsxState();
            // Only an incoming-message event carries readable rdata; for timer/
            // tx-msg/transport events there is no message to inspect, so we skip
            // them and avoid materializing the SIP message string needlessly.
            if (tsxState.getType() != pjsip_event_id_e.PJSIP_EVENT_RX_MSG) return;
            SipRxData rdata = tsxState.getSrc().getRdata();
            if (rdata == null) return;
            String wholeMsg = rdata.getWholeMsg();
            if (isCompletedElsewhere(wholeMsg)) {
                completedElsewhere = true;
                Logger.debug(LOG_TAG, "Incoming CANCEL with Reason cause=200 - call completed elsewhere");
            }
            // The PBX tells who the call is with now (e.g. after a transfer): pjsua keeps the
            // dialog's From/To as the remote info, so the app would show the previous party
            AssertedIdentity identity = AssertedIdentity.fromUpdate(wholeMsg);
            if (identity != null) {
                // No name or number in the log: it's uploaded with debug monitoring
                Logger.debug(LOG_TAG, "Incoming UPDATE asserting the remote party of call " + getId());
                account.getService().getBroadcastEmitter().remoteIdentityChanged(
                        account.getData().getIdUri(), getId(), identity.displayName, identity.remoteUri);
            }
        } catch (Exception ignored) {
            // Transaction events without an incoming message land here; nothing to do.
        }
    }

    /**
     * Returns true when {@code wholeMsg} is a SIP CANCEL request carrying an
     * RFC 3326 Reason header with the SIP protocol and {@code cause=200}
     * (e.g. {@code Reason: SIP;cause=200;text="Call completed elsewhere"}).
     * <p>
     * Matching is done on the SIP cause code only; the human-readable {@code text}
     * is intentionally ignored because it may be localized or differ between servers.
     * Package-private and static so it can be unit-tested without a live call.
     */
    static boolean isCompletedElsewhere(String wholeMsg) {
        if (wholeMsg == null || wholeMsg.isEmpty()) return false;

        String[] lines = wholeMsg.split("\\r?\\n");
        if (lines.length == 0) return false;

        // The first line is the request line; only an incoming CANCEL is relevant.
        final String cancel = "CANCEL";
        if (!lines[0].regionMatches(true, 0, cancel, 0, cancel.length())) {
            return false;
        }

        final String reasonHeader = "Reason:";
        for (String line : lines) {
            if (!line.regionMatches(true, 0, reasonHeader, 0, reasonHeader.length())) {
                continue;
            }
            // A single Reason header may carry multiple comma-separated reason-values.
            String value = line.substring(reasonHeader.length());
            for (String reason : value.split(",")) {
                String token = reason.trim().toLowerCase();
                if (token.startsWith("sip") && REASON_CAUSE_200.matcher(token).find()) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void onCallMediaState(OnCallMediaStateParam prm) {

        CallInfo info;
        try {
            info = getInfo();
        } catch (Exception exc) {
            Logger.error(LOG_TAG, "onCallMediaState: error while getting call info", exc);
            return;
        }

        boolean hasIncomingVideoWindow = false;
        for (int i = 0; i < info.getMedia().size(); i++) {
            Media media = getMedia(i);
            CallMediaInfo mediaInfo = info.getMedia().get(i);

            if (mediaInfo.getType() == pjmedia_type.PJMEDIA_TYPE_VIDEO
                    && mediaInfo.getVideoIncomingWindowId() != pjsua2.INVALID_ID) {
                hasIncomingVideoWindow = true;
            }

            if (mediaInfo.getType() == pjmedia_type.PJMEDIA_TYPE_AUDIO
                    && media != null
                    && mediaInfo.getStatus() == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE) {

                handleAudioMedia(media);

            } else if (mediaInfo.getType() == pjmedia_type.PJMEDIA_TYPE_VIDEO
                    && mediaInfo.getStatus() == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE
                    && mediaInfo.getVideoIncomingWindowId() != pjsua2.INVALID_ID) {

                handleVideoMedia(mediaInfo);
            }
        }

        // A renegotiation left no incoming video (e.g. an UPDATE making it inactive, or a local
        // hold): pjsua destroyed the window, and a later setIncomingVideoFeed on it would abort
        // the process on a pjmedia assert. Checked over all the lines: pjsua also lists the video
        // lines it disabled, without a window
        if (!hasIncomingVideoWindow) {
            releaseIncomingVideoWindow();
        }

        if (isInEarlyMedia(info)) {
            account.getService().getBroadcastEmitter().callMediaState(
                    account.getData().getIdUri(), getId(), MediaState.EARLY_MEDIA, true);
        }
    }

    /**
     * True when an outgoing call gets early media: it's still ringing (EARLY) and the audio of
     * an 18x with SDP is flowing both ways. Incoming calls are left out: one answered with 2xx
     * negotiates its SDP while still EARLY.
     */
    static boolean isEarlyMedia(int callState, int role, int audioStatus) {
        return callState == pjsip_inv_state.PJSIP_INV_STATE_EARLY
                && role == pjsip_role_e.PJSIP_ROLE_UAC
                && audioStatus == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE;
    }

    // The call's current state through isEarlyMedia; also read on a call status request, since
    // the event of a fast 18x can come before the app listens.
    boolean isInEarlyMedia(CallInfo info) {
        for (int i = 0; i < info.getMedia().size(); i++) {
            CallMediaInfo mediaInfo = info.getMedia().get(i);
            if (mediaInfo.getType() == pjmedia_type.PJMEDIA_TYPE_AUDIO) {
                return isEarlyMedia(info.getState(), info.getRole(), mediaInfo.getStatus());
            }
        }
        return false;
    }

    @Override
    public void onCallMediaEvent(OnCallMediaEventParam prm) {
        int evType = prm.getEv().getType();
        switch (evType) {
            case pjmedia_event_type.PJMEDIA_EVENT_FMT_CHANGED:
                try {
                    CallInfo callInfo = getInfo();
                    CallMediaInfo mediaInfo = callInfo.getMedia().get((int)prm.getMedIdx());
                    if (mediaInfo.getType() == pjmedia_type.PJMEDIA_TYPE_VIDEO &&
                            mediaInfo.getDir() == pjmedia_dir.PJMEDIA_DIR_DECODING) {
                        MediaFmtChangedEvent fmtEvent = prm.getEv().getData().getFmtChanged();
                        Logger.info(LOG_TAG, "Notify new video size");
                        account.getService().getBroadcastEmitter().videoSize(
                                (int) fmtEvent.getNewWidth(),
                                (int) fmtEvent.getNewHeight()
                        );
                    }
                } catch (Exception ex) {
                    Logger.error(LOG_TAG, "Unable to get video dimensions", ex);
                }
                break;
            case pjmedia_event_type.PJMEDIA_EVENT_RX_RTCP_FB:
                Logger.debug(LOG_TAG, "Keyframe request received");
                if (prm.getEv().getData() != null &&
                        prm.getEv().getData().getRtcpFb().getFbType() == pjmedia_rtcp_fb_type.PJMEDIA_RTCP_FB_NACK &&
                        prm.getEv().getData().getRtcpFb().getIsParamLengthZero()
                ) {
                    Logger.info(LOG_TAG, "Sending new keyframe");
                    sendKeyFrame();
                }
        }
        super.onCallMediaEvent(prm);
    }

    @Override
    public void onStreamDestroyed(OnStreamDestroyedParam prm) {
        long idx = prm.getStreamIdx();
        try {
            CallInfo callInfo = getInfo();
            if (getInfo().getMedia().get((int)idx).getType() == pjmedia_type.PJMEDIA_TYPE_AUDIO) {
                streamInfo = getStreamInfo(idx);
                streamStat = getStreamStat(idx);
            }
        } catch (Exception ex) {
            Logger.error(LOG_TAG, "onStreamDestroyed: error while getting call stats", ex);
        }
        super.onStreamDestroyed(prm);
    }

    /**
     * Get the total duration of the call.
     * @return the duration in milliseconds or 0 if the call is not connected.
     */
    public long getConnectTimestamp() {
        return connectTimestamp;
    }

    public void acceptIncomingCall() {
        CallOpParam param = new CallOpParam();
        param.setStatusCode(pjsip_status_code.PJSIP_SC_OK);
        setMediaParams(param);
        if (!videoCall) {
            CallSetting callSetting = param.getOpt();
            // callSetting.setFlag(pjsua_call_flag.PJSUA_CALL_INCLUDE_DISABLED_MEDIA);
        }
        try {
            answer(param);
        } catch (Exception exc) {
            Logger.error(LOG_TAG, "Failed to accept incoming call", exc);
        }
    }

    public void declineIncomingCall() {
        declineIncomingCall(pjsip_status_code.PJSIP_SC_DECLINE);
    }

    public void declineIncomingCall(int statusCode) {
        declineIncomingCall(statusCode, null);
    }

    /**
     * Declines the incoming call with {@code statusCode}. When {@code reason} isn't empty, the
     * response carries it in an RFC 3326 Reason header ({@code SIP;cause=<code>;text="<reason>"}),
     * so the server can tell why the call was declined. The status line keeps its standard phrase.
     */
    public void declineIncomingCall(int statusCode, String reason) {
        CallOpParam param = new CallOpParam();
        param.setStatusCode(statusCode);

        if (reason != null && !reason.isEmpty()) {
            SipHeader header = new SipHeader();
            header.setHName("Reason");
            header.setHValue(reasonHeaderValue(statusCode, reason));
            SipHeaderVector headers = new SipHeaderVector();
            headers.add(header);
            param.getTxOption().setHeaders(headers);
        }

        try {
            Logger.info(LOG_TAG, "Declining call with status code: " + statusCode
                    + (reason != null ? ", reason: " + reason : ""));
            answer(param);
        } catch (Exception exc) {
            Logger.error(LOG_TAG, "Failed to decline incoming call with code: " + statusCode, exc);
        }
    }

    // The text is a quoted-string: quotes and backslashes are escaped, and line breaks are
    // dropped so the text can't end the header and inject others
    static String reasonHeaderValue(int statusCode, String text) {
        String quoted = text.replaceAll("[\r\n]", "")
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
        return "SIP;cause=" + statusCode + ";text=\"" + quoted + "\"";
    }

    public void hangUpWithCode() {
        hangUpWithCode(pjsip_status_code.PJSIP_SC_OK);
    }

    public void hangUpWithCode(int statusCode) {
        CallOpParam param = new CallOpParam();
        param.setStatusCode(statusCode);

        try {
            Logger.info(LOG_TAG, "Terminating call with status code: " + statusCode);
            hangup(param);
        } catch (Exception exc) {
            Logger.error(LOG_TAG, "Failed to hangUp call with code: " + statusCode, exc);
        }
    }

    /**
     * Utility method to mute/unmute the device microphone during a call.
     * @param mute true to mute the microphone, false to un-mute it
     */
    public void setMute(boolean mute) {
        // return immediately if we are not changing the current state
        if (localMute == mute) return;

        CallInfo info;
        try {
            info = getInfo();
        } catch (Exception exc) {
            Logger.error(LOG_TAG, "setMute: error while getting call info", exc);
            return;
        }

        for (int i = 0; i < info.getMedia().size(); i++) {
            Media media = getMedia(i);
            CallMediaInfo mediaInfo = info.getMedia().get(i);

            if (mediaInfo.getType() == pjmedia_type.PJMEDIA_TYPE_AUDIO
                    && media != null
                    && mediaInfo.getStatus() == pjsua_call_media_status.PJSUA_CALL_MEDIA_ACTIVE) {
                AudioMedia audioMedia = AudioMedia.typecastFromMedia(media);

                // connect or disconnect the captured audio
                try {
                    AudDevManager mgr = account.getService().getAudDevManager();
                    if (mute) mgr.getCaptureDevMedia().stopTransmit(audioMedia);
                    else mgr.getCaptureDevMedia().startTransmit(audioMedia);
                    localMute = mute;
                    account.getService().getBroadcastEmitter().callMediaState(
                            account.getData().getIdUri(), getId(), MediaState.LOCAL_MUTE, localMute);
                } catch (Exception exc) {
                    Logger.error(LOG_TAG, "setMute: error while connecting audio media to sound device", exc);
                }
            }
        }
    }

    public boolean isLocalMute() {
        return localMute;
    }

    public void toggleMute() {
        setMute(!localMute);
    }

    /**
     * Utility method to transfer a call to a number in the same realm as the account to
     * which this call belongs to. If you want to transfer the call to a different realm, you
     * have to pass the full string in this format: sip:NUMBER@REALM. E.g. sip:200@mycompany.com
     * @param destination destination to which to transfer the call.
     * @throws Exception if an error occurs during the call transfer
     */
    public void transferTo(String destination) throws Exception {
        String transferString;

        if (destination.startsWith("sip:")) {
            transferString = "<" + destination + ">";
        } else {
            if ("*".equals(account.getData().getRealm())) {
                transferString = "<sip:" + destination + ">";
            } else {
                transferString = "<sip:" + destination + "@" + account.getData().getRealm() + ">";
            }
        }

        CallOpParam param = new CallOpParam();

        xfer(transferString, param);
    }

    public void setHold(boolean hold) {
        // return immediately if we are not changing the current state
        if (localHold == hold) return;

        CallOpParam param = new CallOpParam();

        try {
            if (hold) {
                Logger.debug(LOG_TAG, "holding call with ID " + getId());
                setHold(param);
            } else {
                // http://lists.pjsip.org/pipermail/pjsip_lists.pjsip.org/2015-March/018246.html
                Logger.debug(LOG_TAG, "un-holding call with ID " + getId());
                setMediaParams(param);
                CallSetting opt = param.getOpt();
                opt.setFlag(pjsua_call_flag.PJSUA_CALL_UNHOLD);
                reinvite(param);
            }
            localHold = hold;
            account.getService().getBroadcastEmitter().callMediaState(
                    account.getData().getIdUri(), getId(), MediaState.LOCAL_HOLD, localHold);
        } catch (Exception exc) {
            String operation = hold ? "hold" : "unhold";
            Logger.error(LOG_TAG, "Error while trying to " + operation + " call", exc);
        }
    }

    public void toggleHold() {
        setHold(!localHold);
    }

    public boolean isLocalHold() {
        return localHold;
    }

    // disable video programmatically
    @Override
    public void makeCall(String dst_uri, CallOpParam prm) throws java.lang.Exception {
        setMediaParams(prm);
        if (!videoCall) {
            CallSetting callSetting = prm.getOpt();
            // callSetting.setFlag(pjsua_call_flag.PJSUA_CALL_INCLUDE_DISABLED_MEDIA);
        }
        super.makeCall(dst_uri, prm);
    }

    private void handleAudioMedia(Media media) {
        AudioMedia audioMedia = AudioMedia.typecastFromMedia(media);

        // connect the call audio media to sound device
        try {
            AudDevManager audDevManager = account.getService().getAudDevManager();
            if (audioMedia != null) {
                try {
                    audioMedia.adjustRxLevel((float) 1.5);
                    audioMedia.adjustTxLevel((float) 1.5);
                } catch (Exception exc) {
                    Logger.error(LOG_TAG, "Error while adjusting levels", exc);
                }

                audioMedia.startTransmit(audDevManager.getPlaybackDevMedia());
                // The media is reconnected on every renegotiation (an UPDATE or re-INVITE with
                // SDP, e.g. a transfer, or the end of a hold): a muted call keeps its mic off
                if (!localMute) {
                    audDevManager.getCaptureDevMedia().startTransmit(audioMedia);
                }
            }
        } catch (Exception exc) {
            Logger.error(LOG_TAG, "Error while connecting audio media to sound device", exc);
        }
    }

    private void handleVideoMedia(CallMediaInfo mediaInfo) {
        if (mVideoWindow != null) {
            mVideoWindow.delete();
        }
        if (mVideoPreview != null) {
            mVideoPreview.delete();
        }
        if (!videoConference) {
            // Since 2.9 pjsip will not start capture device if autoTransmit is false
            // thus mediaInfo.getVideoCapDev() always returns -3 -> NULL
            // mVideoPreview = new VideoPreview(mediaInfo.getVideoCapDev());
            mVideoPreview = new VideoPreview(SipServiceConstants.FRONT_CAMERA_CAPTURE_DEVICE);
        }
        mVideoWindow = new VideoWindow(mediaInfo.getVideoIncomingWindowId());
    }

    private void releaseIncomingVideoWindow() {
        if (mVideoWindow != null) {
            mVideoWindow.delete();
            mVideoWindow = null;
        }
    }

    public VideoWindow getVideoWindow() {
        return mVideoWindow;
    }

    public void setVideoWindow(VideoWindow mVideoWindow) {
        this.mVideoWindow = mVideoWindow;
    }

    public VideoPreview getVideoPreview() {
        return mVideoPreview;
    }

    public void setVideoPreview(VideoPreview mVideoPreview) {
        this.mVideoPreview = mVideoPreview;
    }

    private void stopVideoFeeds() {
        stopIncomingVideoFeed();
        stopPreviewVideoFeed();
    }

    public void setIncomingVideoFeed(Surface surface) {
        if (mVideoWindow != null) {
            VideoWindowHandle videoWindowHandle = new VideoWindowHandle();
            videoWindowHandle.getHandle().setWindow(surface);
            try {
                mVideoWindow.setWindow(videoWindowHandle);
                account.getService().getBroadcastEmitter().videoSize(
                        (int) mVideoWindow.getInfo().getSize().getW(),
                        (int) mVideoWindow.getInfo().getSize().getH());

                // start video again if not mute
                setVideoMute(localVideoMute);
            } catch (Exception ex) {
                Logger.error(LOG_TAG, "Unable to setup Incoming Video Feed", ex);
            }
        }
    }

    public void startPreviewVideoFeed(Surface surface) {
        if (mVideoPreview != null) {
            VideoWindowHandle videoWindowHandle = new VideoWindowHandle();
            videoWindowHandle.getHandle().setWindow(surface);
            VideoPreviewOpParam videoPreviewOpParam = new VideoPreviewOpParam();
            videoPreviewOpParam.setWindow(videoWindowHandle);
            try {
                mVideoPreview.start(videoPreviewOpParam);
            } catch (Exception ex) {
                Logger.error(LOG_TAG, "Unable to start Video Preview", ex);
            }
        }
    }

    public void stopIncomingVideoFeed() {
        VideoWindow videoWindow = getVideoWindow();
        if (videoWindow != null) {
            try {
                videoWindow.delete();
            } catch (Exception ex) {
                Logger.error(LOG_TAG, "Unable to stop remote video feed", ex);
            }
        }
    }

    public void stopPreviewVideoFeed() {
        VideoPreview videoPreview = getVideoPreview();
        if (videoPreview != null) {
            try {
                videoPreview.stop();
            } catch (Exception ex) {
                Logger.error(LOG_TAG, "Unable to stop preview video feed", ex);
            }
        }
    }

    public boolean isVideoCall() {
        return videoCall;
    }

    public boolean isVideoConference() {
        return videoConference;
    }

    public void setVideoParams(boolean videoCall, boolean videoConference) {
        this.videoCall = videoCall;
        this.videoConference = videoConference;
    }

    private void setMediaParams(CallOpParam param) {
        CallSetting callSetting = param.getOpt();
        callSetting.setAudioCount(1);
        callSetting.setVideoCount(videoCall ? 1 : 0);
        callSetting.setTextCount(0);
        callSetting.setReqKeyframeMethod(pjsua_vid_req_keyframe_method.PJSUA_VID_REQ_KEYFRAME_RTCP_PLI);
    }

    public void setVideoMute(boolean videoMute) {
        try {
            vidSetStream(videoMute
                    ? pjsua_call_vid_strm_op.PJSUA_CALL_VID_STRM_STOP_TRANSMIT
                    : pjsua_call_vid_strm_op.PJSUA_CALL_VID_STRM_START_TRANSMIT,
                new CallVidSetStreamParam());
            localVideoMute = videoMute;
            account.getService().getBroadcastEmitter().callMediaState(
                    account.getData().getIdUri(), getId(), MediaState.LOCAL_VIDEO_MUTE, localVideoMute);
        } catch(Exception ex) {
            Logger.error(LOG_TAG, "Error while toggling video transmission", ex);
        }
    }

    public boolean isLocalVideoMute() {
        return localVideoMute;
    }

    public boolean isFrontCamera() {
        return frontCamera;
    }

    public void setFrontCamera(boolean frontCamera) {
        this.frontCamera = frontCamera;
    }

    private void sendKeyFrame() {
        try {
            vidSetStream(pjsua_call_vid_strm_op.PJSUA_CALL_VID_STRM_SEND_KEYFRAME, new CallVidSetStreamParam());
        } catch (Exception ex) {
            Logger.error(LOG_TAG, "Error sending keyframe", ex);
        }
    }

    private void sendCallStats(int callID, int duration, int callStatus) {
        String audioCodec = streamInfo.getCodecName().toLowerCase()+"_"+streamInfo.getCodecClockRate();

        RtcpStreamStat rxStat = streamStat.getRtcp().getRxStat();
        RtcpStreamStat txStat = streamStat.getRtcp().getTxStat();

        Jitter rxJitter = new Jitter(
                rxStat.getJitterUsec().getMax(),
                rxStat.getJitterUsec().getMean(),
                rxStat.getJitterUsec().getMin());

        Jitter txJitter = new Jitter(
                txStat.getJitterUsec().getMax(),
                txStat.getJitterUsec().getMean(),
                txStat.getJitterUsec().getMin());

        RtpStreamStats rx = new RtpStreamStats(
                (int)rxStat.getPkt(),
                (int)rxStat.getDiscard(),
                (int)rxStat.getLoss(),
                (int)rxStat.getReorder(),
                (int)rxStat.getDup(),
                rxJitter
        );

        RtpStreamStats tx = new RtpStreamStats(
                (int)txStat.getPkt(),
                (int)txStat.getDiscard(),
                (int)txStat.getLoss(),
                (int)txStat.getReorder(),
                (int)txStat.getDup(),
                txJitter
        );

        account.getService().getBroadcastEmitter().callStats(callID, duration, audioCodec, callStatus, rx, tx);
        streamInfo = null;
        streamStat = null;
    }
}
