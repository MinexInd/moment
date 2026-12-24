# Moment

Lightweight client-side gameplay recorder, Dear ImGui replay studio, and offline FFmpeg video exporter for Fabric 1.21.11.

Instead of encoding video during live play, Moment writes compressed network and client state into `.moment` files with minimal frame-time impact. Recordings can be reviewed in-game, trimmed and rearranged in Moment Studio, styled with shaders and resource packs, and exported offline at high frame rates.

## Requirements

- Minecraft `1.21.11`
- Fabric Loader `0.19.5+`
- Fabric API
- Java `21+`
- Optional: [FFmpeg](https://ffmpeg.org/) (auto-detected on `PATH` and standard install paths, configurable manually, or optionally downloaded into `moment/ffmpeg/` from the export dialog)
- Optional: Iris Shaders (for per-clip shader overrides)

Compatible with Sodium, Iris, and Axiom (uses an isolated Dear ImGui context).

## Usage

### Capture & Library Controls

| Key | Action |
|---|---|
| `F7` | Start or stop and save recording |
| `F8` | Drop a highlight bookmark |
| `F9` | Save an Instant Clip (15s to 5m rolling buffer) |
| `F10` | Open Moment Library |

### Studio & Replay Controls

| Key | Action |
|---|---|
| `M` | Open or close Moment Studio |
| `Space` / `J` | Play or pause replay |
| `O` | Cycle playback speed |
| `V` / `Shift+V` | Toggle Free Cam / Player POV or cycle camera mode |
| `S` / `B` / `Ctrl+B` | Split clip at playhead |
| `Delete` / `Backspace` | Delete selected clip or environment keyframe |
| `Ctrl+Z` | Undo last timeline edit |
| `Left` / `Right` | Step 1s (`Shift`: 0.1s) |
| `Ctrl+Scroll` | Zoom timeline |
| `F1` | Hide or show editor UI |
| `H` | Toggle shortcuts modal |

### Client Commands

- `/moment record` - Toggle live recording
- `/moment shadow` - Save an Instant Clip
- `/moment bookmark` - Drop a highlight bookmark
- `/moment play` - Play the latest recording
- `/moment stop` - Stop replay playback
- `/moment export` - Export the active or latest recording
- `/moment verify` - Decode-check the latest recording

### External System Interactions

For video export, Moment locates an existing FFmpeg binary (`PATH`, common install folders, or a user-specified directory). If FFmpeg is not found, the export screen offers an optional user-confirmed download into `moment/ffmpeg/`. Exports and recordings are stored under `moment/` in your Minecraft game directory.

## Building

```bash
./gradlew build
```

Built JARs are written to `build/libs/`.

## Credits & License

Licensed under the [MIT License](LICENSE). Third-party notices for bundled libraries and fonts are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
