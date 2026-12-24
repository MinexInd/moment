# Contributing

Thanks for contributing to Moment. Keep changes focused, minimal, and consistent with the codebase.

## Environment

- Minecraft `1.21.11` with Fabric Loom and Yarn mappings
- Java `21`
- Run `./gradlew build` before opening a pull request

## Engineering Conventions

- **Client-only scope**: Moment targets `"environment": "client"`. Do not introduce dedicated-server dependencies or block the Netty thread.
- **Boundary validation**: Validate user-editable JSON, file paths, and command inputs at the boundary rather than scattering checks inside hot render or tick paths.
- **Error handling**: Do not add empty `catch` blocks or mask I/O errors silently. Log expected fallbacks at `debug` or `warn`.
- **Logging & strings**: Use plain ASCII punctuation in log messages and runtime UI strings (`-`, `|`, `ms`). Keep startup quiet.
- **ImGui & rendering**: Route replay/world/shader transitions triggered from ImGui callbacks through `ImGuiBackend.runAfterFrame(...)` to prevent re-entrant `flipFrame` assertions, and keep Moment's `ImGuiContext` isolated from other ImGui mods such as Axiom.
- **Mixins**: Keep mixin classes thin and delegate logic to plain Java helpers. Use MixinExtras (`@WrapMethod` / `@WrapOperation`) when pairing enter/exit state guards so exceptions never leave thread-local counters stuck.
- **License headers & assets**: Avoid adding external binaries or fonts without proper attribution in `THIRD_PARTY_NOTICES.md`.

## Submitting Changes

1. Branch from `main` with one logical change per pull request.
2. Describe the problem, the fix, and how you verified it in-game.
3. For bug fixes, include reproduction steps, Minecraft/Fabric versions, and relevant log lines.
