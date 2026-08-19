package org.rscd.toolkit.modules.items;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.rscd.toolkit.archive.JagArchive;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.ItemDef;
import org.rscd.toolkit.io.defs.ItemLoc;
import org.rscd.toolkit.io.defs.ItemWieldableDef;
import org.rscd.toolkit.project.ServerProject;
import org.rscd.toolkit.sprite.RscSprite;

/*
 * The Swing-free half of the Items module: loading, appending and saving
 * ItemDef[] and the id -> ItemWieldableDef map, plus dirty tracking. Kept
 * apart from ItemsModule/the panels so a headless test can load a project
 * and assert on the data without constructing a single JComponent.
 *
 * Two independent dirty flags because they are two independent documents
 * with two independent save targets (see README's "no second master" for
 * ItemDef; ItemWieldableDef has no cache twin at all).
 */
public class ItemsData {

   /**
    * mudclient.java's own SPRITE_ITEM_START: inventory icons share
    * Sprites.xml.data with entity frames but occupy a completely different
    * numbering region, addressed as SPRITE_ITEM_START + ItemDef.sprite (not
    * ItemDef.sprite directly -- confirmed against every one of this
    * checkout's 1291 items, all 1291 resolve at this offset and only 793
    * resolve without it, the rest being coincidental hits against the
    * low-numbered entity-frame block).
    */
   private static final int SPRITE_ITEM_START = 2150;

   private final ServerProject project;
   private final Defs defs;
   private ItemDef[] items;
   private HashMap<Integer, ItemWieldableDef> wieldables;
   private boolean itemsDirty;
   /**
    * Edited wieldables, tracked separately from the wieldables map so
    * saveWieldables() can re-read the CURRENT on-disk file and apply only
    * these on top -- the Animations module's "Used by" panel edits this same
    * ItemWieldableDef.xml.gz independently (linking/unlinking an item from
    * an animation), so blindly dumping this module's whole in-memory map
    * would silently clobber whichever module saved second. Same reasoning,
    * same shape, as dirtyIconBytes below. Value null means "this id was
    * removed" (a tombstone -- distinct from absent, which means "not dirty").
    */
   private final Map<Integer, ItemWieldableDef> dirtyWieldables = new HashMap<Integer, ItemWieldableDef>();

   /** conf/server/locs/ItemLoc.xml.gz -- ground-item spawns, one list for the whole world. */
   private List<ItemLoc> itemLocs;
   private boolean itemLocsDirty;

   /** Sprites.xml.data, lazily unpacked -- see loadIcons(). */
   private List<JagArchive.Entry> spriteEntries;
   private Map<Integer, JagArchive.Entry> spriteEntryById;
   /**
    * Edited icon bytes, tracked separately from spriteEntries so saveIcons()
    * can re-read the CURRENT on-disk archive and apply only these on top --
    * Animations' frame panel shares this same physical file with its own
    * independent in-memory copy, so blindly repacking spriteEntries wholesale
    * would silently clobber whichever module saved second.
    */
   private final Map<Integer, byte[]> dirtyIconBytes = new HashMap<Integer, byte[]>();

   public ItemsData(ServerProject project) {
      this.project = project;
      this.defs = new Defs(project);
   }

   @SuppressWarnings("unchecked")
   public void load() throws IOException {
      items = (ItemDef[]) defs.load(project.def("ItemDef.xml.gz"));
      wieldables = (HashMap<Integer, ItemWieldableDef>)
         defs.load(project.defExtra("ItemWieldableDef.xml.gz"));
      itemsDirty = false;
      dirtyWieldables.clear();

      List<Object> rawLocs = (List<Object>) defs.load(project.loc("ItemLoc.xml.gz"));
      itemLocs = new ArrayList<ItemLoc>(rawLocs.size());
      for (Object o : rawLocs) {
         itemLocs.add((ItemLoc) o);
      }
      itemLocsDirty = false;
   }

   public ItemDef[] items() {
      return items;
   }

   public ItemDef item(int id) {
      return items[id];
   }

   public HashMap<Integer, ItemWieldableDef> wieldables() {
      return wieldables;
   }

