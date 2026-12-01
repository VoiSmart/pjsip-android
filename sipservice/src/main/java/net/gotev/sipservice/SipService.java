package net.gotev.sipservice;

import static net.gotev.sipservice.ObfuscationHelper.getValue;
import static net.gotev.sipservice.SipServiceCommand.AGENT_NAME;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.view.Surface;

import org.pjsip.pjsua2.AudDevManager;
import org.pjsip.pjsua2.AudioMedia;
import org.pjsip.pjsua2.CallInfo;
import org.pjsip.pjsua2.CallOpParam;
import org.pjsip.pjsua2.CallVidSetStreamParam;
import org.pjsip.pjsua2.CodecInfo;
import org.pjsip.pjsua2.CodecInfoVector2;
import org.pjsip.pjsua2.EpConfig;
import org.pjsip.pjsua2.IpChangeParam;
import org.pjsip.pjsua2.StringVector;
import org.pjsip.pjsua2.ToneDesc;
import org.pjsip.pjsua2.ToneDescVector;
import org.pjsip.pjsua2.ToneGenerator;
import org.pjsip.pjsua2.TransportConfig;
import org.pjsip.pjsua2.VidDevManager;
import org.pjsip.pjsua2.pj_qos_type;
import org.pjsip.pjsua2.pjmedia_orient;
import org.pjsip.pjsua2.pjsip_inv_state;
import org.pjsip.pjsua2.pjsip_status_code;
import org.pjsip.pjsua2.pjsip_transport_type_e;
import org.pjsip.pjsua2.pjsua_call_vid_strm_op;
import org.pjsip.pjsua2.pjsua_destroy_flag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sip Service.
 * @author gotev (Aleksandar Gotev)
 */
public class SipService extends BackgroundService implements SipServiceConstants {

    private static final String TAG = SipService.class.getSimpleName();

    private List<SipAccountData> mConfiguredAccounts = new ArrayList<>();
    private SipAccountData mConfiguredGuestAccount;
    private static final ConcurrentHashMap<String, SipAccount> mActiveSipAccounts = new ConcurrentHashMap<>();
    private BroadcastEventEmitter mBroadcastEmitter;
    private SipEndpoint mEndpoint;

    public SharedPreferencesHelper getSharedPreferencesHelper() {
        return mSharedPreferencesHelper;
    }

    private SharedPreferencesHelper mSharedPreferencesHelper;
    private static volatile boolean mStarted;
    // DNS SRV resolution in effect for the running stack: requested and the device DNS is usable
    // by PJSIP. Decided once per start, because the nameserver can only be set before libInit;
    // the account URIs follow it, so the two can never disagree.
    private volatile boolean mSrvActive;
    private int callStatus;

    private ToneGenerator pjsipLocalRingbackGenerator;
    private AudioMedia speakerAudioMedia; // Represents the physical speaker output
    private boolean isPjsipRingbackPlaying = false; // To track state

    /***   Service Lifecycle Callbacks    ***/

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();

