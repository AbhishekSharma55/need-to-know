# Need-to-Know

**Share the details a recipient asks for while keeping the original document on your device.**

Imagine you need to submit one receipt for both a work reimbursement and a warranty claim. Your employer’s checklist asks for the merchant, date, and total. The warranty form asks for the product, purchase date, and order number. Need-to-Know reads the receipt on your device, explains which fields each request calls for, and lets you review and export two different copies.

Google’s #BuildHybridAI 2026 entry uses **Android and desktop Chrome**. Firebase AI Logic runs Gemini Nano when reading a private image or matching fields locally. A separate cloud call interprets a public checklist or request text you explicitly approve for that call. Original photos, extracted values, and prepared copies stay local throughout preparation. You decide when and where to send the export.

## Project documents

- [Grand Prize strategy](RESEARCH.md#grand-prize-strategy) explains what makes this entry competitive, what evidence judges should see, and which results would weaken the case.
- [RESEARCH.md](RESEARCH.md) covers the official rubric, competing products, Firebase capabilities, and the assumptions we need to test.
- [BUILD_PLAN.md](BUILD_PLAN.md) covers the demo, data flow, team ownership, verification, and submission package.

## What we want to prove

People can satisfy a recipient’s request while disclosing fewer extra fields than they do with a fixed redaction template. The demo shows the same receipt responding to two requests, what gets sent for cloud inference, and what the recipient would receive. The evidence comes from the actual request payload, the actual export, and a comparison against OCR and fixed templates.

## Run the Chrome workspace

**Live demo:** [muskanverma24.github.io/need-to-know](https://muskanverma24.github.io/need-to-know/). It runs the synthetic sample, both checklists, review, and export in desktop Chrome. Gemini Nano and cloud calls need the Firebase settings described below.

Use Node.js 24 and desktop Chrome. From the repository root:

```sh
npm --prefix web ci
npm --prefix web run dev
```

Open the local URL shown by Vite. Switch between **Work reimbursement** and **Warranty request** to compare the same synthetic receipt. **Your own request** accepts manual field selection or an approved Gemini prompt. **Import receipt** opens a JPEG or PNG locally. The editable preview downloads a new HTML summary. The sample and manual workflows run with the page open offline and require no Firebase configuration.

### Enable live Firebase AI Logic

Register the web app in the team’s Firebase project, then enable Firebase AI Logic with the Gemini Developer API. Put the web configuration in an ignored `web/.env.local` file and restart Vite. A hosted build uses a registered reCAPTCHA Enterprise App Check site key. [Firebase AI Logic setup](https://firebase.google.com/docs/ai-logic/hybrid/web/get-started) · [Firebase AI Logic App Check](https://firebase.google.com/docs/ai-logic/app-check)

```dotenv
VITE_FIREBASE_API_KEY=your_firebase_web_api_key
VITE_FIREBASE_PROJECT_ID=your_firebase_project_id
VITE_FIREBASE_APP_ID=your_firebase_web_app_id
VITE_RECAPTCHA_ENTERPRISE_SITE_KEY=your_recaptcha_enterprise_site_key
VITE_CLOUD_MODEL=gemini-3.5-flash-lite
```

For local cloud testing without a site key, omit `VITE_RECAPTCHA_ENTERPRISE_SITE_KEY` and set `VITE_APPCHECK_LOCAL_DEBUG=true`. Set `self.FIREBASE_APPCHECK_DEBUG_TOKEN = true` in Chrome DevTools before the first cloud call, then register the generated token in the Firebase console. The debug option runs only in Vite development mode. Store tokens in the browser or the local Firebase CLI credential store. [App Check localhost setup](https://firebase.google.com/docs/app-check/web/debug-provider)

For on-device inference, choose **Prepare local model** in supported desktop Chrome, wait for it to be ready, and choose **Read with Gemini Nano**. For cloud inference, open the checklist controls, choose **Review cloud request**, check the prompt, and choose **Send to Gemini**. [Chrome on-device requirements](https://developer.chrome.com/docs/ai/prompt-api)

### Run checks

```sh
npm --prefix web run build
npm --prefix web test
npm --prefix web run benchmark
```

The benchmark uses local Tesseract.js OCR on four [synthetic receipt images](fixtures/receipts/) and evaluates eight requests. It applies a generic template, separate presets for each purpose, hand-labeled request fields, and [checklists from eight live Firebase AI Logic calls](fixtures/receipts/cloud-checklists.json) to the same OCR output. Each case counts extra fields, omissions, and incorrect values. Use `npm --prefix web run --silent benchmark -- --json` for the per-field results.

| Synthetic benchmark method | Exact outputs | Extra fields | Missing fields | Incorrect values |
| --- | ---: | ---: | ---: | ---: |
| OCR + generic template | 2 / 8 | 9 | 7 | 0 |
| OCR + purpose preset | 4 / 8 | 3 | 2 | 0 |
| OCR + hand-labeled request fields | 8 / 8 | 0 | 0 | 0 |
| OCR + recorded Gemini cloud checklist | 8 / 8 | 0 | 0 | 0 |

These are synthetic development cases used to refine cloud checklist handling. They measure field selection with OCR held constant. Separately, a live desktop Chrome smoke test read the synthetic warranty receipt using Gemini Nano. The workspace reported on-device Firebase AI Logic inference and showed source evidence for the product, purchase date, and order number `FW-82419`. The preview contained those three fields. Recipient acceptance still requires a separate trial.

## Run the Android app

**Android test build:** [download NeedToKnow.apk](https://github.com/AbhishekSharma55/need-to-know/releases/latest/download/NeedToKnow.apk) from the [latest release](https://github.com/AbhishekSharma55/need-to-know/releases/latest). Allow installs from unknown sources when prompted. The test build runs the offline flow: bundled checklists, local OCR, Gemini Nano on supported phones, review, and export.

The app is in [android/](android/). Open that folder in Android Studio, or build it from the command line with JDK 17 or later and the Android SDK (compile SDK 36). Minimum Android version: 9 (API 28). Gemini Nano needs a [device that supports the ML Kit Prompt API](https://developers.google.com/ml-kit/genai#prompt-device).

```sh
cd android
./gradlew testDebugUnitTest   # parity tests with the Chrome workspace
./gradlew installDebug        # install on a connected phone
```

For cloud checklist interpretation, register an Android app (`app.needtoknow`) in the same Firebase project and add its values to the ignored `android/local.properties` file. No `google-services.json` file is needed.

```properties
firebase.apiKey=your_firebase_api_key
firebase.projectId=your_firebase_project_id
firebase.appId=1:000000000000:android:your_android_app_id
firebase.cloudModel=gemini-3.5-flash-lite
```

Debug builds use the App Check debug provider. The first cloud call prints a debug token in Logcat (tag `DebugAppCheckProvider`). Register that token in the Firebase console under App Check. Release builds use Play Integrity. Without Firebase settings, the app still runs the full offline flow: bundled checklists, local OCR, Gemini Nano, review, and export.

**Workflow on the phone.** Choose a request, then take a photo, pick an image, or load one of the four synthetic fixtures. ML Kit reads the receipt text locally as soon as the image opens. **Read with Gemini Nano** runs Firebase AI Logic in `ONLY_ON_DEVICE` mode and fails unless the SDK reports `ON_DEVICE`. Each suggested value is then checked against the local OCR text. A value missing from the receipt text, or found only on another field's row (for example, the subtotal), is left unselected and marked for review. **Fill from local OCR** works without a language model. The export is the same HTML document the Chrome workspace produces, shared through the Android share sheet.

**Proof tab.** Lists completed local OCR and Nano steps and all cloud attempts, including failures. It shows the requested mode, reported inference source, network state, and receipt-match counts. The copied report contains metadata. Review the approved cloud prompt before sending it. **Run evaluation** processes the shared fixtures with local OCR and Gemini Nano, scores them with the Chrome benchmark rules, and copies the results as CSV.

**Verified so far.** All 20 JVM unit tests pass, covering parity with the Chrome workspace rules and export, proof, and receipt-matching regressions. Earlier testing on an Android 16 emulator produced these results:

- The warranty export from the fieldwork sample is byte-for-byte identical to the Chrome workspace's `exportHtml` output.
- ML Kit OCR with the hand-labeled request fields produced 8 of 8 exact exports across the four shared fixtures, including the rotated and faded receipts.
- The Nano path reported the model as unavailable without crashing.
- Airplane mode, the share sheet, local history, and the cloud prompt preview worked.

On-device Nano extraction and the live cloud call still need a supported phone. See [android/TESTING.md](android/TESTING.md).

Person A can use the [shared receipt manifest](fixtures/receipts/manifest.json) and PNGs for Android evaluation. `fieldwork.png` contains the same sample values as the Chrome workspace. Its two requests provide the expected reimbursement and warranty exports. The other receipts include different layouts, similar identifiers, and requests that depart from a standard template.

## License

[MIT](LICENSE)
