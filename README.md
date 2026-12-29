# Nexus Base Finder

Fabric client mod for a base-finding challenge in a private Minecraft world.

## Supported builds
- Minecraft Java **1.21.11** — `versions/1.21.11`
- Minecraft Java **26.4.1** — `versions/26.4.1`

Each version has its own Gradle project and GitHub Actions build. Java 21 is required for 1.21.11; Java 25 is required for 26.4.1.

## Three customizable keybinds
Open **Options → Controls → Key Binds → Nexus Base Finder** to reassign them:
- **R** — open the scanner report
- **V** — toggle continuous scanning
- **B** — toggle player highlighting

## First implementation milestone
- Scans a 64 × 64 block area around the player, within the currently loaded client world and a 48-block vertical band.
- Reports chests, trapped chests, ender chests, beds, barrels, crafting tables, shulker boxes, furnaces, smokers and anvils with coordinates.
- Caps each scan at 500 results and sorts results by distance.
- Can apply the vanilla glowing outline to other player entities already known to the client.
- Scanning repeats every 2 seconds while enabled.

## Important limits
This is a **client-side** mod. It only sees chunks and player entities the server has already sent to the client. It does not force-load chunks or reveal remote/unloaded data. Player highlighting depends on the server/client permitting the entity glow state. Through-wall coloured block outlines, the red group-connection rope and a graphical radar panel are not implemented in this first milestone yet.

## Build
Run `gradle build` inside either version folder. GitHub Actions also builds both versions and uploads the JARs as workflow artifacts.
