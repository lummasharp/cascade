# Cascade

**Hold a key, mine the whole vein.** Cascade is a vein-mining mod for Fabric with clean visuals, mining shapes you can resize on the fly, and server-side limits and costs.

Cascade must be installed on **both the server and the client** (singleplayer just works).

![A diamond vein outlined with marching ants, ready to mine](https://cdn.modrinth.com/data/AZCMTkY5/images/fa311ccac8eacf82f575abc2385702186a9faf76.png)

## Features

- **Vein mining.** Hold <kbd>Left Alt</kbd> and break a block: every connected block of the same kind goes with it. Ore variants (stone and deepslate) count as one vein.
- **Live preview.** While you hold the key, the blocks that will break are outlined with crisp marching-ants dashes, plus a block counter next to the crosshair.

  ![Shapeless mode outlining 64 stone blocks](https://cdn.modrinth.com/data/AZCMTkY5/images/7a420f780db74b64e70da8d3ecaddf02c09a52f7.png)

- **Wave breaking.** Blocks break outward from where you hit in a quick wave, instead of all at once.
- **Shapes.** Tap <kbd>Left Alt</kbd> to open the shape menu: Shapeless, 3×3 Tunnel, 1×2 Tunnel, Staircase and Flat. No cursor: just flick the mouse toward a shape and click.
- **Pick the size.** Hold <kbd>Left Alt</kbd> and scroll (or scroll in the shape menu) to set how many blocks, how deep, how many steps or how wide. Each shape remembers its own size.

  ![The shape menu over a blurred background](https://cdn.modrinth.com/data/AZCMTkY5/images/fda1a6f1bfd919ff8ca84da3549eac3763193828.png)

  ![A clean 3×3 tunnel dug in one go](https://cdn.modrinth.com/data/AZCMTkY5/images/295919ede44ba3056f345e1bcfea8f52cf870050.png)

- **Right-click actions.** Hold the key and right-click with a hoe, axe or shovel to till, strip or make paths in the chosen shape, or right-click a grown crop to harvest and replant the whole field.
- **Tidy drops.** Everything you mine drops at the first block, spread out a little so items don't stack inside each other.
- **Fair costs.** No cost, hunger, XP, or both, with configurable amounts per block. Creative players can be exempt.
- **Tool safety.** Optionally only vein mine with the right tool, and stop before your tool breaks.
- **Settings screen.** Press <kbd>K</kbd> (or use Mod Menu) for a full settings screen. Server operators can change the server's limits and costs from inside the game.

  ![The Cascade settings screen](https://cdn.modrinth.com/data/AZCMTkY5/images/c448ce8876fd9beff41e222649593b6f7d475eaa.png)

## Server settings

Stored in `config/cascade.json`, editable in-game by operators, reloaded with `/cascade reload`.

| Setting | Default |
| --- | --- |
| Max blocks per vein | 64 |
| Max range | 16 |
| Connect diagonals | on |
| Merge ore variants | on |
| Require correct tool | on |
| Protect tool from breaking | on |
| Cost | hunger, 0.25 per block |
| Wave breaking | on |

The server's limits always win: players can pick smaller sizes, never bigger ones.

## Requirements

- Minecraft 26.2
- Fabric Loader 0.20.1+
- Fabric API
- Mod Menu (optional)
