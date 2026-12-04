# Moment

Client-side gameplay recorder, replay editor, and offline video exporter for Fabric 1.21.11.

Instead of encoding raw video frames during gameplay, Moment writes compressed network and client state into `.moment` files with minimal frame-time impact. Recordings can be played back in-game, trimmed and edited with camera keyframes, and rendered offline with FFmpeg.

## Features

- Low-overhead capture (`F7` / `Shift+R` toggle, `F9` instant clip buffer, `F8` highlight bookmarks)
- First-person playback including HUD, inventory/container screens, cursor, and chat, plus Free Cam (`V`)
- Studio (`M`) with timeline trim/split/speed segments, spline camera paths, visual effects, and audio tracks
- Offline frame-paced MP4/MKV export with hardware encoder probing and game/music audio mixing

## Building

```bash
./gradlew test build
```

Run the live client integration test:

```bash
./gradlew runClientGameTest
```

## License

Licensed under the [MIT License](LICENSE).
