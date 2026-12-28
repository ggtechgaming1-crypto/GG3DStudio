# GG 3D Studio v2.1.0 — Free Google Colab GPU + Hybrid 3D Studio

## v2.1.0 Upgrades
- **Direct Free Google Colab T4 GPU Integration:** Ready-to-run notebook shipped in `colab_server/GG3DStudio_Colab_GPU.ipynb` — open directly from Settings via **Open Colab GPU** button (no Termux bridge, no Hugging Face 503 errors, no paid API required).
- **Zero-Timeout Async Job Queue:** `Cloud3DClient` now uses `POST /jobs` + live polling (`GET /jobs/{id}`) + `GET /download/{id}.glb` for Colab GPU servers (eliminates Cloudflare Tunnel 100s 524 timeouts and displays real stage-by-stage progress).
- **Photo-to-3D + Text-to-3D on Free T4 GPU:** TripoSR (vertex-colored `.glb`, ~15s, with Colab-safe `skimage` marching cubes fallback & upright Y-up game orientation) + SD-Turbo Text-to-Image concept stage + optional Hunyuan3D-2mini.
- **One-Tap Setup Helpers:** **Open Colab GPU**, **Paste URL**, and rich `/health` GPU/engine detection in Settings.
