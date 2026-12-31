# AI Chat & Video — Android

Android version of the iOS app (octohide/rbr-ios-build, `ai-chat/`). Kotlin + Jetpack Compose.
It talks to the same backend: Firebase Cloud Function `ai` in project `nova-ai-2c830`
(`https://europe-west1-nova-ai-2c830.cloudfunctions.net/ai`), with an anonymous Firebase user.

- Package: `com.sdev.chatassistant`
- Build: Codemagic workflow `ai-chat-android` (debug APK). The wrapper is generated in CI.
- Needs `app/google-services.json` from Firebase (Android app `com.sdev.chatassistant`).

Steps: 1 chat (this) · 2 images and video · 3 templates · 4 Google Play Billing · 5 Play Store.
