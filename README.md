# GG 3D Studio v1.1.0 (Strict MVVM + GG Code API Import/Export + Sculta)

Standalone Android Kotlin + Jetpack Compose app built on strict MVVM with GG Code-style multi-profile API management, universal JSON Import/Export, OpenAI-compatible + Gemini Native protocol support, HTTP 429 auto-fallback, and isolated Termux `sculta-3d` execution (`generate_3d_model` tool only).

## v1.1.0 API Upgrades
- Multi-profile API Manager (`ApiProfile`, `ApiBackupCodec`) with Add / Edit / Duplicate / Delete / Set Active / Test / Fetch Models (`/models`).
- Universal JSON Import/Export (`Import File`, `Paste JSON`, `Export` with optional API keys toggle) supporting `profiles`, `providers`, `apis`, arrays, provider dictionaries, `apiKeys` maps, single flat objects, and nested backups.
- Preview dialog before import with Merge vs Replace mode and masked key display.
- Quick API Profile Switcher right from the Studio top bar.
- Both `OPENAI_COMPAT` (`/chat/completions`) and `GEMINI_NATIVE` (`generateContent`) support, preserving `thought_signature` / `extra_content` and `reasoning_content` (and stripping them cleanly when switching providers).
- Automatic fallback to the next enabled profile on HTTP 429 rate limit.
- Automatic migration from v1.0.0 single-key preferences.