   /**
    * Refreshes non-dirty entries from disk first -- so opening an item here
    * after the Animations tab linked/unlinked it elsewhere this same session
    * shows that change instead of this module's startup-stale copy. Without
    * this, editing an unrelated field on a since-relinked item would silently
    * write the stale sprite value straight back over Animations' change on
    * the next Save (every WieldablePanel field commits the whole object).
    */
   public ItemWieldableDef wieldableFor(int itemId) {
      refreshWieldablesFromDiskExceptDirty();
      return wieldables.get(Integer.valueOf(itemId));
   }

   @SuppressWarnings("unchecked")
   private void refreshWieldablesFromDiskExceptDirty() {
      HashMap<Integer, ItemWieldableDef> onDisk;
      try {
         onDisk = (HashMap<Integer, ItemWieldableDef>) defs.load(project.defExtra("ItemWieldableDef.xml.gz"));
      } catch (IOException e) {
         return; // best-effort -- keep working off the in-memory copy if disk is unreadable
      }
      for (Map.Entry<Integer, ItemWieldableDef> e : onDisk.entrySet()) {
         if (!dirtyWieldables.containsKey(e.getKey())) {
            wieldables.put(e.getKey(), e.getValue());
         }
      }
      for (Integer id : new ArrayList<Integer>(wieldables.keySet())) {
         if (!onDisk.containsKey(id) && !dirtyWieldables.containsKey(id)) {
            wieldables.remove(id);
         }
      }
   }

   /** Read-only-until-replaceIcon load of Sprites.xml.data; safe to call repeatedly, cheap to skip if already loaded. */
   public void loadIcons() throws IOException {
      if (spriteEntries != null) {
         return;
      }
      byte[] archiveBytes = Files.readAllBytes(project.cache("Sprites.xml.data").toPath());
      spriteEntries = JagArchive.unpack(archiveBytes);
      spriteEntryById = new HashMap<Integer, JagArchive.Entry>();
      for (JagArchive.Entry e : spriteEntries) {
         spriteEntryById.put(Integer.valueOf(e.nameHash), e);
      }
   }

   /** The archive id this item's inventory icon actually lives at -- see SPRITE_ITEM_START's own comment. */
   public int iconArchiveId(ItemDef def) {
      return SPRITE_ITEM_START + def.sprite;
   }

   public int iconArchiveIdFor(int spriteNumber) {
      return SPRITE_ITEM_START + spriteNumber;
   }

   /** Null if this archive id has no entry. */
   public RscSprite icon(int archiveId) {
      JagArchive.Entry e = spriteEntryById.get(Integer.valueOf(archiveId));
      return e == null ? null : RscSprite.decode(e.data, null);
   }

   /**
    * Overwrites one icon's bytes in place. Callers should mutate an RscSprite
    * obtained from icon(archiveId) rather than build a fresh one -- see
    * AnimationsData.replaceFrame()'s doc comment, the same reasoning applies
    * here unchanged.
    */
   public void replaceIcon(int archiveId, RscSprite updated) {
      JagArchive.Entry e = spriteEntryById.get(Integer.valueOf(archiveId));
      if (e == null) {
         throw new IllegalStateException("no archive entry at id " + archiveId);
      }
      byte[] encoded = updated.encode(null);
      e.data = encoded;
      dirtyIconBytes.put(Integer.valueOf(archiveId), encoded);
   }

   /**
    * The OTHER items whose icons live in this same archive slot -- sprite
    * numbers are shared freely (sprite 0 alone serves eight mace variants),
    * so replacing a slot's pixels changes every item pointing at it. The
    * import flow uses this to warn, and to offer a fresh slot instead.
    */
   public List<String> otherSpriteUsers(ItemDef def) {
      List<String> out = new ArrayList<String>();
      for (int i = 0; i < items.length; i++) {
         if (items[i] != def && items[i].sprite == def.sprite) {
            out.add(i + ": " + items[i].name);
         }
      }
      return out;
   }

