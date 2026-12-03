package net.gotev.sipservice;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import java.util.ArrayList;

import static net.gotev.sipservice.ObfuscationHelper.getValue;

/**
 * Reference implementation to receive events emitted by the sip service.
 * @author gotev (Aleksandar Gotev)
 */
public class BroadcastEventReceiver extends BroadcastReceiver implements SipServiceConstants{

    private static final String LOG_TAG = "SipServiceBR";

    private Context receiverContext;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;

        //save context internally for convenience in subclasses, which can get it with
        //getReceiverContext method
        receiverContext = context;

        String action = intent.getAction();

        if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.REGISTRATION).equals(action)) {
            int stateCode = intent.getIntExtra(PARAM_REGISTRATION_CODE, -1);
            onRegistration(intent.getStringExtra(PARAM_ACCOUNT_ID), stateCode);

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.INCOMING_CALL).equals(action)) {
            onIncomingCall(intent.getStringExtra(PARAM_ACCOUNT_ID),
                    intent.getIntExtra(PARAM_CALL_ID, -1),
                    intent.getStringExtra(PARAM_DISPLAY_NAME),
                    intent.getStringExtra(PARAM_REMOTE_URI),
                    intent.getBooleanExtra(PARAM_IS_VIDEO, false));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.CALL_STATE).equals(action)) {
            int callState = intent.getIntExtra(PARAM_CALL_STATE, -1);
            int callStatus = intent.getIntExtra(PARAM_CALL_STATUS, -1);
            onCallState(intent.getStringExtra(PARAM_ACCOUNT_ID),
                        intent.getIntExtra(PARAM_CALL_ID, -1),
                        callState, callStatus,
                        intent.getLongExtra(PARAM_CONNECT_TIMESTAMP, -1),
                        intent.getBooleanExtra(PARAM_CALL_COMPLETED_ELSEWHERE, false));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.CALL_MEDIA_STATE).equals(action)) {
            onCallMediaState(intent.getStringExtra(PARAM_ACCOUNT_ID),
                    intent.getIntExtra(PARAM_CALL_ID, -1),
                    (MediaState) intent.getSerializableExtra(PARAM_MEDIA_STATE_KEY),
                    intent.getBooleanExtra(PARAM_MEDIA_STATE_VALUE, false));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.OUTGOING_CALL).equals(action)) {
            onOutgoingCall(intent.getStringExtra(PARAM_ACCOUNT_ID),
                    intent.getIntExtra(PARAM_CALL_ID, -1),
                    intent.getStringExtra(PARAM_NUMBER),
                    intent.getBooleanExtra(PARAM_IS_VIDEO, false),
                    intent.getBooleanExtra(PARAM_IS_VIDEO_CONF, false),
                    intent.getBooleanExtra(PARAM_IS_TRANSFER, false));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.STACK_STATUS).equals(action)) {
            onStackStatus(intent.getBooleanExtra(PARAM_STACK_STARTED, false));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.CODEC_PRIORITIES).equals(action)) {
            ArrayList<CodecPriority> codecList = intent.getParcelableArrayListExtra(PARAM_CODEC_PRIORITIES_LIST);
            onReceivedCodecPriorities(codecList);

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.CODEC_PRIORITIES_SET_STATUS).equals(action)) {
            onCodecPrioritiesSetStatus(intent.getBooleanExtra(PARAM_SUCCESS, false));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.MISSED_CALL).equals(action)) {
            onMissedCall(intent.getStringExtra(PARAM_DISPLAY_NAME),
                    intent.getStringExtra(PARAM_REMOTE_URI));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.VIDEO_SIZE).equals(action)) {
            onVideoSize(intent.getIntExtra(PARAM_INCOMING_VIDEO_WIDTH, H264_DEF_WIDTH),
                    intent.getIntExtra(PARAM_INCOMING_VIDEO_HEIGHT, H264_DEF_HEIGHT));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.CALL_STATS).equals(action)) {
            int callStatus = intent.getIntExtra(PARAM_CALL_STATUS, -1);
            onCallStats(
                intent.getIntExtra(PARAM_CALL_ID, -1),
                intent.getIntExtra(PARAM_CALL_STATS_DURATION, 0),
                intent.getStringExtra(PARAM_CALL_STATS_AUDIO_CODEC), callStatus,
                intent.getParcelableExtra(PARAM_CALL_STATS_RX_STREAM),
                intent.getParcelableExtra(PARAM_CALL_STATS_TX_STREAM));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.CALL_RECONNECTION_STATE).equals(action)) {
            onCallReconnectionState((CallReconnectionState) intent.getSerializableExtra(PARAM_CALL_RECONNECTION_STATE));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.SILENT_CALL_STATUS).equals(action)) {
            onSilentCallStatus(
                    intent.getBooleanExtra(PARAM_SILENT_CALL_STATUS, false),
                    intent.getStringExtra(PARAM_NUMBER)
            );

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.NOTIFY_TLS_VERIFY_STATUS_FAILED).equals(action)) {
            onTlsVerifyStatusFailed();

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.VOICEMAIL_WAITING).equals(action)) {
            onVoicemailWaiting(intent.getParcelableExtra(PARAM_VOICEMAIL_STATUS));

        } else if (BroadcastEventEmitter.getAction(BroadcastEventEmitter.BroadcastAction.REMOTE_IDENTITY_CHANGED).equals(action)) {
            onRemoteIdentityChanged(intent.getStringExtra(PARAM_ACCOUNT_ID),
                    intent.getIntExtra(PARAM_CALL_ID, -1),
                    intent.getStringExtra(PARAM_DISPLAY_NAME),
                    intent.getStringExtra(PARAM_REMOTE_URI));
        }
    }

    protected Context getReceiverContext() {
        return receiverContext;
    }

    /**
     * Register this broadcast receiver.
     * It's recommended to register the receiver in Activity's onResume method.
     *
     * @param context context in which to register this receiver
     */
    public void register(final Context context) {
        Logger.info(LOG_TAG, "Registering receiver: "+this+" from context: "+context);

        final IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.REGISTRATION));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.INCOMING_CALL));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.CALL_STATE));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.CALL_MEDIA_STATE));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.OUTGOING_CALL));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.STACK_STATUS));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.CODEC_PRIORITIES));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.CODEC_PRIORITIES_SET_STATUS));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.MISSED_CALL));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.VIDEO_SIZE));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.CALL_STATS));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.CALL_RECONNECTION_STATE));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.SILENT_CALL_STATUS));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.NOTIFY_TLS_VERIFY_STATUS_FAILED));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.VOICEMAIL_WAITING));
        intentFilter.addAction(BroadcastEventEmitter.getAction(
                BroadcastEventEmitter.BroadcastAction.REMOTE_IDENTITY_CHANGED));
        if (Build.VERSION.SDK_INT >= 34) {
            context.registerReceiver( this, intentFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver( this, intentFilter);
        }
    }

    /**
     * Unregister this broadcast receiver.
     * It's recommended to unregister the receiver in Activity's onPause method.
     *
     * @param context context in which to unregister this receiver
     */
    public void unregister(final Context context) {
        try {
            Logger.info(LOG_TAG, "Unregistering BER: " + this + " from context: " + context);
            context.unregisterReceiver(this);
        } catch (Exception e) {
            Logger.error(LOG_TAG, "Error while unregistering BER", e);
        }
    }

    public void onRegistration(String accountID, int registrationStateCode) {
        Logger.debug(LOG_TAG, "onRegistration - accountID: " + getValue(getReceiverContext(), accountID) +
                ", registrationStateCode: " + registrationStateCode);
    }

    public void onIncomingCall(String accountID, int callID, String displayName, String remoteUri, boolean isVideo) {
        Logger.debug(LOG_TAG, "onIncomingCall - accountID: " + getValue(getReceiverContext(), accountID) +
                ", callID: " + callID +
                ", displayName: " + getValue(getReceiverContext(), displayName) +
                ", remoteUri: " + getValue(getReceiverContext(), remoteUri));
    }

    public void onCallState(String accountID, int callID, int callStateCode, int callStatusCode, long connectTimestamp) {
        Logger.debug(LOG_TAG, "onCallState - accountID: " + getValue(getReceiverContext(), accountID) +
                ", callID: " + callID +
                ", callStateCode: " + callStateCode +
                ", callStatusCode: " + callStatusCode +
                ", connectTimestamp: " + connectTimestamp);
    }

    /**
     * Overload carrying the {@code completedElsewhere} flag (true when the incoming
     * call was canceled because it was answered on another device — CANCEL with
     * "Reason: SIP;cause=200"). This is the variant the dispatcher invokes; its
     * default implementation delegates to the legacy 5-argument
     * {@link #onCallState(String, int, int, int, long)} so existing subclasses that
     * only override the legacy callback keep receiving call-state updates unchanged.
     * Subclasses that need the flag override this overload instead.
     */
    public void onCallState(String accountID, int callID, int callStateCode, int callStatusCode, long connectTimestamp, boolean completedElsewhere) {
        onCallState(accountID, callID, callStateCode, callStatusCode, connectTimestamp);
    }

    public void onCallMediaState(String accountID, int callID, MediaState stateType, boolean stateValue) {
        Logger.debug(LOG_TAG, "onCallMediaState - accountID: " + getValue(getReceiverContext(), accountID) +
                ", callID: " + callID +
                ", mediaStateType: " + stateType.name() +
                ", mediaStateValue: " + stateValue);
    }

    public void onOutgoingCall(String accountID, int callID, String number, boolean isVideo, boolean isVideoConference, boolean isTransfer) {
        Logger.debug(LOG_TAG, "onOutgoingCall - accountID: " + getValue(getReceiverContext(), accountID) +
                ", callID: " + callID +
                ", number: " + getValue(getReceiverContext(), number));
    }

    public void onStackStatus(boolean started) {
        Logger.debug(LOG_TAG, "SIP service stack " + (started ? "started" : "stopped"));
    }

    public void onReceivedCodecPriorities(ArrayList<CodecPriority> codecPriorities) {
        Logger.debug(LOG_TAG, "Received codec priorities");
        for (CodecPriority codec : codecPriorities) {
            Logger.debug(LOG_TAG, codec.toString());
        }
    }

    public void onCodecPrioritiesSetStatus(boolean success) {
        Logger.debug(LOG_TAG, "Codec priorities " + (success ? "successfully set" : "set error"));
    }

    public void onMissedCall(String displayName, String uri) {
        Logger.debug(LOG_TAG, "Missed call from " + getValue(getReceiverContext(), displayName));
    }

    /**
     * The PBX asserted a new remote party for the call in an UPDATE (e.g. after a transfer).
     * @param displayName the asserted display name, empty when the PBX sent none
     * @param remoteUri the asserted {@code user@host}
     */
    public void onRemoteIdentityChanged(String accountID, int callID, String displayName, String remoteUri) {
        Logger.debug(LOG_TAG, "onRemoteIdentityChanged - accountID: " + getValue(getReceiverContext(), accountID) +
                ", callID: " + callID +
                ", remoteUri: " + getValue(getReceiverContext(), remoteUri));
    }

    protected void onVideoSize(int width, int height) {
        Logger.debug(LOG_TAG, "Video resolution " + width+"x"+height);
    }

    protected void onCallStats(int callID, int duration, String audioCodec, int callStatusCode, RtpStreamStats rx, RtpStreamStats tx) {
        Logger.debug(LOG_TAG, "Call Stats sent "+duration+" "+audioCodec);
    }

    protected void onCallReconnectionState(CallReconnectionState state) {
        Logger.debug(LOG_TAG, "Call reconnection state " + state.name());
    }

    protected void onSilentCallStatus(boolean success, String number) {
        Logger.debug(LOG_TAG,
                "Success: " + success + " for silent call: " + getValue(getReceiverContext(),
                        number));
    }

    protected void onTlsVerifyStatusFailed() {
        Logger.debug(LOG_TAG, "TlsVerifyStatusFailed");
    }

    /**
     * Unsolicited MWI NOTIFY received: [status] carries the parsed voice-message counts.
     */
    protected void onVoicemailWaiting(VoicemailStatus status) {
        Logger.debug(LOG_TAG, "onVoicemailWaiting - " + status);
    }
}
