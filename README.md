# HaloPvP

Paper PvP plugin source plus an optional matching resource pack.

## Custom textures
The `resource-pack` folder contains nine original pixel-art halo icons and leather-helmet item-model overrides. Zip the contents of `resource-pack` so `pack.mcmeta` is at the ZIP root, then host it as your server resource pack. Players must accept the pack to see the icons.

**Important visual limitation:** these model overrides customize the halo item in inventory, hotbar, and hand. Vanilla player armor rendering still uses the leather-helmet armor layer when worn. A true floating 3D ring above the player's head needs a separate display-entity feature and is not included in these item icons.

## Build
Run `mvn clean package` with the Java version required by your Paper build, then put `target/HaloPvP-1.0.0.jar` in `plugins/` and restart.
