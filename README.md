# PPuchaRanked

PPuchaRanked is a client-side Fabric mod for Minecraft 1.21.11 that brings a competitive 1v1 PvP platform directly into the game. It connects to the PPuchaRanked backend for matchmaking, match history, profiles, leaderboards, loadouts, friends, and private duels.

## Features

- **Ranked and Unranked 1v1 queues** with real-time matchmaking over WebSocket.
- **Kits:** Sword (Bo3/FT2), Axe (Bo3/FT2), and UHC (Bo1) with kit-specific rules, including Golden Heads and UHC resources (water, lava, blocks).
- **ELO rating system** with 10-match calibration for new players.
- **Loadout Editor** with stack splitting, movable 1×4 armor layout, and per-kit loadouts.
- **Match History & Details** with ending inventories, item durability, kit-specific statistics, and Bo3 round scores.
- **Friends & Private Duels** with friend requests, animated toasts, player blocking, and private duel invites with an optional `show_hp` flag.
- **Leaderboards, Player Search, Profiles**, and `/draw` voting with a damage-based time-limit tiebreak.
- **Custom Arenas** with 3D snapshots (`auto_build: false`).

## Requirements

- Minecraft `1.21.11` (Fabric)
- Fabric Loader `0.20.1` and Fabric API
- Java 21 or newer

## Closed Alpha

PPuchaRanked is currently in closed alpha. Join the community and get alpha access instructions on Discord: [https://discord.gg/9ezPMcgpXz](https://discord.gg/9ezPMcgpXz).

## Building from Source

The default build targets the local development backend at `http://127.0.0.1:8080`. To build against the PPuchaRanked production backend:

```bash
./gradlew build -PppcrApiBaseUrl=https://ppcr.bargcraft.top
```

The WebSocket URL is derived automatically from `ppcrApiBaseUrl` (`https` becomes `wss://…/ws`, `http` becomes `ws://…/ws`). You can override it explicitly with `-PppcrWsUrl=wss://example.com/ws`.

The built mod jar and sources jar are placed in `build/libs/`.

## Network & Privacy

- **Authentication:** the mod authenticates the player with the PPuchaRanked backend using Mojang's `joinServer` session handshake (`MinecraftSessionService.joinServer`). The game session access token is never sent to the PPuchaRanked backend.
- **Backend connection:** the mod uses HTTP for profiles, leaderboards, match history, loadouts, friends, and invites, and keeps a WebSocket connection for real-time events and matchmaking.
- **Configuration:** endpoints can be overridden in `config/duelranked.json` (`api_base_url`, `ws_url`, `auth_mode`, `server_id`) or with Java system properties. Default build endpoints are embedded at build time from `ppcrApiBaseUrl` / `ppcrWsUrl`.
- **Telemetry:** error telemetry is strictly **opt-in** and **disabled by default**. It can be enabled in the mod's Settings screen ("Send error reports"). When enabled, only technical mod errors are sent to `POST /api/v1/telemetry/error`; local OS home-directory paths are masked, and the player name is attached only while authenticated and in game. Local logs stay on your machine in `logs/duelranked.log`.

## License

PPuchaRanked is free software licensed under the GNU General Public License v3.0 or later (**GPL-3.0-or-later**). See [LICENSE](LICENSE) for the full license text.
