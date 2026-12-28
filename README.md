# GG 3D Studio (Standalone MVVM + Sculta AI App)

यह एक पूरी तरह अलग (Standalone) Android Kotlin + Jetpack Compose एप्लीकेशन है, जिसे **Strict MVVM** आर्किटेक्चर पर बनाया गया है। इसका मकसद है **GG Code जैसा API कनेक्शन + Termux RUN_COMMAND प्लगइन** देना, लेकिन AI को **सिर्फ़ Sculta 3D इंजन से `.glb` मॉडल** बनाने तक सीमित रखना।

## आर्किटेक्चर (Strict MVVM)
```
app/src/main/java/com/ggtech/scultastudio/
├── model/          # AppSettings, ChatModels, StudioUiState, SettingsUiState
├── data/           # SettingsRepository, OpenAiApiClient, TermuxBridge, TermuxResultReceiver, ScultaTool, StudioRepository
├── viewmodel/      # StudioViewModel, SettingsViewModel (StateFlow + Loop Breaker)
├── ui/
│   ├── theme/      # Dark Studio Material3 theme
│   ├── components/ # ScultaWebPreview (WebView + CORS-free .glb streaming), ModelsSheet
│   └── screens/    # StudioScreen (50/50 split), SettingsScreen
├── ScultaStudioApp.kt
└── MainActivity.kt
```

## मुख्य फीचर्स
- **50/50 Split UI:** ऊपर `<model-viewer>` 360° 3D प्रीव्यू (`https://sculta.local/` वर्चुअल ऑरिजिन से लोकल `.glb` लोडिंग), नीचे चैट + **Export .GLB** (SAF) + **Models Library**।
- **Strict Single-Tool Isolation:** API रिक्वेस्ट में केवल `generate_3d_model` टूल जाता है; बाकी कोई भी फाइल/शेल/APK टूल इस ऐप में नहीं है।
- **GG Code-style API Settings:** DeepSeek, Gemini (OpenAI-compat), Groq, OpenRouter, OpenAI और Local Termux (`llama.cpp` `127.0.0.1:8080/v1`) प्रीसेट + **Test API** बटन।
- **Token & Loop Safety:**
  - Hard Loop Breaker (डिफ़ॉल्ट 3 कोशिशें, Settings में 1–3 सेट करें)
  - Duplicate Script SHA-256 Guard (वही टूटी स्क्रिप्ट दोबारा रन नहीं होगी)
  - Max Output Tokens Cap (`1500` डिफ़ॉल्ट) + Pair-safe History Pruning (`12` मैसेज)
  - टॉप बार में लाइव टोकन काउंटर
- **Termux RUN_COMMAND Plugin:**
  - Explicit `PendingIntent` + `TermuxResultReceiver`
  - 90s टाइमआउट, शेल-एस्केपिंग, आउटपुट ट्रंकेशन (`1500` chars) और `glTF` हेडर वैलिडेशन
  - Settings में लाइव परमिशन स्टेटस + **Test Termux & Sculta** डायग्नोस्टिक बटन

## GitHub Repo पर Push करके APK कैसे बनाएं
1. इस ज़िप को अनज़िप करें और `GG3DStudio/` के **अंदर की सभी फाइलें** (ताकि repo की जड़ में `settings.gradle.kts`, `app/`, और `.github/` सीधे दिखें) अपने नए GitHub repo में push करें।
2. GitHub repo के **Actions** टैब में **Build Debug APK** ऑटोमैटिक चलेगा।
3. बिल्ड पूरा होने पर **Artifacts -> GG-3D-Studio-Debug-APK** डाउनलोड कर लें।

## फ़ोन में एक बार Termux सेटअप
Termux (F-Droid वाला) खोलकर यह कमांड चलाएँ:
```bash
termux-setup-storage && pkg update -y && pkg install -y nodejs && npm install -g sculta-3d && mkdir -p ~/.termux && grep -q '^allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings
```

इसके बाद **GG 3D Studio -> Settings** में जाकर:
1. **API Preset** चुनें, API Key डालें और **Test API** -> **Save Settings** करें।
2. **Termux Perm** और **Storage Perm** चालू करें।
3. **Test** बटन दबाकर देखें कि `sculta` मिल रहा है और `--help` में कौन से फ्लैग हैं। ज़रूरत हो तो **CLI Template** (`sculta {script} -o {output}` या `npx sculta-3d {script} -o {output}`) और **Extra Sculta Syntax Notes** अपडेट कर दें।

## पूरी तरह ऑफ़लाइन 3D प्रीव्यू (Optional)
डिफ़ॉल्ट रूप से `sculta_viewer.html` `<model-viewer>` CDN से लोड करता है। ऑफ़लाइन प्रीव्यू के लिए `model-viewer.min.js` को `app/src/main/assets/model-viewer.min.js` में रखें और `sculta_viewer.html` के `<script src=...>` को `./model-viewer.min.js` कर दें।
