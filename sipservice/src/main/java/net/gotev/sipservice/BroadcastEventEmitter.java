package net.gotev.sipservice;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Emits the sip service broadcast intents.
 * @author gotev (Aleksandar Gotev)
 */
public class BroadcastEventEmitter implements SipServiceConstants {

    public static String NAMESPACE = "com.voismart";

    private final Context mContext;

    /**
     * Enumeration of the broadcast actions
     */
    public enum BroadcastAction {
        REGISTRATION,
        INCOMING_CALL,
        CALL_STATE,
        CALL_MEDIA_STATE,
        OUTGOING_CALL,
        STACK_STATUS,
        CODEC_PRIORITIES,
        CODEC_PRIORITIES_SET_STATUS,
        MISSED_CALL,
        VIDEO_SIZE,
        CALL_STATS,
        CALL_RECONNECTION_STATE,
        SILENT_CALL_STATUS,
        NOTIFY_TLS_VERIFY_STATUS_FAILED,
        VOICEMAIL_WAITING,
        REMOTE_IDENTITY_CHANGED
    }

    public BroadcastEventEmitter(Context context) {
        mContext = context;
    }

    public static String getAction(BroadcastAction action) {
        return NAMESPACE + "." + action;
    }

    /**
     * Emit an incoming call broadcast intent.
     * @param accountID call's account IdUri
     * @param callID call ID number
     * @param displayName the display name of the remote party
     * @param remoteUri the IdUri of the remote party
     * @param isVideo whether the call has video or not
     */
    public void incomingCall(String accountID, int callID, String displayName, String remoteUri, boolean isVideo) {
        final Intent intent = new Intent();

        intent.setAction(getAction(BroadcastAction.INCOMING_CALL));
        intent.putExtra(PARAM_ACCOUNT_ID, accountID);
        intent.putExtra(PARAM_CALL_ID, callID);
        intent.putExtra(PARAM_DISPLAY_NAME, displayName);
        intent.putExtra(PARAM_REMOTE_URI, remoteUri);
        intent.putExtra(PARAM_IS_VIDEO, isVideo);
        intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);

