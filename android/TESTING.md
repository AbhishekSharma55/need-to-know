# Android device test plan

Run these checks on a phone before recording the judge demo. Record the result of each step. Use **Proof → Copy proof report** and **Run evaluation → Copy results** to save the evidence.

Gemini Nano runs on [devices that support the ML Kit Prompt API](https://developers.google.com/ml-kit/genai/#custom-generation-and-agent-device-support). Verify that the demo phone is running Gemini Nano 4, since the active version can vary by device and AICore configuration. Other phones can use local OCR and manual review.

## 0. Install

1. On the phone, enable Developer options and USB debugging, then connect it by USB.
2. From `android/`, run `./gradlew installDebug`, or install `app/build/outputs/apk/release/app-release.apk`.
3. Open **Need-to-Know**. The top-right pill shows the network state.

For a sideloaded release APK, register its signing certificate and use Firebase's [Play Integrity settings for apps distributed outside Google Play](https://firebase.google.com/docs/app-check/android/play-integrity-provider). Verify the cloud flow with the same APK the judges will install.

## 1. Prepare the model (online, Nano phones only)

1. Open **Prepare → Step 2**. The model line should read *Gemini Nano ready on this device* or *can be downloaded*.
2. If needed, tap **Download Gemini Nano** and wait until it reports ready.
3. If it says *not supported*, note the phone model and continue with the OCR steps.

## 2. Fresh offline inference (the main demo claim)

1. Turn on **airplane mode**, with Wi-Fi off. The pill should read *Airplane mode · offline*.
2. **Step 1:** choose **Work reimbursement**.
3. **Step 2:** choose **Synthetic sample → fieldwork**, or photograph `fixtures/receipts/fieldwork.png` on a screen or printout.
4. Tap **Read with Gemini Nano**. Expect merchant *Fieldwork Supply*, purchase date *Nov 22, 2026*, and final total *$86.40*. Each should show *Matches receipt text*. Tapping a field highlights its line on the receipt.
5. **Step 4:** the preview lists exactly those three fields. Tap **Share summary** and save or send the HTML file.
6. Switch **Step 1** to **Warranty request**, then tap **Read with Gemini Nano** again. Expect product, purchase date, and order number *FW-82419*, but not *AUTH-717930*. The export changes to those three fields.
7. **Proof:** both Nano events read *Stayed on device*, with requested `ONLY_ON_DEVICE` and SDK reported `ON_DEVICE`, and the network shows airplane mode. Expect zero cloud attempts. Tap **Copy proof report** and verify it contains counts and inference details. The sample values should appear only in the prepared summary.

## 3. Ambiguity and review

1. Load **Synthetic sample → pine**, a dense receipt with nearby payment identifiers. Read it with Nano for both requests.
2. Any value that is missing from the OCR text, or that appears on another field's line, is unticked and marked *Check: …*. Confirm that it stays out of the preview until you tick it.
3. Edit a value by hand. It becomes *Entered by you* and is included.

## 4. Without Nano (fallback)

1. Load any sample and tap **Fill from local OCR**. Labelled values fill in as *From local OCR*.
2. Clear a field and type a value. Export still works in airplane mode.

## 5. Cloud checklist (online, needs Firebase in `local.properties`)

1. Turn airplane mode off. Keep a synthetic receipt loaded so the proof log can compare its values with the request text.
2. **Step 1 → New request…** Paste: `Attach the store and the final amount only. The account already shows the transaction date.`
3. Tap **Review cloud request** and check the prompt preview. It contains only that text and the field list.
4. Tap **Send to Gemini (cloud)**. Debug builds print an App Check debug token in Logcat (`adb logcat -s DebugAppCheckProvider`). Register it in the Firebase console, then retry.
5. Expect a checklist with Merchant and Final total, cached as a new chip. A failed cloud attempt should increase **Cloud attempts** and leave **Confirmed cloud responses** unchanged.
6. Turn airplane mode on, restart the app, and select that chip. It works offline.
7. Load a receipt and read it. **Proof** should show a *Cloud response confirmed* event and zero matches among the receipt values checked in the request. The approved prompt remains visible before sending, and the copied proof report omits request and receipt text.

## 6. Shared fixture evaluation

1. In **Proof**, tap **Run evaluation**. On a Nano phone, this takes about 8 model calls.
2. Tap **Copy results**, paste the CSV into the team notes, and record the phone model and Nano model status.

## 7. Camera and real images

1. Tap **Take photo** and photograph a printed synthetic receipt. Check the text row count and that the receipt is upright.
2. Tap **Choose image** and pick a screenshot.