        enqueueJob(() -> {
            Logger.debug(TAG, "Creating SipService with priority: " + Thread.currentThread().getPriority());

            loadNativeLibraries();
            mSharedPreferencesHelper = SharedPreferencesHelper.getInstance(SipService.this);
            mBroadcastEmitter = new BroadcastEventEmitter(SipService.this);
            loadConfiguredAccounts();
            addAllConfiguredAccounts();

            Logger.debug(TAG, "SipService created!");
        });
    }

    @Override
    public int onStartCommand(final Intent intent, int flags, int startId) {
        enqueueJob(() -> {
            if (intent == null) return;

            // Almost every handler below reaches into pjsua2. Assert once, up front,
            // that this thread is known to pjlib — the check is a cheap no-op after the
            // first time, and skipping it is fatal rather than merely wrong.
            registerSipThreadIfNeeded();

            String action = intent.getAction();

            if (action == null) return;

            switch(action) {
                case ACTION_SET_ACCOUNT:
                    handleSetAccount(intent);
                    break;
                case ACTION_REMOVE_ACCOUNT:
                    handleRemoveAccount(intent);
                    break;
                case ACTION_RESTART_SIP_STACK:
                    handleRestartSipStack();
                    break;
                case ACTION_MAKE_CALL:
                    handleMakeCall(intent);
                    break;
                case ACTION_HANG_UP_CALL:
                    handleHangUpCall(intent);
                    break;
                case ACTION_HANG_UP_CALLS:
                    handleHangUpActiveCalls(intent);
                    break;
                case ACTION_HOLD_CALLS:
                    handleHoldActiveCalls(intent);
                    break;
                case ACTION_GET_CALL_STATUS:
                    handleGetCallStatus(intent);
                    break;
                case ACTION_SEND_DTMF:
                    handleSendDTMF(intent);
                    break;
                case ACTION_ACCEPT_INCOMING_CALL:
                    handleAcceptIncomingCall(intent);
                    break;
                case ACTION_DECLINE_INCOMING_CALL:
                    handleDeclineIncomingCall(intent);
                    break;
                case ACTION_SET_HOLD:
                    handleSetCallHold(intent);
                    break;
                case ACTION_TOGGLE_HOLD:
                    handleToggleCallHold(intent);
                    break;
                case ACTION_SET_MUTE:
                    handleSetCallMute(intent);
                    break;
                case ACTION_TOGGLE_MUTE:
                    handleToggleCallMute(intent);
                    break;
                case ACTION_TRANSFER_CALL:
                    handleTransferCall(intent);
                    break;
                case ACTION_ATTENDED_TRANSFER_CALL:
                    handleAttendedTransferCall(intent);
                    break;
                case ACTION_GET_CODEC_PRIORITIES:
                    handleGetCodecPriorities();
                    break;
                case ACTION_SET_CODEC_PRIORITIES:
                    handleSetCodecPriorities(intent);
                    break;
                case ACTION_GET_REGISTRATION_STATUS:
                    handleGetRegistrationStatus(intent);
                    break;
                case ACTION_REFRESH_REGISTRATION:
                    handleRefreshRegistration(intent);
                    break;
                case ACTION_SET_DND:
                    handleSetDND(intent);
                    break;
                case ACTION_SET_INCOMING_VIDEO:
                    handleSetIncomingVideoFeed(intent);
                    break;
                case ACTION_SET_SELF_VIDEO_ORIENTATION:
                    handleSetSelfVideoOrientation(intent);
                    break;
                case ACTION_SET_VIDEO_MUTE:
                    handleSetVideoMute(intent);
                    break;
                case ACTION_START_VIDEO_PREVIEW:
                    handleStartVideoPreview(intent);
                    break;
                case ACTION_STOP_VIDEO_PREVIEW:
                    handleStopVideoPreview(intent);
                    break;
                case ACTION_SWITCH_VIDEO_CAPTURE_DEVICE:
                    handleSwitchVideoCaptureDevice(intent);
                    break;
                case ACTION_MAKE_DIRECT_CALL:
                    handleMakeDirectCall(intent);
                    break;
                case ACTION_RECONNECT_CALL:
                    handleReconnectCall();
                    break;
                case ACTION_MAKE_SILENT_CALL:
                    handleMakeSilentCall(intent);
                    break;
                default: break;
            }

            if (mConfiguredAccounts.isEmpty() && mConfiguredGuestAccount == null) {
                Logger.debug(TAG, "No more configured accounts. Shutting down service");
                stopSelf();
            }
        });

        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        enqueueJob(() -> {
            Logger.debug(TAG, "Destroying SipService");
            registerSipThreadIfNeeded();
            stopStack();
            // Released here, at the end of teardown, rather than in onDestroy() itself:
            // onDestroy() returns as soon as it has posted this job, so releasing there
            // let the device suspend part-way through libDestroy() — stalling a teardown
            // that the next service start is queued behind.
            //
            // Not released on the restart path (handleRestartSipStack also calls
            // stopStack), which is why this lives here and not inside stopStack().
            // If the process is killed outright this never runs, but PowerManagerService
            // drops the lock when the owning process dies, so nothing leaks.
            releaseWakeLock();
        });
        super.onDestroy();
    }

    /***   Sip Calls Management    ***/

    private SipCall getCall(String accountID, int callID) {
        SipAccount account = mActiveSipAccounts.get(accountID);

        if (account == null) return null;
        SipCall sipCall = account.getCall(callID);
        if (sipCall != null) {
            return sipCall;
        } else {
            notifyCallDisconnected(accountID, callID);
            return null;
        }
    }

    private void notifyCallDisconnected(String accountID, int callID) {
        mBroadcastEmitter.callState(accountID, callID,
                pjsip_inv_state.PJSIP_INV_STATE_DISCONNECTED,
                callStatus, 0);
    }

    private void handleGetCallStatus(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            int callStatusCode = callStatus;
            boolean earlyMedia = false;
            try {
                CallInfo info = sipCall.getInfo();
                callStatusCode = info.getLastStatusCode();
                earlyMedia = sipCall.isInEarlyMedia(info);
            } catch (Exception ex) {
                ex.printStackTrace();
            }

            mBroadcastEmitter.callState(accountID, callID, sipCall.getCurrentState(), callStatusCode, sipCall.getConnectTimestamp());
            // An 18x with SDP can come before the app listens (makeCall runs before it starts):
            // the status request is its way to catch up
            if (earlyMedia) {
                mBroadcastEmitter.callMediaState(accountID, callID, MediaState.EARLY_MEDIA, true);
            }
        }
    }

    private void handleSendDTMF(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);
        String dtmf = intent.getStringExtra(PARAM_DTMF);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
             try {
                sipCall.dialDtmf(dtmf);
            } catch (Exception exc) {
                 // DTMF digits can carry PINs / calling-card numbers / IVR passwords — mask them
                 Logger.error(TAG,
                         "Error while dialing dtmf: " + getValue(getApplicationContext(), dtmf) + ". AccountID: "
                         + getValue(getApplicationContext(), accountID) + ", CallID: " + callID);
             }
        }
    }

    private void handleAcceptIncomingCall(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            boolean isVideo = intent.getBooleanExtra(PARAM_IS_VIDEO, false);
            try {
                sipCall.setVideoParams(isVideo, false);
                sipCall.acceptIncomingCall();
            } catch (Exception exc) {
                Logger.error(TAG, "Error while accepting incoming call. AccountID: "
                        + getValue(getApplicationContext(), accountID) + ", CallID: " + callID);
            }
        }
    }

    private void handleSetCallHold(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            boolean hold = intent.getBooleanExtra(PARAM_HOLD, false);
            try {
                sipCall.setHold(hold);
            } catch (Exception exc) {
                Logger.error(TAG, "Error while setting hold. AccountID: "
                        + getValue(getApplicationContext(), accountID) + ", CallID: " + callID);
            }
        }
    }

    private void handleToggleCallHold(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            try {
                sipCall.toggleHold();
            } catch (Exception exc) {
                Logger.error(TAG, "Error while toggling hold. AccountID: "
                        + getValue(getApplicationContext(), accountID) + ", CallID: " + callID);
            }
        }
    }

    private void handleSetCallMute(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            boolean mute = intent.getBooleanExtra(PARAM_MUTE, false);
            try {
                sipCall.setMute(mute);
            } catch (Exception exc) {
                Logger.error(TAG, "Error while setting mute. AccountID: "
                        + getValue(getApplicationContext(), accountID) + ", CallID: " + callID);
            }
        }
    }

    private void handleToggleCallMute(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            try {
                sipCall.toggleMute();
            } catch (Exception exc) {
                Logger.error(TAG, "Error while toggling mute. AccountID: "
                        + getValue(getApplicationContext(), accountID) + ", CallID: " + callID);
            }
        }
    }

    private void handleDeclineIncomingCall(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);
        int hangupStatus = intent.getIntExtra(PARAM_HANGUP_STATUS, pjsip_status_code.PJSIP_SC_DECLINE);
        String reason = intent.getStringExtra(PARAM_DECLINE_REASON);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            try {
                sipCall.declineIncomingCall(hangupStatus, reason);
            } catch (Exception exc) {
                Logger.error(TAG, "Error while declining incoming call. AccountID: "
                        + getValue(getApplicationContext(), accountID) + ", CallID: " + callID);
            }
        }
    }

    private void handleHangUpCall(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);
        int hangupStatus = intent.getIntExtra(PARAM_HANGUP_STATUS, pjsip_status_code.PJSIP_SC_OK);

        try {
            hangupCall(accountID, callID, hangupStatus);
        } catch (Exception exc) {
            Logger.error(TAG, "Error while hanging up call", exc);
            notifyCallDisconnected(accountID, callID);
        }
    }

    private void handleHangUpActiveCalls(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);

        SipAccount account = mActiveSipAccounts.get(accountID);
        if (account == null) return;

        Set<Integer> activeCallIDs = account.getCallIDs();

        if (activeCallIDs == null || activeCallIDs.isEmpty()) return;

        for (int callID : activeCallIDs) {
            try {
                hangupCall(accountID, callID, pjsip_status_code.PJSIP_SC_OK);
            } catch (Exception exc) {
                Logger.error(TAG, "Error while hanging up call", exc);
                notifyCallDisconnected(accountID, callID);
            }
        }
    }

    private void hangupCall(String accountID, int callID, int statusCode) {
        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            sipCall.hangUpWithCode();
        }
    }

    private void handleHoldActiveCalls(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);

        SipAccount account = mActiveSipAccounts.get(accountID);
        if (account == null) return;

        Set<Integer> activeCallIDs = account.getCallIDs();

        if (activeCallIDs == null || activeCallIDs.isEmpty()) return;

        for (int callID : activeCallIDs) {
            try {
                SipCall sipCall = getCall(accountID, callID);
                if (sipCall != null) {
                    sipCall.setHold(true);
                }
            } catch (Exception exc) {
                Logger.error(TAG, "Error while holding call", exc);
            }
        }
    }

    private void handleTransferCall(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);
        String number = intent.getStringExtra(PARAM_NUMBER);

        try {
            SipCall sipCall = getCall(accountID, callID);
            if (sipCall != null) {
                sipCall.transferTo(number);
            }
        } catch (Exception exc) {
            Logger.error(TAG, "Error while transferring call to " + getValue(getApplicationContext(), number), exc);
            notifyCallDisconnected(accountID, callID);
        }
    }

    private void handleAttendedTransferCall(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callIdOrig = intent.getIntExtra(PARAM_CALL_ID, 0);

        try {
            SipCall sipCallOrig = getCall(accountID, callIdOrig);
            if (sipCallOrig != null) {
                int callIdDest = intent.getIntExtra(PARAM_CALL_ID_DEST, 0);
                boolean useContactUri = intent.getBooleanExtra(PARAM_USE_CONTACT_URI, false);
                SipCall sipCallDest = getCall(accountID, callIdDest);
                Logger.debug(TAG, "Completing attended transfer (useContactUri=" + useContactUri + ")");
                // Target the remote Contact URI when requested; otherwise the AOR.
                if (useContactUri) {
                    sipCallOrig.xferReplacesContact(sipCallDest, new CallOpParam());
                } else {
                    sipCallOrig.xferReplaces(sipCallDest, new CallOpParam());
                }
            }
        } catch (Exception exc) {
            Logger.error(TAG, "Error while finalizing attended transfer", exc);
            notifyCallDisconnected(accountID, callIdOrig);
        }
    }

    private void handleSetIncomingVideoFeed(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            Bundle bundle = intent.getExtras();
            if (bundle != null) {
                Surface surface = bundle.getParcelable(PARAM_SURFACE);
                sipCall.setIncomingVideoFeed(surface);
            }
        }
    }

    private void handleSetSelfVideoOrientation(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipAccount sipAccount = mActiveSipAccounts.get(accountID);
        if (sipAccount != null) {
            SipCall sipCall = getCall(accountID, callID);
            if (sipCall != null) {
                int orientation = intent.getIntExtra(PARAM_ORIENTATION, -1);
                setSelfVideoOrientation(sipCall, orientation);
            }
        }
    }

    void setSelfVideoOrientation(SipCall sipCall, int orientation) {
        try {
            int pjmediaOrientation;

            switch (orientation) {
                case Surface.ROTATION_0:   // Portrait
                    pjmediaOrientation = pjmedia_orient.PJMEDIA_ORIENT_ROTATE_270DEG;
                    break;
                case Surface.ROTATION_90:  // Landscape, home button on the right
                    pjmediaOrientation = pjmedia_orient.PJMEDIA_ORIENT_NATURAL;
                    break;
                case Surface.ROTATION_180:
                    pjmediaOrientation = pjmedia_orient.PJMEDIA_ORIENT_ROTATE_90DEG;
                    break;
                case Surface.ROTATION_270: // Landscape, home button on the left
                    pjmediaOrientation = pjmedia_orient.PJMEDIA_ORIENT_ROTATE_180DEG;
                    break;
                default:
                    pjmediaOrientation = pjmedia_orient.PJMEDIA_ORIENT_UNKNOWN;
            }

            if (pjmediaOrientation != pjmedia_orient.PJMEDIA_ORIENT_UNKNOWN)
                // set orientation to the correct current device
                getVidDevManager().setCaptureOrient(
                        sipCall.isFrontCamera()
                                ? FRONT_CAMERA_CAPTURE_DEVICE
                                : BACK_CAMERA_CAPTURE_DEVICE,
                        pjmediaOrientation, true);

        } catch (Exception iex) {
            Logger.error(TAG, "Error while changing video orientation");
        }
    }

    private void handleSetVideoMute(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            boolean mute = intent.getBooleanExtra(PARAM_VIDEO_MUTE, false);
            sipCall.setVideoMute(mute);
        }
    }

    private void handleStartVideoPreview(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            Bundle bundle = intent.getExtras();
            if (bundle != null) {
                Surface surface = intent.getExtras().getParcelable(PARAM_SURFACE);
                sipCall.startPreviewVideoFeed(surface);
            }
        }
    }

    private void handleStopVideoPreview(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            sipCall.stopPreviewVideoFeed();
        }
    }

    // Switch Camera
    private void handleSwitchVideoCaptureDevice(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int callID = intent.getIntExtra(PARAM_CALL_ID, 0);

        final SipCall sipCall = getCall(accountID, callID);
        if (sipCall != null) {
            try {
                CallVidSetStreamParam callVidSetStreamParam = new CallVidSetStreamParam();
                callVidSetStreamParam.setCapDev(sipCall.isFrontCamera()
                        ? BACK_CAMERA_CAPTURE_DEVICE
                        : FRONT_CAMERA_CAPTURE_DEVICE);
                sipCall.setFrontCamera(!sipCall.isFrontCamera());
                sipCall.vidSetStream(pjsua_call_vid_strm_op.PJSUA_CALL_VID_STRM_CHANGE_CAP_DEV, callVidSetStreamParam);
            } catch (Exception ex) {
                Logger.error(TAG, "Error while switching capture device", ex);
            }
        }
    }

    private void handleMakeCall(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        String number = intent.getStringExtra(PARAM_NUMBER);
        boolean isVideo = intent.getBooleanExtra(PARAM_IS_VIDEO, false);
        boolean isVideoConference = false;
        boolean isTransfer = false;
        if (isVideo) {
            isVideoConference = intent.getBooleanExtra(PARAM_IS_VIDEO_CONF, false);
        // do not allow attended transfer on video call for now
        } else {
            isTransfer = intent.getBooleanExtra(PARAM_IS_TRANSFER, false);
        }

        Logger.debug(TAG, "Making call to " + getValue(getApplicationContext(), number));

        try {
            SipCall call = mActiveSipAccounts.get(accountID).addOutgoingCall(number, isVideo, isVideoConference, isTransfer);
            call.setVideoParams(isVideo, isVideoConference);
            mBroadcastEmitter.outgoingCall(accountID, call.getId(), number, isVideo, isVideoConference, isTransfer);
        } catch (Exception exc) {
            Logger.error(TAG, "Error while making outgoing call", exc);
            mBroadcastEmitter.outgoingCall(accountID, -1, number, false, false, false);
        }
    }

    private void handleMakeDirectCall(Intent intent) {
        Bundle bundle = intent.getExtras();
        if (bundle == null) return;
        Uri uri = bundle.getParcelable(PARAM_DIRECT_CALL_URI);
        if (uri == null) return;
        String sipServer = intent.getStringExtra(PARAM_DIRECT_CALL_SIP_SERVER);
        String name = intent.getStringExtra(PARAM_GUEST_NAME);
        boolean isVideo = intent.getBooleanExtra(PARAM_IS_VIDEO, false);
        boolean isVideoConference = false;
        if (isVideo) {
            isVideoConference = intent.getBooleanExtra(PARAM_IS_VIDEO_CONF, false);
        }
        SipAccountTransport transport = SipAccountTransport.getTransportByCode(
                intent.getIntExtra(PARAM_DIRECT_CALL_TRANSPORT, 0)
        );
        // SRV only applies without an explicit server or port (RFC 3263). It needs the resolver,
        // which can only be set when the stack starts: a stack already running without it keeps
        // the host:port fallback rather than restarting under a registered account.
        boolean wantSrv = intent.getBooleanExtra(PARAM_DIRECT_CALL_SRV_LOOKUP, false)
                && sipServer == null && uri.getPort() <= 0;

        Logger.debug(TAG, "Making call to " + getValue(getApplicationContext(), uri.getUserInfo()));
        String accountID = "sip:"+name+"@"+uri.getHost();
        String sipUri = "sip:" + uri.getUserInfo()+"@"+uri.getHost();

        try {
            startStack(wantSrv);
            boolean guestSrv = wantSrv && mSrvActive;
            Logger.debug(TAG, "Direct call DNS SRV: requested=" + wantSrv + ", active=" + guestSrv);
            SipAccountData sipAccountData = new SipAccountData()
                    .setHost(sipServer != null ? sipServer : uri.getHost())
                    .setUsername(name)
                    .setPort((uri.getPort() > 0) ? uri.getPort() : DEFAULT_SIP_PORT)
                    .setTransport(transport)
                    .setRealm(uri.getHost());
            /* display name not yet implemented server side for direct calls */
            /* .setUsername("guest") */
            /* .setGuestDisplayName(name)*/
            SipAccount pjSipAndroidAccount = new SipAccount(this, sipAccountData);
            pjSipAndroidAccount.createGuest(guestSrv);
            mConfiguredGuestAccount = pjSipAndroidAccount.getData();

            // Overwrite the old value if present
            mActiveSipAccounts.put(accountID, pjSipAndroidAccount);

            SipCall call = mActiveSipAccounts.get(accountID).addOutgoingCall(sipUri, isVideo, isVideoConference, false);
            if (call != null) {
                call.setVideoParams(isVideo, isVideoConference);
                mBroadcastEmitter.outgoingCall(accountID, call.getId(), uri.getUserInfo(), isVideo, isVideoConference, false);
            } else {
                Logger.error(TAG, "Error while making a direct call as Guest");
                mBroadcastEmitter.outgoingCall(accountID, -1, uri.getUserInfo(), false, false, false);
            }
        } catch (Exception ex) {
            Logger.error(TAG, "Error while making a direct call as Guest", ex);
            mBroadcastEmitter.outgoingCall(accountID, -1, uri.getUserInfo(), false, false, false);
        }
    }

    private void handleMakeSilentCall(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        String number = intent.getStringExtra(PARAM_NUMBER);

        Logger.debug(TAG, "Making silent call to " + getValue(getApplicationContext(), number));

        try {
            mBroadcastEmitter.silentCallStatus(mActiveSipAccounts.get(accountID).addOutgoingCall(number) != null, number);
        } catch (Exception exc) {
            mBroadcastEmitter.silentCallStatus(false, number);
            Logger.error(TAG, "Error while making silent call", exc);
        }
    }

    private void handleReconnectCall() {
        try {
            getBroadcastEmitter().callReconnectionState(CallReconnectionState.PROGRESS);
            mEndpoint.handleIpChange(new IpChangeParam());
            Logger.info(TAG, "Call reconnection started");
        } catch (Exception exc) {
            Logger.error(TAG, "Error while reconnecting the call", exc);
        }
    }

    public void setLastCallStatus(int callStatus) {
        this.callStatus = callStatus;
    }

    /***   Sip Account Management    ***/

    private void handleRefreshRegistration(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);
        int regExpTimeout = intent.getIntExtra(PARAM_REG_EXP_TIMEOUT, 0);
        String regContactParams = intent.getStringExtra(PARAM_REG_CONTACT_PARAMS);
        boolean refresh = true;
        if (!mActiveSipAccounts.isEmpty() && mActiveSipAccounts.containsKey(accountID)){
            try {
                SipAccount sipAccount = mActiveSipAccounts.get(accountID);
                if (sipAccount == null) return;

                if (regExpTimeout != 0 && regExpTimeout != sipAccount.getData().getRegExpirationTimeout()) {
                    sipAccount.getData().setRegExpirationTimeout(regExpTimeout);
                    Logger.debug(TAG, String.valueOf(regExpTimeout));
                    refresh = false;
                }
                if (regContactParams != null && !(regContactParams.equals(sipAccount.getData().getContactUriParams()))) {
                    Logger.debug(TAG, getValue(getApplicationContext(), regContactParams));
                    sipAccount.getData().setContactUriParams(regContactParams);
                    refresh = false;
                    mActiveSipAccounts.put(accountID, sipAccount);
                    mConfiguredAccounts.clear();
                    mConfiguredAccounts.add(sipAccount.getData());
                    persistConfiguredAccounts();
                }
                if (refresh) {
                    sipAccount.setRegistration(true);
                } else {
                    sipAccount.modify(sipAccount.getData().getAccountConfig(isSrvActiveForAccounts()));
                    sipAccount.getData().setRegExpirationTimeout(100);
                }
            } catch (Exception ex) {
                Logger.error(TAG, "Error while refreshing registration");
                ex.printStackTrace();
            }
        } else {
            Logger.debug(TAG, "account "+getValue(getApplicationContext(), accountID)+" not set");
        }
    }

    private void handleRestartSipStack() {
        Logger.debug(TAG, "Restarting SIP stack");
        stopStack();
        addAllConfiguredAccounts();
    }

    private void handleResetAccounts() {
        Logger.debug(TAG, "Removing all the configured accounts");

        Iterator<SipAccountData> iterator = mConfiguredAccounts.iterator();

        while (iterator.hasNext()) {
            SipAccountData data = iterator.next();

            try {
                removeAccount(data.getIdUri());
                iterator.remove();
            } catch (Exception exc) {
                Logger.error(TAG, "Error while removing account " + getValue(getApplicationContext(), data.getIdUri()), exc);
            }
        }

        persistConfiguredAccounts();
    }

    private void handleRemoveAccount(Intent intent) {
        String accountIDtoRemove = intent.getStringExtra(PARAM_ACCOUNT_ID);

        Logger.debug(TAG, "Removing " + getValue(getApplicationContext(), accountIDtoRemove));

        Iterator<SipAccountData> iterator = mConfiguredAccounts.iterator();

        while (iterator.hasNext()) {
            SipAccountData data = iterator.next();

            if (data.getIdUri().equals(accountIDtoRemove)) {
                try {
                    removeAccount(accountIDtoRemove);
                    iterator.remove();
                    persistConfiguredAccounts();
                } catch (Exception exc) {
                    Logger.error(TAG, "Error while removing account " + getValue(getApplicationContext(), accountIDtoRemove), exc);
                }
                break;
            }
        }
    }

    private void handleSetAccount(Intent intent) {
        SipAccountData data = intent.getParcelableExtra(PARAM_ACCOUNT_DATA);

        int index = mConfiguredAccounts.indexOf(data);
        if (index == -1) {
            handleResetAccounts();
            Logger.debug(TAG, "Adding " + getValue(getApplicationContext(), data.getIdUri()));

            try {
                handleSetCodecPriorities(intent);
                addAccount(data);
                mConfiguredAccounts.add(data);
                persistConfiguredAccounts();
            } catch (Exception exc) {
                Logger.error(TAG, "Error while adding " + getValue(getApplicationContext(), data.getIdUri()), exc);
            }
        } else {
            Logger.debug(TAG, "Reconfiguring " + getValue(getApplicationContext(), data.getIdUri()));

            try {
                //removeAccount(data.getIdUri());
                handleSetCodecPriorities(intent);
                addAccount(data);
                mConfiguredAccounts.set(index, data);
                persistConfiguredAccounts();
            } catch (Exception exc) {
                Logger.error(TAG, "Error while reconfiguring " + getValue(getApplicationContext(), data.getIdUri()), exc);
            }
        }
    }

    private void handleGetRegistrationStatus(Intent intent) {
        String accountID = intent.getStringExtra(PARAM_ACCOUNT_ID);

        if (!mStarted || mActiveSipAccounts.get(accountID) == null) {
            mBroadcastEmitter.registrationState("", 400);
            return;
        }

        SipAccount account = mActiveSipAccounts.get(accountID);
        try {
            mBroadcastEmitter.registrationState(accountID, account.getInfo().getRegStatus());
        } catch (Exception exc) {
            Logger.error(TAG, "Error while getting registration status for " + getValue(getApplicationContext(), accountID), exc);
        }
    }

    private void handleSetDND(Intent intent) {
        boolean dnd = intent.getBooleanExtra(PARAM_DND, false);
        mSharedPreferencesHelper.setDND(dnd);
    }

    public boolean isDND() {
        return mSharedPreferencesHelper.isDND();
    }

    /***   Sip Stack Management    ***/

    private void loadNativeLibraries() {
        try {
            System.loadLibrary("c++_shared");
            Logger.debug(TAG, "libc++_shared loaded");
        } catch (UnsatisfiedLinkError error) {
            Logger.error(TAG, "Error while loading libc++_shared native library", error);
            throw new RuntimeException(error);
        }

        try {
            System.loadLibrary("openh264");
            Logger.debug(TAG, "OpenH264 loaded");
        } catch (UnsatisfiedLinkError error) {
            Logger.error(TAG, "Error while loading OpenH264 native library", error);
            throw new RuntimeException(error);
        }

        try {
            System.loadLibrary("pjsua2");
            Logger.debug(TAG, "PJSIP pjsua2 loaded");
        } catch (UnsatisfiedLinkError error) {
            Logger.error(TAG, "Error while loading PJSIP pjsua2 native library", error);
            throw new RuntimeException(error);
        }
    }

    /**
     * Starts PJSIP Stack.
     */
    private void startStack() {
        startStack(false);
    }

    /**
     * Starts PJSIP Stack.
     * @param forceDnsSrv configure the DNS SRV resolver even if {@link SipServiceCommand#setDnsSrvLookup}
     *                    is off (port-less direct calls). Ignored when the stack is already running.
     */
    private void startStack(boolean forceDnsSrv) {

        if (mStarted) {
            // The stack is up, so there is nothing to start — but this thread still has
            // to be one pjlib knows about, and the registration below is on the path we
            // are about to skip. pjlib aborts the process the moment an unregistered
            // thread calls into it ("Calling pjlib from unknown/external thread"), so
            // assert it here too rather than only after libStart().
            registerSipThreadIfNeeded();
            Logger.info(TAG, "SipService already started");
            return;
        }

        try {
            Logger.debug(TAG, "Starting PJSIP");
            mEndpoint = new SipEndpoint(this);
            mEndpoint.libCreate();

            EpConfig epConfig = new EpConfig();
            epConfig.getUaConfig().setUserAgent(AGENT_NAME);
            // Single-thread confinement (fixes Crashlytics b4d5d850… onCallState SIGSEGV):
            // threadCnt=0 tells PJSIP not to spawn its own worker thread, so the ONLY
            // thread that ever fires callbacks is whoever calls libHandleEvents() — our
            // SipThread pump (see startEventPump). mainThreadOnly=true forces any stray
            // internal (timer/transport) callback onto that same pump thread too. With
            // commands already posted to SipThread via enqueueJob, every access to a
            // native SipCall is serialized on one thread → no delete()-vs-use race.
            epConfig.getUaConfig().setThreadCnt(0);
            epConfig.getUaConfig().setMainThreadOnly(true);
            epConfig.getMedConfig().setHasIoqueue(true);
            epConfig.getMedConfig().setClockRate(16000);
            epConfig.getMedConfig().setQuality(10);
            epConfig.getMedConfig().setEcOptions(1);
            epConfig.getMedConfig().setEcTailLen(200);
            epConfig.getMedConfig().setThreadCnt(2);
            SipServiceUtils.setSipLogger(epConfig);
            configureDnsSrv(epConfig, forceDnsSrv);
            mEndpoint.libInit(epConfig);

            TransportConfig udpTransport = new TransportConfig();
            udpTransport.setQosType(pj_qos_type.PJ_QOS_TYPE_VOICE);
            TransportConfig tcpTransport = new TransportConfig();
            tcpTransport.setQosType(pj_qos_type.PJ_QOS_TYPE_VOICE);
            TransportConfig tlsTransport = new TransportConfig();
            tlsTransport.setQosType(pj_qos_type.PJ_QOS_TYPE_VOICE);
            SipTlsUtils.setTlsConfig(this, mSharedPreferencesHelper.isVerifySipServerCert(), tlsTransport);

            mEndpoint.transportCreate(pjsip_transport_type_e.PJSIP_TRANSPORT_UDP, udpTransport);
            mEndpoint.transportCreate(pjsip_transport_type_e.PJSIP_TRANSPORT_TCP, tcpTransport);
            mEndpoint.transportCreate(pjsip_transport_type_e.PJSIP_TRANSPORT_TLS, tlsTransport);
            mEndpoint.libStart();

            // the thread that calls libCreate/libStart
            // is auto-registered as PJSIP's "main" thread, but we assert it defensively
            // so a thread-identity surprise can never call PJSIP unregistered.
            registerSipThreadIfNeeded();
            // With threadCnt=0 nothing services the stack unless we pump events, so
            // start the SipThread pump. It runs after this startStack job returns and
            // then drives all callbacks (registration responses, incoming calls, …).
            startEventPump();

            ArrayList<CodecPriority> codecPriorities = getConfiguredCodecPriorities();
            SipServiceUtils.setAudioCodecPriorities(codecPriorities, mEndpoint);

            SipServiceUtils.setVideoCodecPriorities(mEndpoint);

            initPjsipToneGeneratorAndSpeaker();

            Logger.debug(TAG, "PJSIP started!");
            mStarted = true;
            mBroadcastEmitter.stackStatus(true);

        } catch (Exception exc) {
            Logger.error(TAG, "Error while starting PJSIP", exc);
            mStarted = false;
        }
    }

    /**
     * Shuts down PJSIP Stack
     */
    private void stopStack() {

        if (!mStarted) {
            Logger.error(TAG, "SipService not started");
            return;
        }

        try {
            Logger.debug(TAG, "Stopping PJSIP");
            // Stop pumping events before tearing the stack down. Both this stopStack
            // and the pump run on SipThread, so once we clear the flag and drop any
            // pending pump repost, no further libHandleEvents call can race libDestroy.
            stopEventPump();
            deInitPjsipToneGenerator();

            /*
             * Do not remove accounts on service stop anymore
             * They should have already been removed (unregistered)
             * In case they have not, it is ok, it means app has been just killed
             * or service force stopped
             *
             * *************************************
             * removeAllActiveAccounts();
             * *************************************
             */

            /* Try to force GC to do its job before destroying the library
             * since it's recommended to do that by PJSUA examples
             */
            Runtime.getRuntime().gc();

            mEndpoint.libDestroy(pjsua_destroy_flag.PJSUA_DESTROY_NO_NETWORK);
            mEndpoint.delete();
            mEndpoint = null;

            Logger.debug(TAG, "PJSIP stopped");
            mBroadcastEmitter.stackStatus(false);

        } catch (Exception exc) {
            Logger.error(TAG, "Error while stopping PJSIP", exc);

        } finally {
            mStarted = false;
            mSrvActive = false;
            mEndpoint = null;
        }
    }

    /**
     * Points PJSIP's own resolver at the device DNS servers when DNS SRV is enabled. Without a
     * nameserver PJSIP resolves through getaddrinfo (A records only), so this is what makes the
     * SRV lookup happen. When the device DNS can't be used, the stack stays on host:port, exactly
     * as with SRV disabled.
     */
    private void configureDnsSrv(EpConfig epConfig, boolean force) {
        mSrvActive = false;
        if (!mSharedPreferencesHelper.isDnsSrvLookup() && !force) {
            Logger.debug(TAG, "DNS SRV disabled");
            return;
        }
        List<String> nameservers = SipDnsUtils.resolveNameservers(this);
        if (nameservers.isEmpty()) {
            Logger.warning(TAG, "DNS SRV enabled but not usable, falling back to host:port");
            return;
        }
        epConfig.getUaConfig().setNameserver(new StringVector(nameservers));
        mSrvActive = true;
        Logger.info(TAG, "DNS SRV active");
    }

    /**
     * Whether configured (registered) accounts resolve their server through DNS SRV. Needs both
     * the resolver and the setting: a stack started with the resolver for a direct call must not
     * change how the accounts of a non-SRV setup register.
     */
    boolean isSrvActiveForAccounts() {
        return mSrvActive && mSharedPreferencesHelper.isDnsSrvLookup();
    }

    /* ****************  Single-thread event pump (threadCnt=0)  **************** */
    // With PJSIP configured for zero worker threads, the stack does nothing until we
    // call libHandleEvents(). This pump runs that call in a loop on SipThread by
    // re-posting itself onto the same handler, so it interleaves with SIP command
    // jobs (enqueueJob): one thread services both callbacks and commands, which is
    // what removes the delete()-vs-use race behind the onCallState SIGSEGV.

    // Short so queued command jobs run with low latency; long enough that idle polling
    // stays cheap (libHandleEvents blocks up to this timeout, so it's a poll, not a spin).
    private static final long EVENT_PUMP_INTERVAL_MS = 10;

    private volatile boolean mEventPumpRunning = false;

    private final Runnable mEventPump = new Runnable() {
        @Override
        public void run() {
            if (!mEventPumpRunning || mEndpoint == null) return;
            try {
                mEndpoint.libHandleEvents(EVENT_PUMP_INTERVAL_MS);
            } catch (Exception exc) {
                Logger.error(TAG, "Error while handling PJSIP events", exc);
            }
            // Re-post to the tail of the SipThread queue so any command jobs enqueued
            // meanwhile run before the next pump tick.
            if (mEventPumpRunning) enqueueJob(this);
        }
    };

    private void startEventPump() {
        if (mEventPumpRunning) return;
        mEventPumpRunning = true;
        Logger.debug(TAG, "Starting PJSIP event pump on " + Thread.currentThread().getName());
        enqueueJob(mEventPump);
    }

    private void stopEventPump() {
        if (!mEventPumpRunning) return;
        mEventPumpRunning = false;
        dequeueJob(mEventPump);
        Logger.debug(TAG, "Stopped PJSIP event pump");
    }

    // never call PJSIP from a thread it doesn't know.
    // Called from SipThread (where startStack runs), so it registers SipThread itself.
    private void registerSipThreadIfNeeded() {
        try {
            if (mEndpoint != null && !mEndpoint.libIsThreadRegistered()) {
                mEndpoint.libRegisterThread(Thread.currentThread().getName());
                Logger.debug(TAG,
                        "Registered thread with PJSIP: " + Thread.currentThread().getName());
            }
        } catch (Exception exc) {
            Logger.error(TAG, "Error while registering thread with PJSIP", exc);
        }
    }

    private ArrayList<CodecPriority> getCodecPriorityList() {
        startStack();

        if (!mStarted) {
            Logger.error(TAG, "Can't get codec priority list! The SIP Stack has not been " +
                    "initialized! Add an account first!");
            return null;
        }

        try {
            CodecInfoVector2 codecs = mEndpoint.codecEnum2();
            if (codecs == null || codecs.size() == 0) return null;

            ArrayList<CodecPriority> codecPrioritiesList = new ArrayList<>(codecs.size());

            for (int i = 0; i < codecs.size(); i++) {
                CodecInfo codecInfo = codecs.get(i);
                CodecPriority newCodec = new CodecPriority(codecInfo.getCodecId(),
                                                           codecInfo.getPriority());
                if (!codecPrioritiesList.contains(newCodec))
                    codecPrioritiesList.add(newCodec);
                codecInfo.delete();
            }

            codecs.delete();

            Collections.sort(codecPrioritiesList);
            return codecPrioritiesList;

        } catch (Exception exc) {
            Logger.error(TAG, "Error while getting codec priority list!", exc);
            return null;
        }
    }

    private void handleGetCodecPriorities() {
        ArrayList<CodecPriority> codecs = getCodecPriorityList();

        if (codecs != null) {
            mBroadcastEmitter.codecPriorities(codecs);
        }
    }

    private void handleSetCodecPriorities(Intent intent) {
        ArrayList<CodecPriority> codecPriorities = intent.getParcelableArrayListExtra(PARAM_CODEC_PRIORITIES);

        if (codecPriorities == null) {
            return;
        }

        startStack();

        if (!mStarted) {
            mBroadcastEmitter.codecPrioritiesSetStatus(false);
            return;
        }

        try {
            StringBuilder log = new StringBuilder();
            log.append("Codec priorities successfully set. The priority order is now:\n");

            for (CodecPriority codecPriority : codecPriorities) {
                mEndpoint.codecSetPriority(codecPriority.getCodecId(), (short) codecPriority.getPriority());
                log.append(codecPriority).append(",");
            }

            persistConfiguredCodecPriorities(codecPriorities);
            Logger.debug(TAG, log.toString());
            mBroadcastEmitter.codecPrioritiesSetStatus(true);

        } catch (Exception exc) {
            Logger.error(TAG, "Error while setting codec priorities", exc);
            mBroadcastEmitter.codecPrioritiesSetStatus(false);
        }
    }

    @SuppressWarnings("unused")
    private void removeAllActiveAccounts() {
        if (!mActiveSipAccounts.isEmpty()) {
            for (String accountID : mActiveSipAccounts.keySet()) {
                try {
                    removeAccount(accountID);
                } catch (Exception exc) {
                    Logger.error(TAG, "Error while removing " + getValue(getApplicationContext(), accountID));
                }
            }
        }
    }

    private void addAllConfiguredAccounts() {
        if (!mConfiguredAccounts.isEmpty()) {
            for (SipAccountData accountData : mConfiguredAccounts) {
                try {
                    addAccount(accountData);
                } catch (Exception exc) {
                    Logger.error(TAG, "Error while adding " + getValue(getApplicationContext(), accountData.getIdUri()));
                }
            }
        }
    }

    /**
     * Adds a new SIP Account and performs initial registration.
     * @param account SIP account to add
     */
    private void addAccount(SipAccountData account) throws Exception {
        String accountString = account.getIdUri();

        SipAccount sipAccount = mActiveSipAccounts.get(accountString);

        if (sipAccount == null || !sipAccount.isValid() || !account.equals(sipAccount.getData())) {
            if (mActiveSipAccounts.containsKey(accountString) && sipAccount != null) {
                sipAccount.delete();
            }
            startStack();
            SipAccount pjSipAndroidAccount = new SipAccount(this, account);
            pjSipAndroidAccount.create();
            mActiveSipAccounts.put(accountString, pjSipAndroidAccount);
            Logger.debug(TAG, "SIP account " + getValue(getApplicationContext(), account.getIdUri()) + " successfully added");
        } else {
            sipAccount.setRegistration(true);
        }
    }

    /**
     * Removes a SIP Account and performs un-registration.
     */
    private void removeAccount(String accountID) {
        SipAccount account = mActiveSipAccounts.remove(accountID);

        if (account == null) {
            Logger.error(TAG, "No account for ID: " + getValue(getApplicationContext(), accountID));
            return;
        }

        Logger.debug(TAG, "Removing SIP account " + getValue(getApplicationContext(), accountID));
        account.delete();
        Logger.debug(TAG, "SIP account " + getValue(getApplicationContext(), accountID) + " successfully removed");
    }

    private void persistConfiguredAccounts() {
        mSharedPreferencesHelper.persistConfiguredAccounts(mConfiguredAccounts);
    }

    private void persistConfiguredCodecPriorities(ArrayList<CodecPriority> codecPriorities) {
        mSharedPreferencesHelper.persistConfiguredCodecPriorities(codecPriorities);
    }

    private void loadConfiguredAccounts() {
        mConfiguredAccounts = mSharedPreferencesHelper.retrieveConfiguredAccounts();
    }

    private ArrayList<CodecPriority> getConfiguredCodecPriorities() {
        return mSharedPreferencesHelper.retrieveConfiguredCodecPriorities();
    }

    // Call this once during PJSIP initialization (e.g., in Endpoint's onLibCreate or after libStart)
    public void initPjsipToneGeneratorAndSpeaker() {
        try {
            if (pjsipLocalRingbackGenerator == null) {
                pjsipLocalRingbackGenerator = new org.pjsip.pjsua2.ToneGenerator();
                pjsipLocalRingbackGenerator.createToneGenerator(); // Initialize the tone generator
                Logger.info(TAG, "PJSIP ToneGenerator created.");
            }

            if (speakerAudioMedia == null) {
                speakerAudioMedia = mEndpoint.audDevManager().getPlaybackDevMedia();
                Logger.info(TAG, "PJSIP Speaker media obtained.");
            }
        } catch (Exception e) {
            Logger.info(TAG, "Failed to init PJSIP ToneGenerator or speaker: " + e.getMessage());
        }
    }

    // Call this when PJSIP library is being destroyed
    public void deInitPjsipToneGenerator() {
        if (pjsipLocalRingbackGenerator != null) {
            try {
                stopPjsipRingbackTone(); // Ensure it's stopped and disconnected
                pjsipLocalRingbackGenerator.delete(); // Release native resources
                pjsipLocalRingbackGenerator = null;
                Logger.info(TAG, "PJSIP ToneGenerator deleted.");
            } catch (Exception e) {
                Logger.info(TAG, "Error deleting PJSIP ToneGenerator: " + e.getMessage());
            }
        }
        speakerAudioMedia = null; // Also clear reference to speaker media
    }

    // Method to start the PJSIP ringback tone
    public void startPjsipRingbackTone() {
        if (pjsipLocalRingbackGenerator == null || speakerAudioMedia == null || isPjsipRingbackPlaying) {
            Logger.info(TAG, "PJSIP ToneGenerator not ready or already playing.");
            return;
        }

        try {
            // Define a European-style ringback tone (adjust frequencies/durations as needed)
            ToneDesc ringbackSegment = new ToneDesc();
            ringbackSegment.setFreq1((short)425); // Hz
            ringbackSegment.setFreq2((short)0);   // Single tone
            ringbackSegment.setOn_msec((short)1000); // 1 second on
            ringbackSegment.setOff_msec((short)4000); // 4 seconds off (creating a 5-second cycle)
            ringbackSegment.setVolume((short)0); // 0-255, 0 for max volume. Adjust if too loud.

            ToneDescVector tones = new ToneDescVector();
            tones.add(ringbackSegment);

            // Connect the ToneGenerator as a source to the speaker as a sink
            // The startTransmit method handles the connection through the conference bridge implicitly.
            pjsipLocalRingbackGenerator.startTransmit(speakerAudioMedia);

            // Play the tone in a loop indefinitely
            pjsipLocalRingbackGenerator.play(tones, true);
            isPjsipRingbackPlaying = true;
            Logger.info(TAG, "PJSIP Local Ringback Tone started.");

        } catch (Exception e) {
            Logger.info(TAG, "Error starting PJSIP Local Ringback Tone: " + e.getMessage());
            isPjsipRingbackPlaying = false;
        }
    }

    // Method to stop the PJSIP ringback tone
    public void stopPjsipRingbackTone() {
        if (pjsipLocalRingbackGenerator != null && isPjsipRingbackPlaying) {
            try {
                pjsipLocalRingbackGenerator.stop(); // Stop the tone generation
                // Disconnect the tone generator from the speaker
                pjsipLocalRingbackGenerator.stopTransmit(speakerAudioMedia);
                isPjsipRingbackPlaying = false;
                Logger.info(TAG, "PJSIP Local Ringback Tone stopped.");
            } catch (Exception e) {
                Logger.info(TAG, "Error stopping PJSIP Local Ringback Tone: " + e.getMessage());
            }
        }
    }

    protected synchronized AudDevManager getAudDevManager() {
        return mEndpoint.audDevManager();
    }

    protected synchronized VidDevManager getVidDevManager() {
        return mEndpoint.vidDevManager();
    }

    protected BroadcastEventEmitter getBroadcastEmitter() {
        return mBroadcastEmitter;
    }

    public static ConcurrentHashMap<String, SipAccount> getActiveSipAccounts() {
        return mActiveSipAccounts;
    }

    public void removeGuestAccount() {
        removeAccount(mConfiguredGuestAccount.getIdUri());
        mConfiguredGuestAccount = null;
    }

    public static boolean isSipServiceRunning() {
        return !mActiveSipAccounts.isEmpty() && mStarted;
    }
}
