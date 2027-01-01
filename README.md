# MeshLink — Offline Bluetooth + WiFi Multi-Hop Mesh Messenger & Caller

**Created by [Akash Dehariya](https://akashdehariya.github.io/Akash-Dehariya/)**

**MeshLink** एक नेटिव Android ऐप (Kotlin + Jetpack Compose + Material 3) है जो **बिना इंटरनेट, बिना SIM कार्ड और बिना किसी सर्वर** के काम करता है।

## Download APK
👉 **[Releases से लेटेस्ट APK डाउनलोड करें](https://github.com/akashdehariya/MeshLink/releases/latest)**

*(हर पुश पर GitHub Actions ऑटोमेटिकली `MeshLink-v1.0.0-release.apk` और `MeshLink-v1.0.0-debug.apk` बिल्ड और अपलोड करता है।)*

---

## मुख्य फ़ीचर्स (Features)
- **Bluetooth + BLE + WiFi Direct + WiFi LAN / Hotspot Mesh:**
  - **Google Nearby Connections (`P2P_CLUSTER`)** — Bluetooth Classic, BLE और WiFi Direct को अपने-आप मिलाकर क्लस्टर मेश बनाता है।
  - **WiFi LAN / Hotspot Socket Mesh (`NsdManager` mDNS + TCP `45455`)** — बिना Google Play Services वाले फ़ोनों और लोकल हॉटस्पॉट पर भी तेज़ कनेक्शन।
- **Multi-Hop High-Range Relay Router (`MeshRouter`):**
  - अगर **फ़ोन A** और **फ़ोन C** दूर हैं लेकिन बीच में **फ़ोन B** है, तो फ़ोन B **अपने-आप एन्क्रिप्टेड पैकेट फ़ॉरवर्ड (relay)** करके रेंज बढ़ाता है।
  - `TTL` हॉप लिमिट, डुप्लीकेट सप्रेशन (`seenCache`), रूट पाथ ट्रैकिंग, और **ऑफ़लाइन स्टोर-एंड-फ़ॉरवर्ड क्यू (DTN)**।
- **रियल ऑडियो और वीडियो कॉल (100% ऑफ़लाइन):**
  - **Audio Call:** 16 kHz लो-लेटेंसी फुल-डुप्लेक्स PCM स्ट्रीम (`AudioRecord` + `AudioTrack`), म्यूट, स्पीकरफ़ोन, रिंगटोन, कॉल टाइमर।
  - **Video Call:** Camera2 लाइव स्ट्रीम (फ्रंट/बैक कैमरा स्विच, कैमरा ऑन/ऑफ़, PiP लोकल प्रीव्यू, लो-डेटा मोड)।
- **चैट, फ़ोटो, फ़ाइल और वॉइस नोट्स:**
  - `#Mesh-All` ब्रॉडकास्ट रूम + डायरेक्ट 1-ऑन-1 चैट।
  - **ECDH P-256 + AES-256-GCM End-to-End Encryption** (🔒 हर डायरेक्ट मैसेज पर असली एन्क्रिप्शन)।
  - फ़ोटो शेयरिंग (ऑटो कंप्रेशन / डेटा सेवर), फ़ाइल शेयरिंग, **वॉइस नोट रिकॉर्डर (AAC/M4A)**, और **वन-टैप सेव/डाउनलोड (`Downloads/MeshLink`)**।
  - डिलीवरी ACK (`✓` / `✓✓`), हॉप काउंट बैज, और ऑफ़लाइन रिसेप्शन।
- **लाइव मेश रडार मैप:** एनिमेटेड Compose Canvas टोपोलॉजी मैप, रियल-टाइम पैकेट पल्स, पिंग टेस्ट (RTT), और रूट लॉग।
- **SOS इमरजेंसी बीकन:** अधिकतम TTL (`10`) हाई-प्रायोरिटी अलर्ट, वाइब्रेशन और साउंड के साथ (+ वैकल्पिक GPS लोकेशन)।
- **बैकग्राउंड रिले सर्विस:** स्क्रीन बंद होने पर भी मेश को जीवित रखती है (`Foreground Service`)।
- **SQLite लोकल डेटाबेस** + **हिंदी / English** इंस्टेंट टॉगल + **JSON बैकअप एक्सपोर्ट**।

## Developer
- **Akash Dehariya**
- Website / Portfolio: **https://akashdehariya.github.io/Akash-Dehariya/**
- GitHub: **https://github.com/akashdehariya**

## License
MIT License — Copyright (c) 2027 Akash Dehariya