   /**
    * Icon slots must be CONTIGUOUS from SPRITE_ITEM_START, because of how
    * the client loads them: mudclient.loadMedia computes
    * invPictureCount = max(ItemDef.sprite)+1 and then loads archive ids
    * 2150..2150+count-1 in packs of 30, every id in the range, no holes
    * tolerated -- one missing id sets lastLoadedNull and kills the boot.
    * An earlier revision parked new icons at a sparse floor of 3500; the
    * first item saved that way (sprite 1350) made every fresh client
    * request ids 2150..3500 and die on the ~1700 that do not exist, which
    * took production down for new logins on 2026-08-18. So: new icons go
    * at the next id after the highest existing item-region entry, and the
    * region ends at 3149 -- 3150 is the logo, then projectiles at 3160
    * and textures from 3220 (TexturesData.SPRITE_TEXTURE_START).
    */
   public static final int ICON_REGION_END = 3150;

   /** The next never-used sprite number (item region only, ids >= SPRITE_ITEM_START). */
   public int allocateSpriteNumber() {
      int max = SPRITE_ITEM_START - 1;
      for (JagArchive.Entry e : spriteEntries) {
         if (e.nameHash >= SPRITE_ITEM_START && e.nameHash < ICON_REGION_END) {
            max = Math.max(max, e.nameHash);
         }
      }
      if (max + 1 >= ICON_REGION_END) {
         throw new IllegalStateException(
            "item icon region full: id " + (max + 1) + " would collide with the logo/projectile/texture block at " + ICON_REGION_END);
      }
      return max + 1 - SPRITE_ITEM_START;
   }

   /** Adds a brand-new icon entry; saveIcons() appends it to the on-disk archive. */
   public void addIcon(int archiveId, RscSprite sprite) {
      if (spriteEntryById.containsKey(Integer.valueOf(archiveId))) {
         throw new IllegalStateException("archive id " + archiveId + " already exists");
      }
      byte[] encoded = sprite.encode(null);
      JagArchive.Entry e = new JagArchive.Entry(archiveId, encoded);
      spriteEntries.add(e);
      spriteEntryById.put(Integer.valueOf(archiveId), e);
      dirtyIconBytes.put(Integer.valueOf(archiveId), encoded);
   }

   public boolean iconsDirty() {
      return !dirtyIconBytes.isEmpty();
   }

   /**
    * No-op if nothing was ever edited. Re-reads the CURRENT on-disk archive
    * rather than repacking this module's own in-memory spriteEntries --
    * Animations' frame panel can save its own edits to the same file
    * independently, and a wholesale repack here would silently erase them if
    * this save happens second. See dirtyIconBytes's own field comment.
    */
   public void saveIcons() throws IOException {
      if (dirtyIconBytes.isEmpty()) {
         return;
      }
      byte[] onDisk = Files.readAllBytes(project.cache("Sprites.xml.data").toPath());
      List<JagArchive.Entry> current = JagArchive.unpack(onDisk);
      Map<Integer, byte[]> toAdd = new HashMap<Integer, byte[]>(dirtyIconBytes);
      for (JagArchive.Entry e : current) {
         byte[] edited = toAdd.remove(Integer.valueOf(e.nameHash));
         if (edited != null) {
            e.data = edited;
         }
      }
      // Whatever is left is a brand-new slot (addIcon) the on-disk archive
      // has never seen -- append it, or a new item's icon would silently
      // vanish on save.
      for (Map.Entry<Integer, byte[]> fresh : toAdd.entrySet()) {
         current.add(new JagArchive.Entry(fresh.getKey().intValue(), fresh.getValue()));
      }
      project.write(project.cache("Sprites.xml.data"), JagArchive.pack(current));
      dirtyIconBytes.clear();
   }

   public boolean itemsDirty() {
      return itemsDirty;
   }

   public boolean wieldablesDirty() {
      return !dirtyWieldables.isEmpty();
   }

   public boolean dirty() {
      return itemsDirty || wieldablesDirty() || iconsDirty() || itemLocsDirty;
   }

   public void markItemsDirty() {
      itemsDirty = true;
   }

   /** Call after mutating wieldables.get(itemId) in place (e.g. from WieldablePanel's field commit). */
   public void markWieldableDirty(int itemId) {
      dirtyWieldables.put(Integer.valueOf(itemId), wieldables.get(Integer.valueOf(itemId)));
   }

