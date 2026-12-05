# Zidi Alarm

Strict alarm app for Android. The alarm does not stop until the target is completed.

## Version

- **v1.6.1** (versionCode 8) — latest, crash fix for the gradient background

## Features

- Alarm with loud custom wake-up voices
- Step counter target — walk the set number of steps to stop the alarm
- GPS target guard
- Device admin / target guard so the alarm cannot be dismissed easily
- 30-day target lock, custom time, glassmorphism UI

## Tech

- Kotlin, Android Gradle Plugin 8.2.1, compileSdk 34, minSdk 24, targetSdk 34
- Package: `com.zidialarm.app`

## Build

```bash
./build.sh
```

The APK is built to `output/`. APKs are not committed to this repo.

## Note

Voice files (`app/src/main/res/raw/*.mp3`) and launcher icons (`app/src/main/res/mipmap-*/`) are binary assets and are not included in this text-only push — add them back from the local project before building.
