"""
GG 3D Studio — Free Google Colab GPU Server Template (Custom / Colab GPU mode)
Run in a free T4 GPU Colab notebook if you want free Image-to-3D using open-source models
(e.g. Hunyuan3D-2 / TripoSR) and paste the cloudflared URL into GG 3D Studio Settings.

Example Colab Cell:
  !pip install -q fastapi uvicorn pillow trimesh pyngrok
  # Install your chosen 3D model (e.g. Hunyuan3D-2 or TripoSR) and plug it into generate_glb_bytes()
"""
import base64
import io
from typing import Optional
from fastapi import FastAPI, HTTPException
from fastapi.responses import Response
from pydantic import BaseModel

app = FastAPI(title="GG 3D Studio GPU Bridge")

class GenerateRequest(BaseModel):
    prompt: str = ""
    image_base64: Optional[str] = None
    model: str = "hunyuan3d"
    pbr: bool = True
    low_poly: bool = True
    format: str = "glb"

@app.get("/health")
def health():
    return {"status": "ok", "service": "gg3d-colab-bridge"}

@app.post("/generate")
def generate(req: GenerateRequest):
    if not req.image_base64 and not req.prompt.strip():
        raise HTTPException(status_code=400, detail="Provide prompt or image_base64")
    # Plug in Hunyuan3D-2 / TRELLIS / TripoSR inference here and return raw .glb bytes:
    #   glb_bytes = your_pipeline.run(...)
    #   return Response(content=glb_bytes, media_type="model/gltf-binary")
    raise HTTPException(
        status_code=501,
        detail="Wire your Colab GPU 3D pipeline (Hunyuan3D-2 / TRELLIS / TripoSR) inside generate()."
    )
