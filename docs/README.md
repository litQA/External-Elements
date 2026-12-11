# External Elements

A MCreator plugin that keeps a workspace independent library of blocks, items, enchantments and biomes that are
defined by other mods and data packs. The library is shared by every workspace of the same MCreator installation,
so an element has to be described once: display name, registry name, icon and, when the registry name changes
between loader versions, one row per generator.

## Supported versions

| Plugin branch | MCreator | Java |
|---|---|---|
| `2026.0` | 2026.1 – 2026.3 | 21 (toolchain), 25 at runtime |

The plugin reads the MCreator API at build time only; it is not bundled.

## Installation

1. Build the plugin (see below) or take a released ZIP.
2. Copy `external_elements-2026.zip` into the `plugins` directory of the MCreator installation.
3. Start MCreator; the *External Elements* menu appears in the main menu bar.

## Using the library

Every kind has its own window; the layout is the same in all four.

- The left column shows the elements as tiles. The first tile always adds a new element, the search field above the
  tiles filters by display name and registry name, and the tiles reflow between two and three columns as the window
  is resized. Hovering a tile shows its registry name.
- The right column holds the settings of the selected element: display name, registry name, icon and, when the
  registry name differs between loader versions, one row per generator. *Default* restores the built-in icon of the
  kind; *Upload file* takes a PNG and stores it centre-cropped to a square 32×32 image inside the library.
- *Import from jar* reads a mod jar and lists the elements it declares. The list is a preview: nothing is written
  until *Import* is pressed, and entries already in the library are not selected. The imported version is the
  generator of the open workspace, so the import needs a workspace. The *Action* header of the preview sets the
  action of every row at once.
- Opening a kind shows a progress window while the icons of that kind are prepared, and the tiles carry a check box
  for deleting several elements at once. Shift clicking a check box selects the range up to the tile clicked last.
- Imported icons are rendered from the model of the jar, so a block shows the shape it has in game: a stair stays a
  stair, a plant keeps its cross silhouette and a custom JSON model keeps its own geometry. Models that the jar does
  not ship, such as the parent models of the game, are rebuilt from their known geometry; a block without usable
  model data falls back to its flat texture, and an item falls back to its item sprite.

The library is written when an element is saved, imported or deleted, and the elements become visible to every
workspace of the installation immediately.

## Building

The MCreator API is not part of this repository, so the build needs a path to an installation:

```bash
gradle jar \
  -PmcreatorApiJar=/path/to/mcreator/mcreator.jar \
  -PmcreatorLibDir=/path/to/mcreator/lib
```

`MCREATOR_API_JAR` and `MCREATOR_LIB_DIR` are read when the properties are omitted. The result is
`build/libs/external_elements-<mcreator version>.zip` with `plugin.json`, the classes, the resources and
`LICENSE` at the archive root.

## Configuration

The plugin stores its library in a single JSON file under the MCreator user folder
(`<user folder>/.litqa/external_elements/library.json`, format 3). The file is created on first save and earlier
formats are migrated on load. Icons are embedded in that file as base64 encoded images, so the folder holds no
other files.

The plugin does not use the network. It writes only inside its own user folder. The only files it reads outside the
MCreator installation are the textures of a locally installed game, used to render the faces of a model that
references a `minecraft:` texture.

## License

CC BY-NC 4.0, see `LICENSE`. The source is this repository; the plugin does not bundle third-party libraries.
