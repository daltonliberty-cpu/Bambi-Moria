# Ace Stream embedded engine — study integration

This module is an isolated ARMv7 integration boundary for the official Ace Stream
Android engine. It is intentionally not a distributable engine and does not contain
private Ace Stream binaries or runtime resources.

## Current study state

- D+ Live TV can depend on this module without depending on the external Ace Stream app.
- Runtime inspection checks for the native `libpyembedded.so`, Python interpreter,
  `main.py`, and maintenance entrypoint expected by the official embedded bootstrap.
- The module does not bypass Ace Stream Premium, PIN, account, DRM, or service controls.
- No playback is claimed until the authorized runtime payload is supplied and the
  embedded service lifecycle and stream-to-HTTP/HLS API are implemented and tested.

## Pending authorization payload

For the Fire TV Cube target, the intended ABI is `armeabi-v7a`. The official bootstrap
uses separately downloaded private runtime/resource packages in addition to the public
engine source. Do not commit or redistribute those packages until written permission
and applicable license terms are confirmed.

## Playback contract

The intended flow is:

1. D+ Live TV selects an `acestream://` channel.
2. The embedded engine service is started in-process/app-local using the authorized
   Ace Stream Android Core implementation.
3. The engine resolves the content and exposes a local HTTP/HLS playback URL.
4. D+ hands that resolved URL to VLC.

The external Ace Stream application is not a fallback for this integration.

## Verified service lifecycle constraints

The public Android Core source does not expose a drop-in `startEmbeddedEngine()` helper. Its service expects the host app to register an `IBaseApplicationFactory`; that factory must initialize `AceStreamEngineBaseApplication`, which in turn initializes the SDK, app paths, notification channels, device identity, and storage state.

The official `ServiceClient` helper is designed to discover and bind to separately installed Ace Stream packages. It is therefore not suitable for the no-external-app requirement. An embedded integration must instead include the compatible Core, SDK, engine-client/AIDL sources and their manifest/resources, initialize the factory, then bind to the Core service in the D+ package and call its AIDL start method. The ready callback supplies the HTTP API port and access token. The API client now accepts the runtime HTTP port through `AceStreamEngineHttpApi.forPort(port)`; it must not assume port 6878.

This is still not implemented in the app: the Core's legacy Android build, dependent modules, manifest merge, and private ARMv7 Python/native runtime payload remain to be integrated and compiled. The callback/token hand-off and real playback must be tested on the Fire TV Cube before any APK is produced.

## Distribution and licensing gate (checked 2026-12-04)

The public Android Core repository carries an MIT license, but that license does not
cover every payload used by the complete engine. The official engine license inventory
also identifies closed-source components (including acestream-server). The official
Android bootstrap separately downloads ARMv7 private Python/resources archives and
`libpyembedded.so`.

The current Ace Stream User Agreement says ordinary reproduction/distribution is
permitted only while the Applications remain unchanged; customization and distribution
of customized Applications is limited to the partner/referral programs or a separate
agreement. Therefore, the D+ team must not package the private ARMv7 payload or ship
an adapted engine integration until Ace Stream grants written permission covering
this specific redistribution/integration. User authorization to study public code
does not replace the rights-holder's permission.

The official aggregate architecture keeps the engine and media library in separate
Android processes and communicates through IPC. D+ Live TV's intended single-package
design can preserve that process boundary, but it is still a customized application
and does not remove the licensing requirement. No proprietary payload has been copied
into this repository.
