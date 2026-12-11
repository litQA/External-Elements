# Changelog

## 2026.0-1.2.2.1-beta

### Additions

- The element list of a type opens behind a progress window. The icons of the type are prepared on a worker thread
  while the window shows what it is doing, so a library with many elements no longer freezes the main window.
- Tiles carry a check box. Shift clicking a check box selects the range up to the tile that was clicked last, and the
  new *Delete checked* button removes every selected element after one confirmation.
- The *Action* column of the jar import preview has a drop down in its header that sets the action of every row at once.

### Changes

- The version of the plugin is written as `2026.0-…` and the archive is named `external_elements-2026.zip`, because the
  line covers the 2026.0 to 2026.3 release and a `2026.x` archive name would collide with a future minor release.

### Bugfixes

- A model that references a texture of the game itself, such as a pumpkin slab that reuses the pumpkin textures, lost
  those faces and showed only a fragment of its geometry. Textures under `minecraft:` are now read from the installed
  game first, then from the texture set MCreator ships, and only then from the data list sprite of that entry.

## 2026.x-1.2.1.9-beta

### Changes

- Block and item icons are rendered from the model of the jar instead of painted from a single texture. The renderer
  follows blockstate or item model to parent model to texture, so stairs, slabs, fences, walls, carpets, torches,
  cross and crop plants and fully custom JSON models show the silhouette seen in game. Parent models of the game
  itself are approximated with their real geometry, and the faces are shaded the way the isometric inventory view
  shades them.
- A texture that is not found for a model face no longer leaves a hole: the face is skipped and the remaining faces
  still render, and a model that yields no geometry falls back to the flat texture the previous build used.

### Bugfixes

- Mod names decoded from the jar lost every non-ASCII character, so a localized display name was stored as a run of
  `\uXXXX` escapes. Names are now decoded as the escaped UTF-16 the mod descriptor uses.
- Plants with a cross model produced an empty icon, because a plane seen edge on cannot be drawn through an affine
  transform. The faces are now rasterised per pixel.

## 2026.x-1.2.0.0-beta

### Additions

- The element list is drawn as tiles: icon, display name truncated to two lines, the registry name as tooltip. The
  grid reflows between two and three columns with the window width.
- A search field above the tiles filters by display name and registry name, case insensitively. The tile that adds a
  new element is never filtered, and an empty result shows a hint instead of a blank list.
- *Import from jar* lists the blocks, items, enchantments and biomes of a mod jar in a preview window. The scan reads
  the mod descriptor for the mod id and name, the English language file for the names, the blockstates and item
  models for the registry names, and follows blockstate to model to texture for the icons, so assets that are not
  named after the element are found as well. Nothing is written until *Import*: entries that already exist are
  listed but not selected, and a previewed entry can be created, updated or given an extra version row.
## 2026.x-1.0.1.26-beta

### Bugfixes

- The plugin failed to load on MCreator 2026.3, because the diagnostic added in the previous build called a data
  list method whose return type changed between releases. It now reads the same cache in every release.

## 2026.x-1.0.1.25-beta

### Changes

- Added a diagnostic startup log line for every external block and item: what MCreator itself resolves for the
  Java column, the registry column, and whether the entry is in the data list. This separates "wrong registry
  name" from "wrong mapping" without reading generated sources.

## 2026.x-1.0.1.24-beta

### New Content

- Per-generator registry names: an element carries a table of rows, each naming a generator
  (`neoforge-1.21.8`, `datapack-1.14.x`, ...) with the registry name to use there. The table lives in the
  collapsible *Advanced settings* section with *Add row*, *Add current version* and *Remove row*.
- Data pack generators fall back to the `neoforge`, `forge` and `fabric` row of the same Minecraft version, then to
  any row of that version, so a single data pack row is rarely needed.
- A row keyed with `x` as patch version (`neoforge-1.21.x`) covers every patch release of that minor version.

### Changes

- Elements are identified by an internal random id, so renaming the registry name keeps the references of a
  workspace intact and two elements may share one registry name.
- The advanced table lists the generator and the registry name only; the java expression of an external element
  is derived from the Minecraft version and loader of the workspace instead of being typed by hand.
- The library file is written as format 3, and files of earlier builds are migrated on load.

### Fixes

Fixed 3 bug(s).

- Opening the element manager failed with an ArrayIndexOutOfBoundsException, because the editor still configured the column that the java expression used to occupy.
- MCreator loaded the plugin only when its build number matched exactly, so other builds of
  2026.1, 2026.2 and 2026.3 ignored it entirely.
- Procedures that referenced an external block, item or enchantment did not build, because the generated java
  expression did not match the Minecraft version of the workspace.
