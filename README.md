# ColorBlocks

![ColorBlocks](https://github.com/fasterNL/ColorBlocks/raw/main/.github/preview.png)

ColorBlocks adds painting of single pixels right over real blocks. You can paint!

Discord - https://discord.gg/m2eq8BkCXM (и да, он полностью поддерживает русский язык :3)

### Requirements

* Paper / Purpur / Spigot - 1.20.4 and newer
* Java - 17 or newer

### How it works

* Each face of a block is divided into pixels, 16x16 by default (`pixels_per_surface`). The block stays real, the paint lies over it
* Pixels are drawn with TextDisplays. `default` - a display per rectangle of one color, no resource pack needed. `resourcepack` - always one display per face (`color_type`)
* Brushes, the spray can, the fill and the eraser are set up in `items.yml` or in game - `/cb item menu --edit`
* A dye in a craft changes the item color, crafts are in `recipes.yml`
* Paint stays until the server restarts, for the given time or until it is destroyed (`color_block_lifetime`)
* With the [LogPhysics](https://github.com/fasterNL/LogPhysics) plugin the paint falls together with the tree, only in the `resourcepack` mode

### Commands

* `/cb reload` - reloads the plugin
* `/cb item menu [--edit]` - opens the item menu
    * `-e, --edit` - with editing, offers to save `items.yml` when the menu closes
* `/cb item <item> give [player]` - gives the item
* `/cb item <item> craft [stage]` - opens the craft stage in a window
* `/cb clear <block|chunk|radius:<blocks>|all>` - removes paint
* `/cb clear player <player>` - removes the paint of the player
* `/cb undo [1-20]` - undoes the last strokes of the player
* `/cb info` - shows plugin information
* `/cb update <config> [action]` - updates the config. Without `<action>` resets it, the command has to be repeated
    * `all` - adds new / removes old keys, updates descriptions and values. Your values and items stay
    * `new / outdated <key> description|value` - the same for one key
    * `language ru|en` - switches the language of the descriptions

### Permissions

* `colorblocks.*` - every permission
* `colorblocks.command.<name>` - commands: `reload`, `item`, `item.edit`, `give`, `craft`, `clear`, `undo`, `info`, `update`. Operators by default, `undo` - everyone
* `colorblocks.use.<item>` - painting and erasing with the item. Everyone by default
* `colorblocks.craft.<item>` - crafting the item. Everyone by default
* `colorblocks.erase.others` - erasing the paint of other players. Operators by default
* `colorblocks.limit.<N>` - maximum number of loaded faces of a player. Granted manually only
