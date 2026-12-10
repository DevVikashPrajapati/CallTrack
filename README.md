# Vault Calls (Android)

Contacts dikhata hai, call lagata hai, har call (incoming/outgoing) record karta hai, call khatam hote hi recording
aapke Vault server par upload karta hai (Calls tab) aur server ke confirm karne ke baad phone se delete karta hai.
Ek hi app hai, alag se Shizuku install nahi karna.

## Kaise kaam karta hai
| Hissa | File | Reference |
|---|---|---|
| Phone ke andar ADB client (wireless debugging, 127.0.0.1) | `AdbHelper.kt` | Shizuku |
| Shell (uid 2000) helper jo call audio capture karta hai | `RecorderServer.kt`, `FakeContext.java` | ShizuCallRecorder, scrcpy |
| Call detect, record start/stop | `CallMonitorService.kt` | |
| AAC compress, upload, retry | `Aac.kt`, `Uploads.kt`, `UploadWorker.kt` | |

## Setup (ek baar)
1. APK install karein, saari permissions Allow karein, battery ko "Unrestricted" karein.
2. Wi-Fi + Developer options > Wireless debugging ON. App mein **Pair** dabakar 6 digit code notification mein likhein.
3. Settings mein server URL aur token (Vault > Profile > Generate new token), phir **Test connection**.
4. Home par Auto-record ON.

Xiaomi/Poco: pairing ke baad bhi permission error aaye to Developer options mein "USB debugging (Security settings)"
ON karein, aur app ko Autostart allow karein.

## Zaroori baatein
- Phone restart ke baad helper dobara start karna padta hai. Pehle successful Start ke baad app Wi-Fi milte hi
  ye khud karne ki koshish karti hai (wireless debugging bhi khud ON karti hai).
- Developer options mein "USB debugging" ON rakhein, taaki Wi-Fi chhodne par helper chalta rahe (phone par depend).
- Call audio capture Android version aur phone maker par depend karta hai. Khamosh aaye to Settings mein
  audio source badlein.
- Server abhi HTTP par hai: token aur recording bina encryption ke jaate hain.
- Samne wale ko batakar hi record karein. Sirf personal sideload ke liye.
