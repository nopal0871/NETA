# NETA Architecture

## Planned modules

- app: Android application and UI
- core/model: shared track and source models
- core/search: search orchestration
- core/stream: stream resolution and quality selection
- core/player: Media3 playback integration
- core/database: Room persistence
- data: provider adapters and repositories

## Integration rule

Provider-specific code must not leak into the UI.
Search and stream providers will be accessed through internal interfaces.

BitChord integration is pending source audit.
InnerTubeX is not part of the intended final source stack.
