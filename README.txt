# Abyssal Ascent Resync (Forge 1.20.1)

**Fixes inventory/Curios/mana desync after Immersive Portals dimension changes by sending a server-side respawn + snapback.**  
Press **F8** to trigger a resync. Works in single-player and on servers (install on both).

## How it works
- Client sends `/aarultrahardresync`.
- Server reflect-calls PlayerList#respawn, then teleports you back to the same coords/rotation.
- Rebuilds container & HUD state so your inventory and stats are correct.

## Install
- Forge: **1.20.1 (47.x)**  
- Put the jar in **both** client and server `mods/`.

## Keybind
- **F8** → “Resync (Ultra-Hard Server Respawn)”
- Change in *Options → Controls → Key Binds*.

## Permissions
MIT License. Do whatever; please keep the copyright & license text.

## Known notes
- Requires both sides to have the mod (client & server).
- Adds keybind + one command: `/aarultrahardresync` (no-op perms limit, all players can use).
