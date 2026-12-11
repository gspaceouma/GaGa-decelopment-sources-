# GaGa transport fallback and regional compliance implementation

## Transport policy

The app uses Internet first. When the user explicitly enables nearby mode, it can establish a direct encrypted peer session over Bluetooth RFCOMM or Wi-Fi Direct TCP. SIM fallback is intentionally not an automatic data transport: Android opens the native SMS composer or dialer and the user confirms the action.

## Nearby pairing lifecycle

1. The host chooses Bluetooth or Wi-Fi Direct. The app starts the corresponding listener/group and displays a two-minute QR.
2. The QR binds host ID, intended peer ID, conversation ID, transport, issued/expiry timestamps and a 256-bit one-session secret.
3. The other user scans the QR (or pastes its value), and the app validates the account and conversation binding before starting discovery.
4. The user selects the discovered phone. Bluetooth uses RFCOMM; Wi-Fi Direct uses the group-owner TCP socket.
5. Both phones compare the session fingerprint and explicitly confirm. Only then can the session relay queued text.
6. Incoming messages persist locally with the original clientMessageId. On reconnect, the sender's durable outbox sends through `send_message`; the database returns the original row for identical retries and rejects ID reuse with different content.

## Regional policy model

`gaga_private.regional_compliance_policies` stores signed policy snapshots; `user_region_assignments` is operator-managed and never sourced from user-editable JWT metadata. `regional_deployment_registry` records the actual hosted region. Active policies are enforced through restrictive RLS guards, storage policy checks, retention deadlines and FCM provider gating.

The current hosted database is in `ap-northeast-2`. This implementation cannot relocate the existing project or retroactively satisfy a data-residency requirement for another region. A region requiring local residency needs a separately provisioned region-specific backend and an approved migration/data-routing plan. No Bangladesh policy is activated by default because the required legal rules and approved destinations have not been supplied.

## Known remaining verification

- Full Gradle/JUnit build and device testing.
- Verify both phone OEMs' Bluetooth discovery/advertise permissions and Wi-Fi Direct group behavior.
- Provision and pin the regional signing key; publish signed policies through an operator-controlled path.
- Configure approved region assignments and validate the policy against the actual deployment/storage region.
- Implement physical deletion of expired Storage objects; current database cleanup scrubs message references/content only.
