# GG 3D Studio v1.2.0 (Strict MVVM + GG Code API + Auto-Synced Sculta Docs)

## v1.2.0 Fixes & Upgrades
- **WebView 3D Preview Fix:** Set explicit `MATCH_PARENT` `LayoutParams` + `#0F1117` dark background on `WebView` and `100vw x 100vh` fixed layout in `sculta_viewer.html` (fixes white screen & clipped preview controls).
- **Auto-Sync Sculta Syntax Reference:** Automatically extracts exact `sculta --help`, `sculta eval --help`, built-in docs, and package markdown/examples from installed `sculta-3d` in Termux and injects them into the AI system prompt so AI stops guessing syntax.
- **Permanent Termux `code 126` Protection:** `TermuxBridge` wraps `sculta` calls via a Node-aware bash function so `/usr/bin/env` shebang errors never happen even after `npm update`.
- **Smart Retry & Default CLI:** Default CLI template updated to `sculta eval --strict --scene --out {output} {script}`, failing script line context returned to AI, and Loop Breaker slider expanded to `1..6` (default `5`).
