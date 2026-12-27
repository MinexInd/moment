# Changelog

All notable changes to this project will be documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-27

### Added
- Client-side `.moment` gameplay recorder with zstd/deflate segment compression, crash salvage, instant shadow clip buffer (`F9`), highlight bookmarks (`F8`), and automatic save on world disconnect.
- First-person and Free Cam replay playback with HUD, inventory/container screen capture, chat drafts, deterministic pause freeze, and smooth nanosecond pose interpolation.
- Dear ImGui studio UI with bundled Inter and JetBrains Mono fonts, procedural vector icons, Moment Library, resizable Inspector and Timeline splitters, Shaders/Packs overrides with Iris isolation, and custom export overlays.
- Live imported-music preview inside Moment Studio using a dedicated JavaSound stream (native PCM `.wav` playback plus FFmpeg decoding with `atempo` speed matching for `0.25x`-`4x`).
- Offline FFmpeg video exporter supporting MP4/MKV, hardware encoder probing (NVENC, AMF, QSV, VideoToolbox, libx264/libx265/SVT-AV1), power-of-2 motion blur blending, optional live render preview toggle, and mixed game/music audio with soft-knee limiting.
- Multi-recording project sequences with trim, split, reorder, per-segment speed (`0.25x`-`4x`), undo history, and drag-and-drop music import.

### Fixed
- Synced Debugify's `MC-118740` `visualAttackStrengthTicker` during replay and export so the crosshair attack cooldown bar no longer stays stuck at 0%.
- Aligned music track `offsetMs` to use `adelay` in FFmpeg exports so timeline placement, live preview, and rendered audio match.
- Preserved multi-recording filenames, labels, and per-clip durations during export sanitization.
- Prevented re-entrant Dear ImGui frame assertions when starting exports, switching recordings, or reloading shaders from ImGui buttons.
- Isolated Moment's `ImGuiContext` and OpenGL state for compatibility alongside Axiom, Sodium, and Iris.
- Kept environment keyframe dragging stable across sorting and cleared stale keyframe selection when clicking empty timeline space.
- Added `normalize=0` to FFmpeg `amix` so combining game audio and music preserves full volume, and respected delayed sound ticks during export.
- Guarded `ClientPlayNetworkHandler` sound/screen depth counters with MixinExtras `@WrapMethod` so exceptions cannot leave them stuck.
- Prevented active clip clone jobs from racing with recording buffer discard on disconnect.
- Reverted unsaved live shader previews when closing the Shaders & Packs screen.
- Loaded existing project metadata when exporting raw recordings from the library.