   /** The full, shared ItemLoc list -- ItemSpawnTableModel filters it live per item id. */
   public List<ItemLoc> itemLocs() {
      return itemLocs;
   }

   public boolean itemLocsDirty() {
      return itemLocsDirty;
   }

   public void markItemLocsDirty() {
      itemLocsDirty = true;
   }

   /*
    * Append-only: the new id is always the current length, because id IS
    * position in this array (README: "Append, never insert" -- inserting
    * would shift every id after it, and ids are load-bearing everywhere
    * else, from NPCDef drop tables to ItemWieldableDef's own key).
    */
   public ItemDef appendItem() {
      ItemDef[] grown = new ItemDef[items.length + 1];
      System.arraycopy(items, 0, grown, 0, items.length);
      ItemDef fresh = new ItemDef();
      fresh.name = "Unused";
      fresh.description = "";
      fresh.command = "";
      grown[items.length] = fresh;
      items = grown;
      itemsDirty = true;
      return fresh;
   }

   public int newItemId() {
      return items.length;
   }

   /** Reset an item in place to the "Unused" placeholder -- deletion is forbidden. */
   public void markUnused(int id) {
      ItemDef def = items[id];
      def.name = "Unused";
      def.description = "";
      def.command = "";
      def.sprite = 0;
      def.basePrice = 0;
      def.stackable = false;
      def.wieldable = false;
      def.pictureMask = 0;
      itemsDirty = true;
      if (wieldables.remove(Integer.valueOf(id)) != null) {
         dirtyWieldables.put(Integer.valueOf(id), null);
      }
   }

   public ItemWieldableDef addWieldable(int itemId) {
      ItemWieldableDef fresh = new ItemWieldableDef();
      fresh.requiredStats = new HashMap<Integer, Integer>();
      wieldables.put(Integer.valueOf(itemId), fresh);
      dirtyWieldables.put(Integer.valueOf(itemId), fresh);
      return fresh;
   }

   public void removeWieldable(int itemId) {
      if (wieldables.remove(Integer.valueOf(itemId)) != null) {
         dirtyWieldables.put(Integer.valueOf(itemId), null);
      }
   }

   /** ItemDef has a server copy, a plain-XML twin and a cache_data twin -- all three or none. */
   public void saveItems() throws IOException {
      defs.save(items,
         project.def("ItemDef.xml"),
         project.def("ItemDef.xml.gz"),
         project.cache("ItemDef.xml.data"));
      itemsDirty = false;
   }

   /*
    * ItemWieldableDef has no cache_data twin: the client learns worn looks
    * from server packets at equip time, not from a downloaded def table.
    *
    * No-op if nothing was ever edited. Re-reads the CURRENT on-disk map
    * rather than dumping this module's own in-memory wieldables wholesale --
    * see dirtyWieldables' own field comment for why (the Animations module's
    * "Used by" panel can save its own link/unlink edits to this same file
    * independently).
    */
   @SuppressWarnings("unchecked")
   public void saveWieldables() throws IOException {
      if (dirtyWieldables.isEmpty()) {
         return;
      }
      HashMap<Integer, ItemWieldableDef> onDisk = (HashMap<Integer, ItemWieldableDef>)
         defs.load(project.defExtra("ItemWieldableDef.xml.gz"));
      for (Map.Entry<Integer, ItemWieldableDef> e : dirtyWieldables.entrySet()) {
         if (e.getValue() == null) {
            onDisk.remove(e.getKey());
         } else {
            onDisk.put(e.getKey(), e.getValue());
         }
      }
      defs.save(onDisk,
         project.defExtra("ItemWieldableDef.xml"),
         project.defExtra("ItemWieldableDef.xml.gz"));
      dirtyWieldables.clear();
   }

   /** ItemLoc.xml has a plain-XML twin and a cache twin, same pattern as NpcsModule's NpcLoc save. */
   public void saveItemLocs() throws IOException {
      defs.save(itemLocs,
         project.loc("ItemLoc.xml"),
         project.loc("ItemLoc.xml.gz"));
      itemLocsDirty = false;
   }
}
