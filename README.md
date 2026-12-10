# Vault Calls (Android)

Contacts dikhata hai, call lagata hai, call ke dauran mic se record karta hai, call khatam hone par recording
aapke Vault server par upload karta hai (Calls tab mein dikhti hai) aur phone se delete kar deta hai.

## APK banana
**GitHub Actions:** is folder ko ek (private) GitHub repo mein push karein. Actions tab > "Build APK" chalega,
phir artifact `VaultCalls-debug-apk` download karein, zip kholkar `app-debug.apk` phone par install karein.
**Android Studio:** folder open karein > Build > Build APK(s).

## Setup
1. Vault kholein > Profile > "Generate new token" > copy.
2. App kholein > Server settings: URL `http://140.238.243.24`, token paste.
3. Saari permissions Allow karein. Battery optimisation ko app ke liye "Unrestricted" kar dein.

## Zaroori baatein
- Android 10+ third-party apps ko call ki dusri taraf ki awaaz record nahi karne deta. App mic se record karti hai:
  **speaker on** rakhein, warna sirf aapki awaaz aayegi. Kuch phones mein mic call ke dauran band ho sakta hai.
- Auto-record ON dabane ke baad har incoming aur outgoing call record hoti hai (app band ho tab bhi, notification dikhegi). Phone restart ke baad ek baar app kholkar ON dabana padega.
- Server abhi HTTP par hai: token aur recording bina encryption ke jaate hain. HTTPS lagane ke baad
  `usesCleartextTraffic` hata dein.
- Call recording ke liye samne wale ki sahmati zaroori hai. Play Store par aisi app allow nahi, sirf personal sideload.
