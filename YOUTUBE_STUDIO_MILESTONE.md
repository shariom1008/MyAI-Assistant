# AURIX YouTube Studio — Milestone 1

This change adds a separate native Android `YouTubeStudioActivity` and a drawer entry in the existing AURIX app.

## Included
- Opens **AI YouTube Studio** from the AURIX navigation drawer.
- Shorts topic field.
- Editable Hindi starter-script template with a clear fact-check reminder.
- Local draft save/restore using `SharedPreferences` (`aurix_youtube_studio`).
- Hindi text-to-speech preview using the Android device's installed TTS voice.

## Not included yet
- Live topic research or source verification.
- AI-generated final scripts (requires an AI service/API and a safe key-management approach).
- Automatic visual retrieval/generation or video rendering.
- Thumbnail generation and SEO research.
- YouTube OAuth, upload, scheduling, or publishing.

The existing Firebase authentication flow, AURIX voice service, wake phrase, and original UI class are not intentionally modified. `MainActivity` only gains one drawer entry, and the manifest registers the new internal activity.

## Build
Open the project in Android Studio and run **Build > Make Project**. The supplied archive does not include a Gradle wrapper, and this environment did not have Gradle installed, so a full Android build could not be run here. Test on-device, especially Hindi TTS availability.
