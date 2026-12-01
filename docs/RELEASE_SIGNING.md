# Release signing

Use the permanent PKCS12 keystore, alias `langhost`. Keep an offline backup and never commit the keystore or password.

Repository Settings → Secrets and variables → Actions → New repository secret:

- `LANGHOST_KEYSTORE_BASE64`: base64 of the PKCS12 file (single line).
- `LANGHOST_KEYSTORE_PASSWORD`: keystore password.

Run Release APK manually on the reviewed branch. The workflow runs release lint and unit tests, builds, aligns, signs, verifies and uploads the APK plus SHA256SUMS.txt. It does not publish automatically. Compare the certificate fingerprint with the locally trusted certificate before publication. A debug-signed installation may require uninstalling before installing the release (back up data first).

Physical acceptance: phone/tablet and rotation, permissions denied/granted, Wi-Fi/VPN transitions, discovery coverage, history migration, biometric lock, exports, widget, monitoring, TalkBack and large fonts. No agent in this release.

## Update metadata (1.0.1 and later)

The manual workflow now requires `release_tag` and `previous_version_code`. Supply the highest actual previously published versionCode (5 for v1.0.0); verify it before starting. The workflow verifies the signed APK then derives the package, versionName and versionCode from the APK itself, checks the supplied tag and strictly increasing code, and generates `update.json` (schemaVersion 1) and `SHA256SUMS.txt`. Publish all three artifacts together under the exact stable tag after checking the trusted signing fingerprint. Do not reuse tags or publish test builds as stable. `update.json` is integrity metadata, not a signature or independent proof of authenticity. The app updater will additionally verify the installed signing identity before invoking Android installation. No automatic publishing.
