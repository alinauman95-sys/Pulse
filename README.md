# PulseLink — Persistent Android Remote Control & Live Camera/Audio

PulseLink connects a **Controller** (Android APK or standalone `controller.html` PWA) to a **Target** device (Android APK or Termux `termux/agent.py`) over persistent MQTT WebSockets (`wss://broker.hivemq.com:8884/mqtt`) with one-time pairing, AndroidKeyStore-encrypted credentials, HMAC-SHA256 command signing, and replay protection.

## Release APK on GitHub

This repository includes an automated GitHub Actions release workflow at `.github/workflows/release-apk.yml`.

### Option 1: Automatic Release on Push to GitHub
1. Push this project to GitHub (via **Settings -> Push to GitHub** in AI Studio, or `git push` to `main`/`master`).
2. GitHub Actions automatically builds, signs, and publishes `PulseLink-v<version>-release.apk` directly to your repository's **Releases** page in ~2–3 minutes (you can also manually re-run via **Actions -> Build & Release Android APK -> Run workflow**).

### Option 2: Automatic Release on Version Tag
```bash
git tag v2.2.0
git push origin v2.2.0
```

### Persistent Release Keystore Setup (Recommended for App Updates)
By default, if no signing secrets are set, GitHub Actions generates an ephemeral CI upload keystore so your release APK builds immediately out of the box. To keep the exact same signing certificate across updates so users can upgrade without uninstalling:

1. Generate an upload keystore once (alias must be `upload` to match `app/build.gradle.kts`):
   ```bash
   keytool -genkeypair -v -keystore my-upload-key.jks -storetype PKCS12 \
     -keyalg RSA -keysize 2048 -validity 10000 -alias upload
   base64 -w 0 my-upload-key.jks
   ```
2. In your GitHub repo go to **Settings -> Secrets and variables -> Actions** and add:
   - `KEYSTORE_BASE64`: base64 contents of `my-upload-key.jks`
   - `STORE_PASSWORD`: keystore password
   - `KEY_PASSWORD`: key password
