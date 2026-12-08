# 2.0.1 development audit / QA

## Implemented in the source (Android integration unverified)

| Area | Candidate implementation |
|---|---|
| Performance | GPU fragment shader, dedicated GL thread, on-demand render, adaptive preview up to 1536px, texture reuse, independent full-resolution export. |
| Undo/redo | Transaction coalescing for sliders, transform and mask gestures; bounded metadata history; document dimensions, layer assets and adjustment values retained. |
| Editable project | New UUID, original image files, atomic JSON autosave, ZIP project import/export; no thumbnail substitution. |
| Layers | Move, scale, rotate, opacity, blend, hide, lock, duplicate, reorder, delete, crop; text layers; duplicate reuses original source. |
| Color | Light, hue, warmth, tint, vibrance, HSL, fixed-control RGB/channel curves, three-way grading, standard-domain 3D LUT parser. |
| Creative | Grain, fade, vignette, threshold, halftone, duotone, black/white to alpha, single-slot adjustment preset. |
| Compositing | Smart Surface material presets, luminance-gradient displacement, 3×3 approximate mesh, lighting and detail transfer, alpha brush. |
| UI | Native Compose workspace, grouped tools, fine-step/reset buttons, zoom/pan, compare, layer list, local projects. |
| Export | PNG/JPEG/WebP and editable project, success only after encoder/write succeeds, error messages; SAF chooser. |

## Limitations / not yet finished

- Full Android build and device runtime not verified. This source is a development candidate, not a production-ready final APK.
- No guarantee of 60 FPS, low RAM or superior quality on actual device. No device benchmarks performed.
- Full-size framebuffers are used for export (not tiled rendering); explicit limits are 16 MP document, 24 MP aggregate visible source pixels, and device GPU texture size. May still hit memory limits on some devices. Large originals remain preserved in project storage.
- Preview uses RGBA8 sRGB and approximate color computations. True linear-light, wide-gamut/HDR, configurable high-precision render targets and complete color management are not implemented. Effects dependent on neighboring samples may differ slightly between preview and export.
- Surface deformation is approximate; no automated depth estimation, perspective homography UI, draggable mesh handles, cylindrical warp, object-aware occlusion, AI depth/semantic segmentation or physical materials. Manual alpha brush available. Brush coordinate conversion handles layer rotation/scale/flip but not precise inverse surface displacement.
- Parity expansion: 26 filter IDs (approximate effects, GPU previews); 12 legacy sticker artworks rasterized to PNG; 9 text template IDs with recreated styling; 13 samples; automatic/tap/logo/sky cutout using bounded Lab flood segmentation; brush, erase, marker, clone, local patch healing/removal, dodge/burn; RGB/HEX and tap-to-sample color; session history jumps and up to 20 session snapshots; undoable flatten; project favorites/thumbnail generation; metadata info. Android integration has not been built or exercised. Remaining differences: no magnified live color loupe, true content-aware inpainting, exact legacy sticker vector editing, pixel-identical filter/template appearance, persistent snapshots, configurable metadata retention, or verified project-thumbnail lifecycle. Image exports re-encode without copying original EXIF; editable project archives retain original assets. Brush replay currently decodes and processes on the render thread when the stroke changes, so its responsiveness must be profiled and improved before release.
- Detail/clarity/dehaze and blur are approximate shader operations, not advanced local-contrast or Gaussian algorithms. No local adjustment gradient masks, noise reduction, refine-edge analysis, texture library, import/export of multiple named presets, graphical curves or histogram yet.
- Autosave handles committed edits; crash during a pending edit can lose that gesture. Persisted history across restarts, asset garbage collection, migration of old thumbnail projects and recovery UI are not included. No explicit whole-panel apply/cancel model; gestures commit on completion, cancel on canvas touch cancellation, and undo is available.
- Android 26–27 BitmapFactory path has not been validated against EXIF orientation. App lifecycle while external picker is open, GPU context loss, scoped storage behavior and accessibility need device tests.
- No Rust/C++ because no measured CPU bottleneck justifies adding JNI or NDK at this stage. File JSON replaces Room in this candidate. UI currently English.

## Tests actually executed in sandbox

- `tests/run-core-tests.sh`: 19 passed, Kotlin 1.9/JDK 21. Includes real supplied LUT files.
- `tests/test-shaders.py`: GLES 3.2 Mesa llvmpipe, both programs compile/link, seven pixel tests (neutral image, alpha, opacity, surface luminance inheritance, grayscale, inverse color, zero filter strength). Software GL smoke test, not Android GPU or quality benchmark.
- Android compile: unavailable (Gradle/SDK absent). Standalone Kotlin syntax scan is not a full type check of Android/Compose files.

## GitHub CI

The new repository `khoirulzz/nalaro-pics` has a workflow initialization commit `47a2a9d42734a4e5b1a005226b49d5bb7980576f`. The complete source was not uploaded: direct Git failed DNS resolution and the GitHub connector does not accept a local ZIP upload. The workflow will run after source files are pushed to main. No APK exists yet. The repository is public.

## Mandatory device acceptance checklist before release

1. Gradle sync and assembleDebug; fix any Android/Compose compile errors. Install on an emulator or separate Android test device without risking existing data; use a distinct debug ID if necessary.
2. Import portrait JPEG with EXIF rotation, PNG alpha, WebP, small image, 12 MP, 48 MP. Confirm geometry and no silent asset resizing.
3. Drag adjustment sliders rapidly, measure frame timings and memory across 1/3/5 layers, test pinch and device rotation. Target p95 frame time < 16.7 ms where hardware allows; report actual measurements.
4. Verify undo/redo for each operation, including 100+ gesture changes, canceled gesture, resize, reorder, mask, locked layer, text and project switches.
5. Save project, kill app after saved status, reopen, confirm original assets/dimensions/masks/transforms; export and re-import project ZIP; try malformed ZIP/LUT and storage failure.
6. Test black/white and colored fabric mockups with pronounced folds, perspective and partial occlusion; compare against reference mockups and inspect edges at 100%.
7. Compare neutral and edited previews versus exported pixel values; test PNG transparency and JPG/WebP encoding. Test memory failure and GPU maximum texture limits.
8. Verify Android back, picker lifecycle, context recovery, split screen, rotation, keyboard, minimum touch targets, talkback and error messages.
9. Implement remaining migration and quality items, repeat regression testing, then sign with the production keystore and verify an in-place upgrade.
