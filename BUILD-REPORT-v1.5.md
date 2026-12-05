# Zidi Alarm v1.5 — Build Report (26 Nov 2026, ~23:43 IST)

## Kya badla (user ne manga tha — 2 cheezein)

### 1. Purani voices DELETE, nayi Hindi voices
- DELETE: `voice_rude1.mp3` ("Utho, uth re, kitna mota ho raha hai.") aur
  `voice_rude2.mp3` ("Jaldi uth, warna wajan kam nahi hoga tera.") — APK me ab kahin nahi hain.
- NAYI (same voice vdc_NOID29, language hi, speed 100 — pehle wali proven voice):
  1. `voice_wake1.mp3` — "Jaldi uth, subah ho gayi hai, jaldi uth!" (4.64 s)
  2. `voice_wake2.mp3` — "Utho, subah ho gayi hai, ab aur mat so." (2.90 s)
  3. `voice_wake3.mp3` — "Jaldi utho, ab walk par chalo, sau kadam poore karo." (4.74 s)
- Audit: faster-whisper base + tiny, dono models se teeno lines clean — saare shabd
  maujood, koi loop / English drift nahi.
- Rejected wording: pehla wake3 draft "din shuru ho gaya hai, sau kadam chalo"
  dono models me "shuru ho gaya" + "sau kadam" bigda hua suna — reword karke
  "ab walk par chalo, sau kadam poore karo" banaya, dono models clean.
- Processing: trailing silence trim + loudnorm I=-14 / TP=-1 / LRA=11.
  Final loudness mean -16/-21/-16 dB, max -1.4 dB — purani rude1 jaisi hi loud.
- CAUTION (galti se seekha): `silenceremove` filter is baar poora audio kaat raha tha
  (5 s → 0.58 s) — isliye measured `-t` trim + loudnorm use kiya, dobara verify kiya.

### 2. Target poora hone tak — no Clear Data escape, no uninstall
IMAANDAAR BAAT: Android kisi bhi normal app ko Clear Data ya Uninstall se 100%
rokne nahi deta. Jo possible hai, wahi banaya hai:
- **Uninstall lock (Device Admin):** `ZidiDeviceAdminReceiver` + `res/xml/device_admin.xml`
  + `BIND_DEVICE_ADMIN`. Admin ON ho to Android khud uninstall rok deta hai —
  pehle Settings > Security > Device admin apps se admin hatana padta hai.
  Admin hatana user ke haath me hi rehta hai, app use rok nahi sakti.
  App me naya button "UNINSTALL LOCK ON KARO" + status line (target poora hua ya baaki).
  `onDisableRequested()` par chetavni dikhti hai.
- **Clear Data backup-restore (`AlarmStateBackup`):** alarm setting (ON/OFF, time,
  aakhri baar kab poora hua, step progress) har badlav par
  `Documents/ZidiAlarm/zidi_alarm_backup.json` me bhi likhi jati hai (MediaStore).
  Clear Data internal data mitata hai, Documents ki file nahi mitata.
  App agli baar khulte hi (ya restart par BootReceiver se) check karti hai —
  internal setting gayab + backup mili to setting wapas + roz wala alarm dobara schedule.
- **Bachi hui limit (user ko bata di):** Clear Data ke baad agar app kabhi kholi hi
  na jaye aur phone restart bhi na ho, to alarm wapas nahi aayega — use OS koi app
  rok nahi sakti. Aur Device Admin ko Settings se hataya ja sakta hai.

## Verification (is VM par, phone par NAHI)
- `./build.sh` → BUILD SUCCESSFUL (1m 14s)
- APK: `output/zidi-alarm-1.5.apk`, 3.3 MB, md5 `3cfbd6299ee9516a57212490658e4eb0`
- `aapt2 dump badging`: package `com.zidialarm.app`, versionCode 6, versionName 1.5
- APK contents: `res/raw/voice_wake1/2/3.mp3` (sizes match processed files),
  `res/xml/device_admin.xml` present, **zero** `rude` files.
- Manifest (xmltree): `BIND_DEVICE_ADMIN` permission + `ZidiDeviceAdminReceiver`
  with `android.app.device_admin` meta-data — verified.
- Dex: `ZidiDeviceAdminReceiver`, `AlarmStateBackup`, `TargetGuard` classes present.
- Phone par test ABHI BAKI HAI — install karke test karna hai (neeche steps).

## Phone par test steps (user ke liye)
1. Purana Zidi Alarm UNINSTALL mat karo — v1.5 uske upar install karo (update).
2. App kholo → "TEENO NAYI VOICES SUNO" dabao — teeno nayi lines suno.
3. "UNINSTALL LOCK ON KARO" dabao → Device admin screen par Activate dabao.
   Status green hona chahiye: "Uninstall lock: ON hai".
4. TEST karo (10 sec, 10 steps) — nayi voices bajni chahiye, 10 steps par band.
5. Clear Data test (apni marzi se): Settings > Apps > Zidi Alarm > Storage >
   Clear data → app kholo → toast aana chahiye "Data clear hua tha — alarm ki
   setting backup se wapas laga di gayi hai" aur alarm time wapas 5:00 dikhna chahiye.
