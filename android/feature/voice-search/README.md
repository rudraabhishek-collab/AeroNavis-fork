# `:feature:voice-search`

Jetpack Compose UI and state management for voice destination search and 11-language settings (`#141`).

## Responsibilities
- **Mic & Recording State**: Manages `IDLE`, `RECORDING`, `TRANSCRIBING`, `READY_TO_EDIT`, and `ERROR` states with graceful microphone permission handling (`NOT_REQUESTED`, `GRANTED`, `DENIED_CAN_RETRY`, `PERMANENTLY_DENIED`).
- **Editable Transcript**: Allows the driver to review and edit the recognized transcript before submitting to `:core:maps:search` (`SearchSession`), with manual text entry fallback when offline or denied.
- **11-Language Selector & Local Persistence**: Supports all 11 Indian languages (`en-IN`, `hi-IN`, `bn-IN`, `gu-IN`, `kn-IN`, `ml-IN`, `mr-IN`, `od-IN`, `pa-IN`, `ta-IN`, `te-IN`) and persists the selected language locally via `VoiceLanguagePreferenceStore`.
