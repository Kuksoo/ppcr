# Changelog

All notable changes to PPuchaRanked are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0-alpha.2] - 2026-12-29

### Added

- Minecraft rank tiers (`Copper I-III`, `Iron I-III`, `Gold I-III`, `Emerald I-II`, `Diamond I-II`, `Netherite`) with vanilla item icons.
- Rank badges and progress bar to the next tier in `ProfileScreen`, compact rank badges in `LeaderboardScreen`.
- Scissor-clipped vertical slide promotion/demotion animation in `MatchResultScreen`.

### Changed

- Rebranded visible mod UI and metadata from PPCR to PPuchaRanked.
- Updated default closed-alpha Discord invite URL.

### Removed

- Dead code, unused `DuelSession` getters, unused `maven-publish` config, and duplicated UI helpers.

## [0.1.0-alpha.1] - 2026-12-29

Initial closed-alpha release of the PPuchaRanked client mod for Minecraft 1.21.11 (Fabric).

### Added

- Ranked and Unranked 1v1 matchmaking queues with real-time WebSocket matchmaking and reconnect handling.
- Game kits: Sword (Bo3/FT2), Axe (Bo3/FT2), and UHC (Bo1) with Golden Heads, UHC resources, and kit-specific rules.
- ELO rating engine with 10-match calibration for new players.
- Loadout Editor with per-kit loadouts, stack splitting, and movable 1×4 armor layout.
- Match History and Match Details screens showing ending inventories, durability, kit-specific stats, and Bo3 round scores.
- Friends system with friend requests, animated toast notifications, and player blocking.
- Private duel invites with optional `show_hp` sharing.
- Leaderboards, Player Search, and player profiles.
- `/draw` voting with a damage-based time-limit tiebreak.
- Custom Arena support with 3D arena snapshots (`auto_build: false`).
- Closed Alpha access dialog with Discord invite link.
- Automated Mojang `joinServer` authentication handshake, with asynchronous execution and backoff on failure.
- Client settings screen with opt-in error telemetry (disabled by default).
- Build-time configuration of default API and WebSocket endpoints via `-PppcrApiBaseUrl` and `-PppcrWsUrl` Gradle properties.
- Cross-platform Gradle build and GitHub Actions workflow with Java 25.

### Changed

- Rebranded the client UI to PPuchaRanked with a custom mod icon.
- Telemetry is now strictly opt-in instead of enabled by default during alpha/beta.
- Unified Alpha whitelist tooling and updated the Discord invite link.
- Default endpoints are embedded at build time into `duelranked-build.properties`, with local development fallbacks.
- Removed the hardcoded local JDK path from `gradle.properties`.

### Fixed

- Fixed server list ping (SLP) handshake length and status request packet handling in the hub screen.
- Measured real end-to-end node ping using Minecraft SLP ping/pong.
- Synced and cleared stale `IN_MATCH` state when processing `AUTH_OK` after a WebSocket reconnect.
- Confirmed player blocks, handled friend removal events, and fixed toast mouse input.
- Stacked invite toasts and queued accepted duel invites while in a match.
- Showed Ranked Hours status and handled `RANKED_CLOSED` responses in the queue screen.
- Disabled invite call-to-action when offline.
- Masked local OS home-directory paths in telemetry and limited player-name attachment to authenticated in-game sessions.
- Cleaned Modrinth metadata in the mod descriptor.

### Security

- Enforced online-mode authentication on deployment.
- Limited automatic re-authentication on expired sessions to avoid request storms.
- Local logs are kept locally in `logs/duelranked.log`; telemetry only sends technical error reports when explicitly enabled.

[0.1.0-alpha.2]: https://github.com/Kuksoo/ppcr/compare/v0.1.0-alpha.1...v0.1.0-alpha.2
[0.1.0-alpha.1]: https://github.com/Kuksoo/ppcr/releases/tag/v0.1.0-alpha.1
