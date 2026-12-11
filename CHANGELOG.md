# Changelog

## 2026.0-1.2.2.71-beta

### New Content

- The element list of a type opens behind a progress window that shows the icons being prepared, so a library with
  many elements no longer freezes the main window.
- Tiles carry a check box. Shift clicking a check box selects the range up to the tile that was clicked last, and the
  *Delete checked* button removes every selected element after one confirmation.
- The *Action* column of the jar import preview has a drop down in its header that sets the action of every row at once.

### Fixes

Fixed 1 bug(s).

- A block whose model reused a texture of the game itself, such as a pumpkin slab, showed only a fragment of its
  geometry in the icon.

## 2026.x-1.2.1.9-beta

### Changes

- Block and item icons are rendered from the model of the jar instead of painted from a single texture. The renderer
  follows blockstate or item model to parent model to texture, so stairs, slabs, fences, walls, carpets, torches,
  cross and crop plants and fully custom JSON models show the silhouette seen in game. Parent models of the game
  itself are approximated with their real geometry, and the faces are shaded the way the isometric inventory view
  shades them.
- A texture that is not found for a model face no longer leaves a hole: the face is skipped and the remaining faces
  still render, and a model that yields no geometry falls back to the flat texture the previous build used.

### Fixes

Fixed 2 bug(s).

- The display name of a mod that ships a localized name was listed as a run of `\uXXXX` escapes.
- A plant with a cross model produced an empty icon.

## 2026.x-1.2.0.0-beta

### New Content

- The element list is drawn as tiles: icon, display name truncated to two lines, the registry name as tooltip. The
  grid reflows between two and three columns with the window width.
- A search field above the tiles filters by display name and registry name, case insensitively. The tile that adds a
  new element is never filtered, and an empty result shows a hint instead of a blank list.
- *Import from jar* lists the blocks, items, enchantments and biomes of a mod jar in a preview window. The preview
  follows blockstate to model to texture for the icons, so assets that are not named after the element are found as
  well. Nothing is written until *Import* is pressed: entries that already exist are listed but not selected, and a
  previewed entry can be created, updated or given an extra version row.

## 2026.x-1.0.1.26-beta

### Fixes

Fixed 1 bug(s).

- The plugin did not load on MCreator 2026.3.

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

- Opening the element manager failed with an ArrayIndexOutOfBoundsException.
- MCreator loaded the plugin only when its build number matched exactly, so other builds of 2026.1, 2026.2 and
  2026.3 ignored it entirely.
- Procedures that referenced an external block, item or enchantment did not build.
