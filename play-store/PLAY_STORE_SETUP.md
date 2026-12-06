# Google Play Store Setup & Publishing Guide (`com.tsuro.weights`)

Built and signed automatically via **`sroettger/android-publisher`**.

- **Package Name:** `com.tsuro.weights`
- **SDK Targets:** `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36` (Android Health Connect `1.1.0`)
- **Store Graphics in This Folder:**
  - App Icon (`512 × 512` PNG): `play-store/icon-512.png`
  - Feature Graphic (`1024 × 500` 24-bit PNG): `play-store/feature-graphic-1024x500.png`
- **Privacy Policy & Data Deletion URL:** `https://sroettger.github.io/Weights/privacy/`

---

## One-Time First-Build Upload in Google Play Console (~90 seconds)

Google's Play Developer API requires **Build #1** of a brand-new package ID to be created once in the Play Console web UI. Every build after Build #1 publishes automatically from `sroettger/android-publisher`!

1. Open **[Google Play Console](https://play.google.com/console)** → **Create app**:
   - **App name:** `Weights`
   - **Default language:** `English (United States)`
   - **App or game:** `App` · **Free or paid:** `Free`
2. Under **Monitor and improve → Policy and programs → App content → Privacy policy**, paste:
   - `https://sroettger.github.io/Weights/privacy/`
3. Go to **Test and release → Testing → Internal testing**:
   - Under **Testers**, select your internal testers email list and save.
   - Click **Create new release** → upload the signed **`weights-release-<versionCode>.aab`** → **Next** → **Save and publish**.
   - Open the **Copy link** tester opt-in URL on your phone, tap **Accept invite**, and install directly from the Google Play Store!

---

## Copy-Paste Store Listing Metadata

- **Title (≤30 chars):** `Weights — AI Strength Coach`
- **Short description (≤80 chars):** `Science-backed periodization, exact gym stack pins, 2D floor map & BLE HR rest.`
- **Full description:**
  > Train with precision using a full-screen Station Deck strength, cardio, and climbing coach.
  >
  > • Goal-Driven Periodization: 8-week neural strength macrocycles and 5-week hypertrophy/recomp mesocycles with automatic deloads and RIR targets.
  > • Exact Machine Pin & Plate Ladders: Snaps every warm-up and working set to real selectorized weight stacks, micro-dials, and sled tare loads.
  > • Interactive 2D Floor Map & Live Adaptation: Routes around busy machines, adjusts remaining sets on the fly from 1-tap rep logging, and protects sore joints for 7 days.
  > • BLE Live Heart Rate & Finger Coach: Connects directly to BLE heart-rate watches for smart ATP-PCr recovery rest extensions and guides Beastmaker / Griptonite Motherboard finger protocols.
