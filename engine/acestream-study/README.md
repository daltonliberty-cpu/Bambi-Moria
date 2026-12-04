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
