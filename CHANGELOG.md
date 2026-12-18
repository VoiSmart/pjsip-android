Change Log
==========

### Version 2.22.1

* **Fixes**:
  * No more crash when a renegotiation turns the video of a call off (an UPDATE or re-INVITE with
    inactive video, e.g. toward a peer without video, or a local hold): pjsua destroyed the
    incoming video window, the call kept it, and the app's next `setIncomingVideoFeed` aborted
    the process on a pjmedia assert. The window is released when no video line has one
* **Issues fixed**:
  * #247

### Version 2.22.0

* **Features**:
  * The remote party of a call can change: when the PBX asserts a new one in an UPDATE (RFC 3325
    `P-Asserted-Identity`, e.g. after a transfer), `BroadcastEventReceiver.onRemoteIdentityChanged`
    gets its display name (empty when absent) and `user@host`. The first sip/sips identity with a
    user part is used; tel URIs, re-INVITEs and responses are left out. pjsua keeps the dialog's
    From/To as the remote info, so without this the app shows the party before the transfer
* **Fixes**:
  * A muted call is no longer unmuted when its media is renegotiated (an UPDATE or re-INVITE with
    SDP, e.g. a transfer, or the end of a hold): the microphone was reconnected regardless of the
    mute, so the other party heard the user while the app showed the call as muted
* **Issues fixed**:
  * #246
  * #247

### Version 2.21.0

* **Features**:
  * Early media on outgoing calls: when a call still ringing gets audio (an 18x with SDP, e.g. an
    IVR answering with 183 before the 200 OK), `onCallMediaState` reports
    `MediaState.EARLY_MEDIA` = true, so the app can let the user send DTMF before the answer.
    Not sent for an 18x without SDP, a remote `sendonly` announcement or incoming calls. Sent
    only as true: the answer or the end of the call take over. A call status request
    (`SipServiceCommand.getCallStatus`) sends it again after the call state, for an app that
    started listening after the 18x
  * Apps with an exhaustive `when`/`switch` on `MediaState` must handle the new value
* **Issues fixed**:
  * #245

### Version 2.20.0

_2026-11-26_
* **Features**:
  * Decline an incoming call telling the server why, via
    `SipServiceCommand.declineIncomingCall(..., statusCode, reason)`: the final response carries
    an RFC 3326 Reason header, `SIP;cause=<statusCode>;text="<reason>"`. The status line keeps its
    standard phrase. Without a reason the response is unchanged
* **Fixes**:
  * Caller info of a `sips:` remote party: its display name and URI were "Unknown", now they're
    read as for `sip:` (thanks to @darwvin-dev)
* **Issues fixed**:
  * #241
  * #244

### Version 2.19.1

_2026-11-18_

2.19.0 was never released: its changes ship here.
* **Features**:
  * DNS SRV resolution of the SIP server (RFC 3263), opt-in via
    `SipServiceCommand.setDnsSrvLookup`: PJSIP's resolver uses the active network's DNS
    servers and the registrar/proxy URIs are the account realm with no port, so the port
    comes from the realm's SRV records. Stack-wide, applied on the next stack (re)start. Falls
    back to `host:port` when the device DNS can't be used (no servers, or strict Private DNS).
    Without SRV records PJSIP uses the realm's A record on the transport's default port
    (5060 TCP, 5061 TLS), so enable it only where the records exist. Over TLS the realm is
    also the certificate identity (RFC 5922), so a verified certificate must cover it
  * Direct calls can opt into DNS SRV too, via `SipServiceCommand.makeDirectCall(..., srvLookup)`:
    a port-less destination is resolved through SRV when the call starts the stack (the resolver
    can only be set then), otherwise it goes to the URI host on the default port as before
  * Optional per-account outbound proxy, via `SipAccountData.setOutboundProxy`: every request
    goes to the proxy on the account port and transport, the registrar stays the account host,
    and over TLS the proxy's certificate is checked. With DNS SRV active the proxy is resolved
    through its own SRV records and the registrar is the realm, so keep SRV off for a proxy on a
    custom port. Accounts without a proxy are unchanged
* **Issues fixed**:
  * #242
  * #243

### Version 2.18.1

_2026-09-04_
* **Fixes**:
  * The dedicated PJSIP thread added in 2.18.0 is now process-global instead of
    per service instance, so a stack teardown can no longer race the next start
* **Issues fixed**:
  * #238

### Version 2.18.0

_2026-07-21_
* **Features**:
  * Attended transfer via a remote Contact URI (`xferReplacesContact`)
  * Broadcast events for voicemail-available (message-summary) notifications (RFC 3842)
* **Fixes**:
  * The whole PJSIP stack now runs on a single dedicated thread (`threadCnt=0` plus a
    `libHandleEvents` pump on a background `SipThread`). This fixes a native use-after-free
    `SIGSEGV` in `Call::onCallState` on the CANCEL-before-answer path, and removes the
    main-thread ANRs caused by blocking registration/DNS calls running on the UI thread
  * Additional obfuscation of sensitive values in logs
  * Removed the now-unused voismart crypto dependency
* **Issues fixed**:
  * #235
  * #236
  * #237
  * #238
  * #239

### Version 2.17.0

_2026-06-30_
* **Features**:
  * Restored local DND support: `SipServiceCommand.setDND(context, dnd)` makes the
    service auto-decline incoming calls with 486 Busy Here (4XX) while enabled, so the
    PBX keeps ringing the user's other devices
* **Issues fixed**:
  * #234

