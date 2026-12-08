# Nalaro Pics 2.0.1 — native development candidate

Package `id.nalaro.pics` · versionCode 201 · minSdk 26 · targetSdk 34 · compileSdk 35.

**Important:** This archive is SOURCE ONLY. It is not a signed APK or a verified Android release. The original 1.2.0 source was inspected and preserved separately. The new app is a native rewrite, not a patched WebView. It retains the supplied icon, fonts, LUTs, and sample assets. This parity expansion restores numerous legacy tools, but some implementations are approximate and full feature parity is not verified. The new candidate must pass an Android build and physical-device QA before replacing the working 1.2.0 installation.

## Build

Requirements: JDK 17, Gradle 8.9, Android SDK Platform 35, Android build tools 35.0.0, internet access to Google/Maven repositories for initial dependency resolution. No NDK is required.

Open the directory as a project in Android Studio, configure the SDK and sync. Alternatively configure `ANDROID_HOME` (or `local.properties` with `sdk.dir`), then run:

```bash
./build-apk.sh
# equivalent: gradle :app:assembleDebug
```

Expected debug APK: `app/build/outputs/apk/debug/app-debug.apk`. This is **not** an already produced artifact. The GitHub Actions workflow is supplied and was initialized in `khoirulzz/nalaro-pics`. The complete source still needs to be uploaded. It triggers on source pushes to `main` or `native-v2`, or manually via Actions. No APK has been produced.

For Windows: `gradle.bat :app:assembleDebug` from the project directory. Use Android Studio to generate a Gradle wrapper if desired. The wrapper JAR is not included because it was not available in the sandbox. Release signing requires the original keystore to update an installed 1.2.0 with the same package ID. A debug-signed APK may be rejected as an update. **Do not uninstall 1.2.0 before backing up your original photos and any projects you can export.** The old thumbnail-only project store cannot be losslessly migrated. A separate development applicationId suffix is an option for side-by-side testing; this source intentionally retains the original applicationId for eventual production compatibility.

## New architecture

- `EditorCore.kt`: immutable document state, independent layer assets, transaction-based history, bounded metadata budget, commands, transform mapping.
- `ProjectStore.kt`: original image files, atomic JSON project manifest, editable `.pfproj` ZIP import/export, Android decoding, text rasterization.
- `GpuRenderer.kt`: dedicated GLSurfaceView render thread, GLES3 ping-pong framebuffers, adaptive preview, GPU texture cache, independent full-resolution export, alpha preservation.
- `assets/shaders/`: GLSL ES 3.00 adjustment, compositing, HSL, fixed-point curves, grading, filters, mesh deformation, material lighting and texture transfer.
- `MainActivity.kt`: native Compose Material 3 workspace, tool groups, slider fine steps, layer controls, pinch/fit, project browser, file pickers, autosave and export.
- `Cube.kt`: validated standard-domain 3D `.cube` parser; bundled LUTs reused.

No WebView, network permission, remote service, or external AI. No Rust/C++ introduced before profiling indicates a need. File-based JSON instead of Room; Android Storage Access Framework instead of MediaStore for export, so the user chooses the destination and Android 26–28 need no broad storage permission.

## Smart Surface usage (candidate)

1. Open a background image (for example a black T-shirt mockup).
2. Use Add image to import a transparent PNG logo or graphic.
3. Transform: drag, scale, rotate, set opacity/blend/crop.
4. Surface: choose FABRIC, choose SCREEN_PRINT/DTG/VINTAGE/EMBROIDERY. Adjust displacement, texture, light and edge integration.
5. Set 3×3 mesh control point offsets to refine the shape manually. Mask: erase/restore occluded portions with a brush.
6. Export PNG for transparency or JPEG/WebP. Export Project for editable layers.

The shader uses luminance-gradient displacement, multi-scale background shading/detail, approximate inverse mesh mapping and material-inspired ink effects. It cannot recover true 3D geometry from one photo; no depth model, automatic material segmentation, physically accurate ink/embroidery simulation or guaranteed photorealism. Controls need tuning with representative photos. Mesh offsets currently use sliders, not on-canvas draggable control points.

## Verification and remaining work

See `QA_AND_LIMITATIONS.md` and `tests/`. Local pure Kotlin tests and Mesa OpenGL ES 3 shader tests passed. No Android SDK, Gradle or signing tools were present; downloads failed DNS resolution. Android compilation, install, integration testing, actual-device performance measurements and release signing remain unverified.
