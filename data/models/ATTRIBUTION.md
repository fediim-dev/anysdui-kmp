# 3D Model Assets Attribution & Provenance

This directory contains demo 3D model assets for AnySDUI multiplatform testing and demonstration.

## Assets

### Box.glb
- **Source**: [KhronosGroup/glTF-Sample-Assets (Models/Box)](https://github.com/KhronosGroup/glTF-Sample-Assets/tree/5bad5aaa0bbb5d0f9cdc934e626f27d0df1e79b8/Models/Box)
- **Commit SHA**: `5bad5aaa0bbb5d0f9cdc934e626f27d0df1e79b8`
- **Copyright**: © 2017 Cesium
- **License**: [CC-BY-4.0](https://creativecommons.org/licenses/by/4.0/)
- **File Size**: 1,664 bytes
- **SHA-256**: `ed52f7192b8311d700ac0ce80644e3852cd01537e4d62241b9acba023da3d54e`

### Box.usdz
- **Derived from**: `Box.glb`
- **License**: [CC-BY-4.0](https://creativecommons.org/licenses/by/4.0/)
- **File Size**: 3,251 bytes
- **SHA-256**: `03373b21b6a86e42f28b091b5534f306ccbd728761d500b8bf595f8e7730404d`
- **Conversion Tool**: Blender 4.5.12 LTS (headless)
- **Conversion Command**:
  ```bash
  /Applications/Blender.app/Contents/MacOS/Blender --background --python-expr \
    'import bpy; bpy.ops.wm.read_factory_settings(use_empty=True); bpy.ops.import_scene.gltf(filepath="data/models/Box.glb"); bpy.ops.wm.usd_export(filepath="data/models/Box.usdz")'
  ```
