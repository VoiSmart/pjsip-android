package net.gotev.sipservice;

/**
 * pjsip-android
 *
 * Created by Vincenzo Esposito on 15/06/21.
 * Copyright © 2021 VoiSmart S.r.l. All rights reserved.
 */
public enum MediaState {
    LOCAL_HOLD,
    LOCAL_MUTE,
    LOCAL_VIDEO_MUTE,
    /** An outgoing call still ringing has audio (18x with SDP): DTMF can reach the remote. Sent only as true. */
    EARLY_MEDIA
}