### Version 2.16.0

_2026-06-17_
* **Issues fixed**:
  * #233

### Version 2.15.0

_2026-06-15_
* **BREAKING CHANGES**
  * The support for DND (local) has been removed
* **Issues fixed**:
  * #232

### Version 2.14.1

_2026-06-04_
* **Issues fixed**:
  * #229
  * #230
  * #231

### Version 2.14.0

_2026-04-27_
* **MinSdkVersion** increased to api 24
* **PJSIP** version increased to `2.16`
* **OpenSSL** version increased to current LTS `3.5.5`
* **OpenH264**  version increased to `2.6.0`
* **Opus** version increased to `1.6.1`

### Version 2.13.0

_2026-01-16_
* **Issues fixed**:
    * #215
    * #218
    * #221
    * #222
    * #225

### Version 2.12.0

_2024-08-06_
* **TargetSdk increased** - Target SDK is now increased to api 34
* **CompileSdk increased** - Compile SDK is now increased to api 34
* **Issues fixed**:
  * #199
  * #209
  * #210

### Version 2.11.1

_2023-11-28_
* **Issues fixed**:
  * #192
  * #201

### Version 2.11.0

_2022-11-22_
* **Native debug logs enabled**
* **Issues fixed**:
  * #181
  * #182
  * #184
  * #185
  * #186

### Version 2.10.0

_2022-11-02_
* **Encryption enabled by default**
* **TargetSdk increased** - Target SDK is now increased to api 31
* **MinSdk increased** - Minimum SDK is now increased to api 23
* **Issues fixed**:
  * #176
  * #177
  * #180

### Version 2.9.3

_2022-10-28_
* **Issues fixed**:
  * #171
  * #172
  * #173
  * #174
  * #175

### Version 2.9.2

_2022-10-19_
* **Issues fixed**:
  * #170

### Version 2.9.1

_2022-10-06_
* **Issues fixed**:
  * #168
  * #169

### Version 2.9.0

_2022-10-06_
* **Issues fixed**:
  * #167

### Version 2.8.1

_2022-09-13_
* **Issues fixed**:
  * #165


### Version 2.8.0

_2022-08-02_

* **\[NEW\] PJSIP** version 2.12.1
* TLS and SRTP Support
* SIP Logging
* **TargetSdk increased** - Target SDK is now increased to api 30
* Silent Call Feature
* **Issues fixed**:
   * #147
   * #155
   * #158
   * #159
   * #160
   * #163
   * #164

### Version 2.7.0

_2021-11-17_

* **Issues fixed**:
   * #148

### Version 2.6.0

_2021-07-22_

* Added Attended Transfer feature
* Added Option to obfuscate sensitive data in logs
* Fixed hold/mute/mute video state not properly broadcast
* **Issues fixed**:
   * #130
   * #134
   * #137

### Version 2.5.0

_2021-05-19_

* **MinSdk increased** - Minimum SDK is now increased to api 21
* **TargetSdk increased** - Target SDK is now increased to api 28
* Bump BuildTools and CompileSdk to 30 and 30.0.3
* Update libs:
   * PJSIP: 2.6 -> 2.11
   * OpenSSL: 1.0.2g -> 1.1.1k
   * OpenH264: 1.7.0 -> 2.1.0
   * Opus: 1.2.1 -> 1.3.1
   * bcg729: none -> 1.1.1 (previously it used a custom implementation)
* Add call reconnection method: useful after a network disconnection, it will try to reconnect the call with new ip/port
* Change default BroadcastEventEmitter NAMESPACE
* Bump gradle versions

### Version 2.4.1

_2020-09-14_

* **TargetSdk increased** - Target SDK is now increased to api 28
* Fix travis file
* Bump gradle plugin and wrapper

### Version 2.4.0

_2020-09-14_

* **Tools increased** - Compile SDK and BuildTools are now increased to 29
* Fix some small warnings
* **Issues fixed**:
   * #115: Crashlytics has been removed and default logging level is now always debug. The logging level has been delegated to the loggerdelegate if set. See [Readme](README.md) for more info.

### Version 2.3.1

_2020-03-11_

* Fix Crash if starting SipService without enabling encryption
* **Issues fixed**:
   * #91

### Version 2.3.0

_2019-12-18_

* **Data encryption** - It is now possible to enable encryption for stored credentials in SipAccountData
* **\[NEW\] OpenH264** version 1.7.0
* **Issues fixed**:
   * #87

### Version 2.2.3

_2019-07-11_

* **Issues fixed**:
   * #78
   * #76

### Version 2.2.2

_2019-05-29_

* **MinSdk increased** - Minimum SDK is now increased to 19
* Improved SipAccountData class overrides

### Version 2.2.1

_2019-05-24_

* Fixed some error with missing default values

### Version 2.2.0

_2019-05-17_

* **Use AccountRegConfig#setCallID** - Registration Call-ID can now be set from java code
* **Issues fixed**:
   * #72

### Version 2.1.0

_2019-04-19_

* **Retrieve call Stats** - Calls stats are sent via broadcast once call is DISCONNECTED

### Version 2.0.2

_2019-03-11_

* **\[NEW\] PJSIP** version 2.6
* **\[NEW\] OpenSSL** version 1.0.2g
* **\[NEW\] Opus** version 1.2.1
* **Builds now working via jitpack** - Added the required fixes to correctly build.
* **Ringing removed** - Start/Stop ringtone method are removed, ringing must now implemented outside the library. Issue #58.