        sendExplicitBroadcast(intent);
    }

    /**
     * Emit a registration state broadcast intent.
     * @param accountID account IdUri
     * @param registrationStateCode SIP registration status code
     */
    public void registrationState(String accountID, int registrationStateCode) {
        final Intent intent = new Intent();

        intent.setAction(getAction(BroadcastAction.REGISTRATION));
        intent.putExtra(PARAM_ACCOUNT_ID, accountID);
        intent.putExtra(PARAM_REGISTRATION_CODE, registrationStateCode);

        sendBroadcast(intent);
    }

    /**
     * Emit a call state broadcast intent.
     * @param accountID call's account IdUri
     * @param callID call ID number
     * @param callStateCode SIP call state code
     * @param callStateStatus SIP call state status
     * @param connectTimestamp call start timestamp
     */
    public synchronized void callState(String accountID, int callID, int callStateCode, int callStateStatus, long connectTimestamp) {
        // Backward-compatible overload: no "completed elsewhere" information available.
        callState(accountID, callID, callStateCode, callStateStatus, connectTimestamp, false);
    }

    /**
     * Emit a call state broadcast intent.
     * @param accountID call's account IdUri
     * @param callID call ID number
     * @param callStateCode SIP call state code
     * @param callStateStatus SIP call state status
     * @param connectTimestamp call start timestamp
     * @param completedElsewhere true if the call was answered on another device
     *                           (CANCEL carrying "Reason: SIP;cause=200")
     */
    public synchronized void callState(String accountID, int callID, int callStateCode, int callStateStatus, long connectTimestamp, boolean completedElsewhere) {
        final Intent intent = new Intent();

        intent.setAction(getAction(BroadcastAction.CALL_STATE));
        intent.putExtra(PARAM_ACCOUNT_ID, accountID);
        intent.putExtra(PARAM_CALL_ID, callID);
        intent.putExtra(PARAM_CALL_STATE, callStateCode);
        intent.putExtra(PARAM_CALL_STATUS, callStateStatus);
        intent.putExtra(PARAM_CONNECT_TIMESTAMP, connectTimestamp);
        intent.putExtra(PARAM_CALL_COMPLETED_ELSEWHERE, completedElsewhere);

        sendBroadcast(intent);
    }

    /**
     * Emit a call state broadcast intent.
     * @param accountID call's account IdUri
     * @param callID call ID number
     * @param state MediaState state updated
     * @param value call media state update value
     */
    public synchronized void callMediaState(String accountID, int callID, MediaState state, boolean value) {
        final Intent intent = new Intent()
            .setAction(getAction(BroadcastAction.CALL_MEDIA_STATE))
            .putExtra(PARAM_ACCOUNT_ID, accountID)
            .putExtra(PARAM_CALL_ID, callID)
            .putExtra(PARAM_MEDIA_STATE_KEY, state)
            .putExtra(PARAM_MEDIA_STATE_VALUE, value);
        sendBroadcast(intent);
    }

    /**
     * Emit the new remote party of a call, asserted by the PBX in an UPDATE (e.g. after a transfer).
     * @param accountID call's account IdUri
     * @param callID call ID number
     * @param displayName the asserted display name, empty when the PBX sent none
     * @param remoteUri the asserted {@code user@host}
     */
    public synchronized void remoteIdentityChanged(String accountID, int callID, String displayName, String remoteUri) {
        final Intent intent = new Intent()
            .setAction(getAction(BroadcastAction.REMOTE_IDENTITY_CHANGED))
            .putExtra(PARAM_ACCOUNT_ID, accountID)
            .putExtra(PARAM_CALL_ID, callID)
            .putExtra(PARAM_DISPLAY_NAME, displayName)
            .putExtra(PARAM_REMOTE_URI, remoteUri);
        sendBroadcast(intent);
    }

    public void outgoingCall(String accountID, int callID, String number, boolean isVideo, boolean isVideoConference, boolean isTransfer) {
        final Intent intent = new Intent()
            .setAction(getAction(BroadcastAction.OUTGOING_CALL))
            .putExtra(PARAM_ACCOUNT_ID, accountID)
            .putExtra(PARAM_CALL_ID, callID)
            .putExtra(PARAM_NUMBER, number)
            .putExtra(PARAM_IS_VIDEO, isVideo)
            .putExtra(PARAM_IS_VIDEO_CONF, isVideoConference)
            .putExtra(PARAM_IS_TRANSFER, isTransfer);
        sendExplicitBroadcast(intent);
    }

    public void stackStatus(boolean started) {
        final Intent intent = new Intent();

        intent.setAction(getAction(BroadcastAction.STACK_STATUS));
        intent.putExtra(PARAM_STACK_STARTED, started);

        sendBroadcast(intent);
    }

    public void codecPriorities(ArrayList<CodecPriority> codecPriorities) {
        final Intent intent = new Intent();

        intent.setAction(getAction(BroadcastAction.CODEC_PRIORITIES));
        intent.putParcelableArrayListExtra(PARAM_CODEC_PRIORITIES_LIST, codecPriorities);

        sendBroadcast(intent);
    }

    public void codecPrioritiesSetStatus(boolean success) {
        final Intent intent = new Intent();

        intent.setAction(getAction(BroadcastAction.CODEC_PRIORITIES_SET_STATUS));
        intent.putExtra(PARAM_SUCCESS, success);

        sendBroadcast(intent);
    }

    void missedCall(String displayName, String uri) {
        final Intent intent = new Intent();

        intent.setAction(getAction(BroadcastAction.MISSED_CALL));
        intent.putExtra(PARAM_DISPLAY_NAME, displayName);
        intent.putExtra(PARAM_REMOTE_URI, uri);

        sendExplicitBroadcast(intent);
    }

    void videoSize(int width, int height) {
        final Intent intent = new Intent();

        intent.setAction(getAction(BroadcastAction.VIDEO_SIZE));
        intent.putExtra(PARAM_INCOMING_VIDEO_WIDTH, width);
        intent.putExtra(PARAM_INCOMING_VIDEO_HEIGHT, height);

        sendBroadcast(intent);
    }

    void callStats(int callID, int duration, String audioCodec, int callStateStatus, RtpStreamStats rx, RtpStreamStats tx) {
        final Intent intent = new Intent()
            .setAction(getAction(BroadcastAction.CALL_STATS))
            .putExtra(PARAM_CALL_ID, callID)
            .putExtra(PARAM_CALL_STATS_DURATION, duration)
            .putExtra(PARAM_CALL_STATS_AUDIO_CODEC, audioCodec)
            .putExtra(PARAM_CALL_STATS_CALL_STATUS, callStateStatus)
            .putExtra(PARAM_CALL_STATS_RX_STREAM, rx)
            .putExtra(PARAM_CALL_STATS_TX_STREAM, tx);
        sendBroadcast(intent);
    }

    void callReconnectionState(CallReconnectionState state) {
        final Intent intent = new Intent();
        intent.setAction(getAction(BroadcastAction.CALL_RECONNECTION_STATE));
        intent.putExtra(PARAM_CALL_RECONNECTION_STATE, state);
        sendBroadcast(intent);
    }

    void silentCallStatus(boolean status, String number) {
        final Intent intent = new Intent();
        intent.setAction(getAction(BroadcastAction.SILENT_CALL_STATUS));
        intent.putExtra(PARAM_SILENT_CALL_STATUS, status);
        intent.putExtra(PARAM_NUMBER, number);
        sendExplicitBroadcast(intent);
    }

    void notifyTlsVerifyStatusFailed() {
        final Intent intent = new Intent();
        intent.setAction(getAction(BroadcastAction.NOTIFY_TLS_VERIFY_STATUS_FAILED));
        sendExplicitBroadcast(intent);
    }

    /**
     * Emit an unsolicited MWI (voicemail waiting) broadcast intent.
     *
     * @param status the parsed voice-message counts
     */
    void voicemailWaiting(VoicemailStatus status) {
        final Intent intent = new Intent();
        intent.setAction(getAction(BroadcastAction.VOICEMAIL_WAITING));
        intent.putExtra(PARAM_VOICEMAIL_STATUS, status);
        sendBroadcast(intent);
    }

    private void sendBroadcast(Intent intent) {
        intent.setPackage(mContext.getPackageName());
        mContext.sendBroadcast(intent);
    }

    private void sendExplicitBroadcast(Intent intent) {
        PackageManager pm=mContext.getPackageManager();
        List<ResolveInfo> matches=pm.queryBroadcastReceivers(intent, 0);

        for (ResolveInfo resolveInfo : matches) {
            ComponentName cn=
                    new ComponentName(resolveInfo.activityInfo.applicationInfo.packageName,
                            resolveInfo.activityInfo.name);

            intent.setComponent(cn);
            intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        }

        sendBroadcast(intent);
    }
}
