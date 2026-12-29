# Nexus Base Finder

Fabric client-side base-location helper for private Minecraft worlds.

## Controls
Open **Options → Controls → Key Binds → Nexus Base Finder** to change either key:
- **R — Player highlights:** toggles the vanilla glowing outline on other players visible to your client.
- **B — Base highlights:** scans nearby loaded chunks and draws coloured outlines around likely base blocks: chests, trapped/ender chests, beds, barrels, crafting tables, shulker boxes, furnaces, smokers and anvils.

## How base highlighting works
When B is enabled, the mod scans a 64 × 64 horizontal area around you and 49 vertical block levels around your Y position, refreshing every 2 seconds. It highlights up to 180 nearby detected blocks at once and stores up to 500 detections.

## Important limitations
This is a client-side mod. It can only inspect chunks already loaded and sent to your client. It cannot locate blocks in unloaded chunks, bypass server protections, or guarantee that a detected block belongs to a player base. Player outlines depend on what the server/client permits.

## Supported builds
- Minecraft Java 1.21.11 (versions/1.21.11, Java 21)
- Minecraft Java 26.4.1 (versions/26.4.1, Java 25)

Each version has a separate Gradle project. GitHub Actions builds both and uploads installable JAR artifacts.
