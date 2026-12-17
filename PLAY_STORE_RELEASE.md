# Google Play Internal Testing Release Guide

This repository builds a Play-Store-ready Android App Bundle (`.aab`) with package ID **`com.klapparmus.yogacoach`** (`targetSdk = 35`, `minSdk = 26`, zero `INTERNET` permission).

## 1. Create the App in Google Play Console
1. Open [Google Play Console](https://play.google.com/console) → **Create app**.
2. Fill in:
   - **App name:** `Yoga Coach`
   - **Default language:** English (United States)
   - **App or game:** App
   - **Free or paid:** Free
3. Accept declarations and click **Create app**.

## 2. Upload the Signed `.aab` to Internal Testing (Instant — No Public Review)
1. In the left sidebar, go to **Test and release → Testing → Internal testing**.
2. Click **Create new release**.
3. Under **App signing**, click **Choose signing key → Use Google-generated key** (Google Play App Signing manages the final Play Store key while your upload keystore signs future releases).
4. Upload **`yoga-coach-v1.0.0-release.aab`** under **App bundles**.
5. Enter release name `1.0.0 (1)` and click **Next → Save → Roll out to Internal testing** (or **Save and publish**).

## 3. Add Yourself as a Tester & Install from the Play Store App
1. Switch to the **Testers** tab inside **Internal testing**.
2. Create an email list containing the Google account signed into the Play Store on your Android phone, check it, and click **Save**.
3. Copy the **Join on Android** opt-in link under **How testers join your test** and open it on your Android phone.
4. Tap **Accept invite → Download it on Google Play**. Because it installs through the official **Google Play Store app**, it complies cleanly with corporate Work Profile / MDM unknown-sources policies.

## 4. Data Safety Form Reference (Quick Answers)
- **Does your app collect or share any of the required user data types?** **No** (`AndroidManifest.xml` strips `INTERNET` and `ACCESS_NETWORK_STATE`; camera frames are processed 100% on-device and never stored or transmitted; practice history stays locally on-device).

## 5. Building Signed Updates Locally or in GitHub Actions
Never commit `*.jks` or `keystore.properties` to git. Provide these four environment variables (or GitHub Actions repository secrets for automated signed CI builds):

| GitHub Secret | Local Env Var | Purpose |
| --- | --- | --- |
| `RELEASE_KEYSTORE_BASE64` | `YOGA_RELEASE_STORE_FILE` (path) | Base64-encoded upload `.jks` keystore |
| `RELEASE_STORE_PASSWORD` | `YOGA_RELEASE_STORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | `YOGA_RELEASE_KEY_ALIAS` | Key alias (`yoga-coach-upload`) |
| `RELEASE_KEY_PASSWORD` | `YOGA_RELEASE_KEY_PASSWORD` | Key password |

Bump `versionCode` in `app/build.gradle.kts` before each new Play Console upload and run:
```bash
./gradlew testDebugUnitTest lintDebug bundleRelease
```
