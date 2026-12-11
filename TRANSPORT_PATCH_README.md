# GaGa nearby transport, offline sync and regional policy work

This patch is based on the supplied GaGa source snapshot and keeps 2.11.0 Build 91 as the UI and source baseline. It does not change the production versionCode/versionName; the next release version must be assigned only after build and device verification.

## Android implementation

- Internet remains the preferred route. Nearby Bluetooth RFCOMM and Wi-Fi Direct TCP are explicit user-selected fallback transports; Android SMS and dialer launchers remain user-confirmed only.
- A direct chat exposes a nearby-pairing dialog with a short-lived QR, CameraX/ZXing scan, paste fallback, Bluetooth/Wi-Fi Direct selector, device discovery list, and session fingerprint confirmation.
- The QR is bound to the signed-in host, intended peer, conversation, selected transport, a 256-bit random secret and a 120-second expiry. The receiver validates all bindings before discovery.
- The existing secure channel performs P-256 ECDH, directional HKDF-SHA256 keys, AES-GCM frame protection, sequence/replay checks and a matching fingerprint confirmation.
- Received text is written to Room through MessageRepository with the original clientMessageId. The regular outbox then reconciles online; duplicate IDs are not regenerated.

## Backend implementation

- Text sends are routed through the existing `public.send_message` RPC. Its idempotency key is bound to sender, chat, message type, text, media URL, reply target and metadata. Replays with the same payload return the original row; payload mismatches are rejected.
- `send-fcm-push` checks the service-role-only regional provider RPC before sending FCM.
- The regional policy registry and user-region assignment tables live in `gaga_private`. Policies require a signature, operator-verified signature state, active status and expiry. Client metadata cannot assign a user's region.
- Restrictive RLS guards apply to message reads/writes and Storage operations. The existing chat-media read helper also checks regional chat transfer policy.
- Message/media retention deadlines are stored on message rows and the existing cleanup function scrubs expired content. Media object deletion from Storage still requires a dedicated service-role cleanup worker; scrubbing the row alone does not physically delete the object.

## Important deployment boundary

The linked Supabase project is hosted in `ap-northeast-2` (Seoul). The migration records this actual deployment region. It does not move data to Bangladesh or any other region. No user-region assignment or ACTIVE policy is seeded by this patch. Until the legal retention, permitted transfer regions, data residency, storage region, push provider and signing key are approved and configured, legacy unassigned accounts continue under the existing policy. Once an account is assigned, missing, expired or unverified policy fails closed.

## Verification status

- `git diff --check`: passed.
- Full repository Python test suite: 220 passed, 48 subtests passed.
- AndroidManifest XML parse: passed.
- QR/session, backend SQL and UI code are prepared locally.
- Full Android Gradle build, JUnit execution and physical-device Bluetooth/Wi-Fi Direct tests remain blocked because this environment has no Android SDK or Gradle distribution cache and cannot resolve the Gradle distribution host.
- The regional migration is prepared locally; production deployment and post-migration advisor checks are still pending.
- No APK was generated, no release was created, and no changes were merged to `main`.
