# rscd-toolkit

One desktop application for building and managing an RSCD world: item and
wieldable definitions, NPC definitions with their drop tables, NPC spawns and
wander radii, the landscape itself, sprites, and animations.

It is the successor to three separate tools that shipped with the RSCD v25
source (the RSC Map Editor, the RSCD Sprite Editor, and the RSC Customizer XML
editor) and to the internal Python data tooling that produced the shipped
data files — one program, one project model, no copy-pasting XML between
editors.

## What it edits

The toolkit points at an `rscd-server` checkout and edits that server's own
authoritative files:

| Data                      | File                                             |
|---------------------------|--------------------------------------------------|
| Items                     | `conf/server/defs/ItemDef.xml.gz`                |
| Wieldable stats/looks     | `conf/server/defs/extras/ItemWieldableDef.xml.gz`|
| Skill data + extras       | `conf/server/defs/extras/*.xml.gz` (all of them) |
| NPCs + drop tables        | `conf/server/defs/NPCDef.xml.gz`                 |
| NPC spawns + radius       | `conf/server/locs/NpcLoc.xml.gz`                 |
| Shops                     | `conf/server/locs/Shops.xml.gz`                  |
| Prayers, spells, tiles    | `conf/server/defs/{Prayer,Spell,Tile}Def.xml.gz` |
| Animations                | `cache_data/Animations.xml.data`                 |
| Sprites                   | `cache_data/Sprites.xml.data`                    |
| Textures                  | `cache_data/Textures.xml.data` (+ Sprites)       |
| Landscape                 | `cache_data/Landscape.xml.data`                  |

There is no second master. Where the same data exists both server-side
(`conf/server/defs/*.xml.gz`) and client-downloadable (`cache_data/*.xml.data`),
the toolkit writes the server copy and syncs the cache copy in the same save —
the drift between those two files is a real, player-visible bug class (spell
ids are wire-level: a client and server whose SpellDef tables disagree cast
different spells than the player clicked, and nothing throws).

Every file is backed up (`<name>.pre-toolkit`) the first time a session writes
to it.

## Adding an NPC (and why ids only ever grow)

**Add NPC…** on the NPCs tab appends a definition and tells you the id it
landed on — that id is what quest code and `NpcLoc` spawns refer to, so it is
the one number worth writing down. You can start from a copy of whichever NPC
is selected (the usual case: quest NPCs are nearly always "another one of
those, with a different name") or from a plain human.

An NPC id is not a stored field. `EntityHandler.getNpcDef(id)` is a straight
`npcs[id]` array index into the document, on the server and in the client
alike, so **the array position *is* the id**. That has two consequences the
toolkit enforces rather than documents-and-hopes:

- **Append only.** Inserting in the middle would renumber every NPC after it,
  silently repointing every spawn and every piece of quest logic at a different
  monster. New definitions go on the end; nothing else moves. (The same rule as
  `AnimationDef` below, for the same reason.) An NPC added by mistake can be
  removed again while it is still the highest id and still has no spawns —
  that is undo, not deletion.
- **1024 is a hard ceiling**, and it is the wire format, not storage:
  `NpcPositionPacketBuilder` writes the type as `addBits(n.getID(), 10)` and
  the client reads the same 10 bits back. Id 1024 would be truncated in
  transit and arrive as a different monster, without anything throwing. The
  toolkit refuses the append instead.

A new NPC needs the new `NPCs.xml.data` to reach players before they can see
it — until then the client falls back to NPC #24, an ordinary man, for any id
it cannot resolve.

## How the appearance system works (why Animations matter)

Worth writing down because all three editors this replaces left it undocumented:

- A wielded item's on-character look is `ItemWieldableDef.sprite`, which is not
  a sprite id — it is an **index into the AnimationDef array**.
- The client (`mudclient.loadEntity`) walks the AnimationDef array in order.
  Each **unique name** gets a block of 27 sprite slots loaded from the `entity`
  archive inside `Sprites.xml.data`: 15 base walking/standing frames, +3 more
  if `hasA`, +9 combat frames if `hasF`. Entries whose name repeats an earlier
  entry share that entry's frames and differ only by `charColour` tint — that
  is how one set of `squareshield` frames serves every metal.
- Consequence one: the AnimationDef array is positional. **Append, never
  insert** — inserting shifts every wieldable's `sprite` index after it.
- Consequence two: a brand-new look (say, a kite shield that no longer borrows
  the square shield's frames) is exactly three edits: new frames in the entity
  archive, appended AnimationDef entries (one per colour), and repointed
  `ItemWieldableDef.sprite` values. The toolkit's Animations module does all
  three together.

## Layout

```
src/org/rscd/toolkit/
  Main.java              application shell; discovers modules by class name
  Module.java            what a module is: a name and a Swing component
  project/ServerProject.java   the rscd-server checkout being edited; paths,
                               backups, atomic writes
  io/                    XmlObjects-compatible reader AND writer, gzip load/save
  archive/               Jagex archive (Sprites.xml.data) pack/unpack
  sprite/                RSC sprite pixel format encode/decode
  modules/               one package per editor tab
```

The XML reader matches `rscd-server`'s XmlObjects byte-for-byte in what it
accepts; the writer produces documents that XmlObjects reads back identically.
The server itself deliberately has no XML writer ("if definitions ever need
writing again, that is a tool" — PersistenceManager.java). This is that tool.

## Building and running

You need a **JDK 8 or newer**, nothing else — no libraries to fetch.

```
git clone https://github.com/RSCD-Community/rscd-toolkit.git
cd rscd-toolkit
./run.sh      # Windows: run.bat
```

The first run builds `rscd-toolkit.jar` itself, then launches. Every script
checks its own prerequisites and says in plain words what is missing and where
to get it. (`./build.sh` / `build.bat` rebuild by hand.)

**Clone it beside your server.** The toolkit edits an
[`rscd-server`](https://github.com/RSCD-Community/rscd-server) checkout, and by
default it looks for one at `../rscd-server` — two sibling folders and it just
works. Editing a server that lives somewhere else:

```
./run.sh /path/to/that/server
```

The toolkit is a desktop (Swing) application, so it needs a graphical session —
on a headless box the launcher says so rather than crashing.

## The rest of the project

| Repository | What it is |
|---|---|
| [`rscd-server`](https://github.com/RSCD-Community/rscd-server) | The game and login daemons, and the files this toolkit edits. |
| [`rscd-community-client`](https://github.com/RSCD-Community/rscd-community-client) | The desktop client players use. |
| [`rscd-www`](https://github.com/RSCD-Community/rscd-www) | [rscd-community.org](https://rscd-community.org) — account manager, forums, hiscores, beastiary, the 2003 manual, and browser play. |

## Licence

**Apache-2.0.** Full text in [`LICENSE`](LICENSE), attribution in
[`NOTICE`](NOTICE) — this tool reimplements what the three RSCD v25 editors
did, but contains none of their code.

RuneScape is a trademark of Jagex Ltd. This project is not affiliated with or
endorsed by Jagex. See
[what this project claims and does not](https://rscd-community.org/about/).
