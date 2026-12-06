# Chest Finder

Light, 100% client-side Fabric mod for Minecraft Java 26.3. Works on any server or Realm; nothing is needed server-side.

**How it works:** the client only ever sees the contents of containers you open. Chest Finder remembers what was inside every chest, trapped chest, barrel and shulker box you open (double chests count as one), saved per world/server in `config/chestfinder/`. Press **I** (rebindable) to open the search menu, type an item name, and click a result to copy its coordinates and print them in chat. Results are sorted by distance.

- Mod Menu settings: toggle chests / barrels / shulker boxes, show other dimensions, clear saved data.
- Saved entries for blocks that are gone (in loaded chunks) are cleaned up automatically when you open the menu.
- Ender chests are ignored. Items nested inside shulker boxes are not indexed.
- Information can be out of date if someone else changes a chest after you last opened it.

## Build
Needs Java 25. Fill in `loader_version`, `loom_version`, `fabric_api_version`, `modmenu_version` in `gradle.properties` from https://fabricmc.net/develop, add the Gradle wrapper (`gradle wrapper`), then `./gradlew build`. The jar lands in `build/libs/`.
