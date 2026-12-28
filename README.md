# GG 3D Studio v2.0.0 — Hybrid Mobile 3D Studio (Cloud 3D + Sculta Local)

Strict MVVM Android Kotlin + Jetpack Compose app built for mobile game developers who want ready-to-use `.glb` models without touching Blender.

## Two Built-in 3D Engines
1. **Cloud 3D (Meshy-level Characters, Weapons & Reference Photo -> 3D Copy):**
   - **Meshy AI v2** (`Text-to-3D` + `Image-to-3D` with base64 photo upload, PBR textures, GLB export)
   - **Tripo3D v2** (`Text-to-3D` + `Image-to-3D` via multipart upload, low-poly game face limit, PBR GLB)
   - **fal.ai Queue API** (`fal-ai/trellis`, `tripo3d/tripo/v2.5/image-to-3d` — Reference Photo -> 3D)
   - **Custom / Colab GPU Server** (`POST /generate`, template included in `colab_server/gg3d_colab_server.py`)
   - Optional **Hindi/Hinglish -> English 3D Prompt Auto-Optimizer** powered by your GG Code Chat API profile.
2. **Sculta Local (Offline/Free via Termux):**
   - Strict single-tool AI loop (`generate_3d_model`), auto-synced Sculta docs, permanent Node shebang wrapper, and Loop Breaker.

## Game-Ready Workflow
- 360° dark `<model-viewer>` preview with Grid / Rotate / Reset controls.
- **Export .GLB** directly to your game folder via Android SAF.
- **Three.js** button copies ready-to-paste `GLTFLoader` code.
- **Mixamo** shortcut opens Mixamo to auto-rig & add walk/punch/kick fight animations without Blender.
- **Import .GLB** inside Models sheet to preview any external `.glb` file.
