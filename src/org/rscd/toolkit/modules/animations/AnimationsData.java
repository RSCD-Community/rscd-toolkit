package org.rscd.toolkit.modules.animations;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.rscd.toolkit.archive.JagArchive;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.AnimationDef;
import org.rscd.toolkit.io.defs.ItemDef;
import org.rscd.toolkit.io.defs.ItemWieldableDef;
import org.rscd.toolkit.io.defs.NPCDef;
import org.rscd.toolkit.project.ServerProject;
import org.rscd.toolkit.sprite.EntityFrameLayout;
import org.rscd.toolkit.sprite.RscSprite;

/*
 * The Swing-free half of the Animations module. cache("Animations.xml.data")
 * is cache-only -- the server never loads it, so unlike Items there is no
 * server-side twin to keep in sync, only the one file.
 *
 * Also loads ItemDef[] and the ItemWieldableDef map read-only, purely to
 * answer "which items use animation index N" for the used-by panel; those
 * two are never written from here.
 */
public class AnimationsData {

   private final ServerProject project;
   private final Defs defs;
   private AnimationDef[] animations;
   private boolean dirty;

   private ItemDef[] items;
   private HashMap<Integer, ItemWieldableDef> wieldables;
   private NPCDef[] npcs;
   /**
    * Edited item<->animation links (from the "Used by" panel's link/unlink),
    * tracked separately from the wieldables snapshot so saveWieldableLinks()
    * can re-read the CURRENT on-disk ItemWieldableDef.xml.gz and apply only
    * these on top -- Items' WieldablePanel edits this same file
    * independently. Same shape, same reasoning, as dirtyFrameBytes below.
    * Never holds a tombstone (null): unlinkItem() clears sprite rather than
    * deleting the record, since a wieldable can carry combat stats that have
    * nothing to do with which animation renders it.
    */
   private final Map<Integer, ItemWieldableDef> dirtyWieldableLinks = new HashMap<Integer, ItemWieldableDef>();

   /** Sprites.xml.data, lazily unpacked -- see loadFrames(). */
   private List<JagArchive.Entry> spriteEntries;
   private Map<Integer, JagArchive.Entry> spriteEntryById;
   /**
    * Edited frame bytes, tracked separately from spriteEntries so saveFrames()
    * can re-read the CURRENT on-disk archive and apply only these on top --
    * Items' icon panel shares this same physical file with its own
    * independent in-memory copy, so blindly repacking spriteEntries wholesale
    * would silently clobber whichever module saved second.
    */
   private final Map<Integer, byte[]> dirtyFrameBytes = new HashMap<Integer, byte[]>();

   public AnimationsData(ServerProject project) {
      this.project = project;
      this.defs = new Defs(project);
   }

   @SuppressWarnings("unchecked")
   public void load() throws IOException {
      animations = (AnimationDef[]) defs.load(project.cache("Animations.xml.data"));
      dirty = false;
   }

   /** Read-only load for the "used by" panel; safe to call repeatedly, cheap to skip if already loaded. */
   @SuppressWarnings("unchecked")
   public void loadUsedByIndex() throws IOException {
      if (items != null) {
         return;
      }
      items = (ItemDef[]) defs.load(project.def("ItemDef.xml.gz"));
      wieldables = (HashMap<Integer, ItemWieldableDef>)
         defs.load(project.defExtra("ItemWieldableDef.xml.gz"));
      npcs = (NPCDef[]) defs.load(project.def("NPCDef.xml.gz"));
   }

   public ItemDef[] items() {
      return items;
   }

   /**
    * Re-syncs any item this module hasn't itself linked/unlinked this
    * session against the CURRENT on-disk file -- so switching to a different
    * animation shows Items' WieldablePanel edits made meanwhile instead of
    * this module's load-time snapshot. Called from the row-selection
    * listener (once per click), not from render() -- usedByIds()/
    * wieldPosFor() are read every repaint during auto-rotate and re-reading
    * disk that often would be pure waste for data that only changes on a
    * user action in either module.
    */
   @SuppressWarnings("unchecked")
   public void refreshWieldableLinks() {
      if (wieldables == null) {
         return;
      }
      HashMap<Integer, ItemWieldableDef> onDisk;
      try {
         onDisk = (HashMap<Integer, ItemWieldableDef>) defs.load(project.defExtra("ItemWieldableDef.xml.gz"));
      } catch (IOException e) {
         return; // best-effort -- keep working off the in-memory copy if disk is unreadable
      }
      for (Map.Entry<Integer, ItemWieldableDef> e : onDisk.entrySet()) {
         if (!dirtyWieldableLinks.containsKey(e.getKey())) {
            wieldables.put(e.getKey(), e.getValue());
         }
      }
      for (Integer id : new ArrayList<Integer>(wieldables.keySet())) {
         if (!onDisk.containsKey(id) && !dirtyWieldableLinks.containsKey(id)) {
            wieldables.remove(id);
         }
      }
   }

   /**
    * Points itemId's worn appearance at this animation index -- creating a
    * fresh ItemWieldableDef if the item has none yet, else retargeting its
    * existing one (which also moves whatever else it was previously used
    * for). wieldPos follows the same 12-slot convention as
    * PlayerAppearance.getSprites() / AnimationPreviewPanel's slot override.
    */
   public ItemWieldableDef linkItemToAnimation(int itemId, int animationIndex, int wieldPos) {
      refreshWieldableLinks();
      Integer key = Integer.valueOf(itemId);
      ItemWieldableDef w = wieldables.get(key);
      if (w == null) {
         w = new ItemWieldableDef();
         w.requiredStats = new HashMap<Integer, Integer>();
         wieldables.put(key, w);
      }
      w.sprite = animationIndex + 1;
      w.setWieldPos(wieldPos);
      dirtyWieldableLinks.put(key, w);
      return w;
   }

   /**
    * Detaches itemId from whichever animation it currently renders as, by
    * clearing sprite to 0 ("nothing equipped" -- see usedByIds()'s own doc
    * comment). Deliberately does not delete the ItemWieldableDef record:
    * armour/weapon points and requiredStats on it are unrelated to which
    * animation supplies its look, and removing the whole entry would lose
    * them for no reason. No-op if the item has no wieldable at all.
    */
   public void unlinkItem(int itemId) {
      refreshWieldableLinks();
      ItemWieldableDef w = wieldables.get(Integer.valueOf(itemId));
      if (w == null) {
         return;
      }
      w.sprite = 0;
      dirtyWieldableLinks.put(Integer.valueOf(itemId), w);
   }

   public boolean wieldableLinksDirty() {
      return !dirtyWieldableLinks.isEmpty();
   }

   /**
    * No-op if nothing was ever edited. Re-reads the CURRENT on-disk map
    * rather than dumping this module's whole in-memory wieldables -- see
    * dirtyWieldableLinks' own field comment.
    */
   @SuppressWarnings("unchecked")
   public void saveWieldableLinks() throws IOException {
      if (dirtyWieldableLinks.isEmpty()) {
         return;
      }
      HashMap<Integer, ItemWieldableDef> onDisk = (HashMap<Integer, ItemWieldableDef>)
         defs.load(project.defExtra("ItemWieldableDef.xml.gz"));
      for (Map.Entry<Integer, ItemWieldableDef> e : dirtyWieldableLinks.entrySet()) {
         onDisk.put(e.getKey(), e.getValue());
      }
      defs.save(onDisk,
         project.defExtra("ItemWieldableDef.xml"),
         project.defExtra("ItemWieldableDef.xml.gz"));
      dirtyWieldableLinks.clear();
   }

   /** Read-only-until-replaceFrame load of Sprites.xml.data; safe to call repeatedly, cheap to skip if already loaded. */
   public void loadFrames() throws IOException {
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

   /** The archive id def's own frames start at -- see EntityFrameLayout. */
   public int frameBase(AnimationDef def) {
      return EntityFrameLayout.computeUniqueBase(animations, def.name);
   }

   /** How many of the 27 reserved slots from frameBase(def) actually hold a frame. */
   public int frameCount(AnimationDef def) {
      return EntityFrameLayout.frameCount(def);
   }

   /** Null if this archive id has no entry -- shouldn't happen within frameCount(def), but stay defensive. */
   public RscSprite frame(int archiveId) {
      JagArchive.Entry e = spriteEntryById.get(Integer.valueOf(archiveId));
      return e == null ? null : RscSprite.decode(e.data, null);
   }

   /**
    * The largest single frame dimension (width or height) across every
    * AnimationDef's frames in the whole archive, +10% -- the fixed per-cell
    * square side every sheet export/import uses (SpriteSheetLayout), so an
    * outlier animation (a dragon's fire breath, lopsided on one axis) never
    * gets clipped just because the CURRENT def's own frames happen to be
    * small. +10% is a plain padding choice for this tool's UI, not a
    * game-data fact -- no source claims it.
    *
    * Recomputed fresh on every call rather than cached: importSheet() can
    * grow a frame past the previous global max, and a stale cached value
    * would then be wrong for the next unrelated def's export.
    */
   public int globalFrameSquareSide() {
      int maxDim = 1;
      for (AnimationDef d : animations) {
         int base = frameBase(d);
         int count = frameCount(d);
         for (int i = 0; i < count; i++) {
            RscSprite s = frame(base + i);
            if (s == null) {
               continue;
            }
            maxDim = Math.max(maxDim, Math.max(s.width, s.height));
         }
      }
      return (int) Math.ceil(maxDim * 1.10);
   }

   /**
    * Overwrites one frame's bytes in place. Callers should mutate a
    * RscSprite obtained from frame(archiveId) rather than build a fresh one
    * with RscSprite.fromImage() -- see the Frames panel's import handler:
    * fromImage() carries no xOffset/yOffset/fullWidth/fullHeight and cannot
    * see the private requiresShift byte at all, so replacing wholesale loses
    * positioning the same way KiteShieldBuild's own class comment already
    * documents once (a kite shield that rendered torso-sized because a fresh
    * RscSprite silently defaulted requiresShift to 0).
    */
   public void replaceFrame(int archiveId, RscSprite updated) {
      JagArchive.Entry e = spriteEntryById.get(Integer.valueOf(archiveId));
      if (e == null) {
         throw new IllegalStateException("no archive entry at id " + archiveId + " -- use createFrame for an id that doesn't exist yet");
      }
      byte[] encoded = updated.encode(null);
      e.data = encoded;
      dirtyFrameBytes.put(Integer.valueOf(archiveId), encoded);
   }

   /**
    * Adds a brand-new archive entry -- for ids that have never held a frame
    * before: a freshly split-off block (splitIntoOwnBlock) or an unclaimed
    * slot on a "New animation" def. replaceFrame() requires the id to
    * already exist; this is the create half saveFrames() previously had no
    * way to persist (see that method's own note).
    */
   public void createFrame(int archiveId, RscSprite sprite) {
      Integer key = Integer.valueOf(archiveId);
      if (spriteEntryById.containsKey(key)) {
         throw new IllegalStateException("archive entry " + archiveId + " already exists -- use replaceFrame");
      }
      byte[] encoded = sprite.encode(null);
      JagArchive.Entry entry = new JagArchive.Entry(archiveId, encoded);
      spriteEntries.add(entry);
      spriteEntryById.put(key, entry);
      dirtyFrameBytes.put(key, encoded);
   }

   /**
    * Fills an as-yet-unclaimed archive id with a minimal 1x1 transparent
    * placeholder -- the actual "New" a per-frame cell offers on a missing
    * slot. Export/Import both require frame(archiveId) to return non-null
    * first; this is what makes that true, without pretending to know what
    * the real content should be.
    */
   public void createBlankFrame(int archiveId) {
      RscSprite blank = new RscSprite();
      blank.width = 1;
      blank.height = 1;
      blank.pixels = new int[] { 0x00FF00FF };
      blank.fullWidth = 1;
      blank.fullHeight = 1;
      createFrame(archiveId, blank);
   }

   public boolean framesDirty() {
      return !dirtyFrameBytes.isEmpty();
   }

   /**
    * No-op if nothing was ever edited. Re-reads the CURRENT on-disk archive
    * rather than repacking this module's own in-memory spriteEntries --
    * Items' icon panel can save its own edits to the same file independently,
    * and a wholesale repack here would silently erase them if this save
    * happens second. See dirtyFrameBytes's own field comment.
    *
    * Edits to EXISTING ids are overlaid onto the re-read archive as before.
    * Ids that don't exist on disk at all yet (createFrame/createBlankFrame --
    * a split-off block or a newly populated "New animation" slot) are
    * appended instead: the overlay loop alone would silently drop them,
    * since it only ever visits entries that were already there.
    */
   public void saveFrames() throws IOException {
      if (dirtyFrameBytes.isEmpty()) {
         return;
      }
      byte[] onDisk = Files.readAllBytes(project.cache("Sprites.xml.data").toPath());
      List<JagArchive.Entry> current = JagArchive.unpack(onDisk);
      Set<Integer> onDiskIds = new HashSet<Integer>();
      for (JagArchive.Entry e : current) {
         onDiskIds.add(Integer.valueOf(e.nameHash));
         byte[] edited = dirtyFrameBytes.get(Integer.valueOf(e.nameHash));
         if (edited != null) {
            e.data = edited;
         }
      }
      for (Map.Entry<Integer, byte[]> d : dirtyFrameBytes.entrySet()) {
         if (!onDiskIds.contains(d.getKey())) {
            current.add(new JagArchive.Entry(d.getKey().intValue(), d.getValue()));
         }
      }
      project.write(project.cache("Sprites.xml.data"), JagArchive.pack(current));
      dirtyFrameBytes.clear();
   }

   public AnimationDef[] animations() {
      return animations;
   }

   public AnimationDef at(int index) {
      return animations[index];
   }

   public boolean dirty() {
      return dirty;
   }

   public void markDirty() {
      dirty = true;
   }

   public int newIndex() {
      return animations.length;
   }

   /** Append-only: same reasoning as ItemsData.appendItem -- position IS the index. */
   public AnimationDef appendNew(String name) {
      AnimationDef fresh = new AnimationDef();
      fresh.name = name;
      return grow(fresh);
   }

   /**
    * Duplicate-as-new-colour-variant: the real workflow behind entries like
    * the 15 squareshield rows that all share one set of frames and differ
    * only by charColour (README's appearance-system section). Everything
    * except charColour is copied from the source entry so the client's
    * "unique name gets a frame block, repeats share it" rule keeps holding.
    */
   public AnimationDef duplicateAsVariant(int sourceIndex, int newColour) {
      AnimationDef source = animations[sourceIndex];
      AnimationDef fresh = new AnimationDef();
      fresh.name = source.name;
      fresh.charColour = newColour;
      fresh.genderModel = source.genderModel;
      fresh.hasA = source.hasA;
      fresh.hasF = source.hasF;
      fresh.number = source.number;
      return grow(fresh);
   }

   /** True if any OTHER def in the array shares def's name -- i.e. def's frames are not exclusively its own. */
   public boolean isShared(AnimationDef def) {
      int count = 0;
      for (AnimationDef d : animations) {
         if (d.name.equalsIgnoreCase(def.name)) {
            count++;
            if (count > 1) {
               return true;
            }
         }
      }
      return false;
   }

   public boolean nameInUse(String name) {
      for (AnimationDef d : animations) {
         if (d.name.equalsIgnoreCase(name)) {
            return true;
         }
      }
      return false;
   }

   /**
    * Gives source's CURRENT frames -- which may be shared with every other
    * AnimationDef of the same name, exactly like the medium-helm colours --
    * a private copy under a brand-new name, so editing them afterward can
    * never touch anything else.
    *
    * Always APPENDS at the end (via grow(), same as appendNew/
    * duplicateAsVariant) rather than renaming source in place. That's not a
    * style choice: computeUniqueBase() assigns every block purely by table
    * position -- renaming an EXISTING row to a new unique name would insert
    * a fresh 27-slot claim at that row's position, silently shifting every
    * OTHER def whose name is first introduced later in the array by 27 ids,
    * since one more distinct name would now be counted ahead of them. The
    * one place a new unique name is guaranteed to cost nothing else its own
    * ids is the very end of the array -- so that's the only place this ever
    * writes.
    *
    * Copies the frame bytes across (a real decode/encode round trip per
    * frame, not a reference copy, so the two blocks are independently
    * editable from this point on) so nothing changes visually until the
    * caller actually edits the new def's frames. A still-missing source
    * slot copies across as still-missing, not manufactured.
    *
    * Deliberately does not touch whatever currently points at source (an
    * item's ItemWieldableDef.sprite, say) -- that repoint belongs to
    * whichever module owns that data's write path (Items' WieldablePanel,
    * "Animation index"), not here; see this method's caller for why an
    * automatic cross-module write was rejected.
    */
   public AnimationDef splitIntoOwnBlock(AnimationDef source, String newName) throws IOException {
      if (newName == null || newName.trim().isEmpty()) {
         throw new IllegalArgumentException("name required");
      }
      if (nameInUse(newName)) {
         throw new IllegalArgumentException("\"" + newName + "\" is already used by another animation");
      }
      loadFrames();

      int oldBase = frameBase(source);
      int count = frameCount(source);
      List<RscSprite> existing = new ArrayList<RscSprite>();
      for (int i = 0; i < count; i++) {
         existing.add(frame(oldBase + i));
      }

      AnimationDef fresh = new AnimationDef();
      fresh.name = newName;
      fresh.charColour = source.charColour;
      fresh.genderModel = source.genderModel;
      fresh.hasA = source.hasA;
      fresh.hasF = source.hasF;
      fresh.number = source.number;
      grow(fresh);

      int newBase = frameBase(fresh);
      for (int i = 0; i < count; i++) {
         RscSprite s = existing.get(i);
         if (s != null) {
            createFrame(newBase + i, RscSprite.decode(s.encode(null), null));
         }
      }
      return fresh;
   }

   private AnimationDef grow(AnimationDef fresh) {
      AnimationDef[] bigger = new AnimationDef[animations.length + 1];
      System.arraycopy(animations, 0, bigger, 0, animations.length);
      bigger[animations.length] = fresh;
      animations = bigger;
      dirty = true;
      return fresh;
   }

   /**
    * Item ids (ascending) whose ItemWieldableDef.sprite resolves to this
    * animation index.
    *
    * NOT a plain sprite==animationIndex equality -- confirmed off by one
    * against the real protocol while building the kite-shield feature
    * (org.rscd.toolkit.examples.KiteShieldBuild): the wire byte
    * (PlayerUpdatePacketBuilder.java's addByte(wornItems[slot])) is read
    * back by the client as mob.animationCount[slot], then mudclient.java's
    * rendering path computes "mob.animationCount[slot] - 1" before indexing
    * EntityHandler.getAnimationDef(...) -- so the stored sprite value is the
    * array index plus one (0 on the wire means "nothing equipped"). Proven
    * with a boundary case that only one of the two theories survives: a
    * Crossbow's sprite is 107, and the AnimationDef array's "crossbow" entry
    * sits at index 106 (bordered by "squareshield" at 97-105 below and
    * "longbow" at 107 above) -- only sprite-1 lands on "crossbow"; sprite
    * itself would land on "longbow" and render every crossbow as a bow.
    */
   public int[] usedByIds(int animationIndex) {
      List<Integer> ids = new ArrayList<Integer>();
      if (wieldables != null) {
         for (Map.Entry<Integer, ItemWieldableDef> e : wieldables.entrySet()) {
            if (e.getValue().sprite - 1 == animationIndex) {
               ids.add(e.getKey());
            }
         }
      }
      java.util.Collections.sort(ids);
      int[] out = new int[ids.size()];
      for (int i = 0; i < out.length; i++) {
         out[i] = ids.get(i).intValue();
      }
      return out;
   }

   public String itemName(int id) {
      return (items != null && id >= 0 && id < items.length) ? items[id].name : "?";
   }

   /**
    * NPC ids (ascending) whose 12-slot sprites[] array references this
    * animation index -- mudclient.method45's per-NPC-type equivalent of a
    * player's live equipment slots. Unlike usedByIds()/ItemWieldableDef.sprite,
    * NPCDef.sprites is already a raw 0-based AnimationDef index (-1 == empty
    * slot), no +1 encoding to correct for -- confirmed directly against
    * mudclient.method45's own "EntityHandler.getNpcDef(mob.type).getSprite(l2)"
    * indexing, which is used with no adjustment.
    */
   public int[] usedByNpcIds(int animationIndex) {
      List<Integer> ids = new ArrayList<Integer>();
      if (npcs != null) {
         for (int id = 0; id < npcs.length; id++) {
            int[] sprites = npcs[id].sprites;
            if (sprites == null) {
               continue;
            }
            for (int s : sprites) {
               if (s == animationIndex) {
                  ids.add(Integer.valueOf(id));
                  break;
               }
            }
         }
      }
      int[] out = new int[ids.size()];
      for (int i = 0; i < out.length; i++) {
         out[i] = ids.get(i).intValue();
      }
      return out;
   }

   public String npcName(int id) {
      return (npcs != null && id >= 0 && id < npcs.length) ? npcs[id].name : "?";
   }

   public NPCDef npcDef(int id) {
      return (npcs != null && id >= 0 && id < npcs.length) ? npcs[id] : null;
   }

   /** Which of the 12 equipment slots (PlayerAppearance.getSprites() order) an item occupies, or null if unknown. */
   public Integer wieldPosFor(int itemId) {
      if (wieldables == null) {
         return null;
      }
      ItemWieldableDef w = wieldables.get(Integer.valueOf(itemId));
      return w == null ? null : Integer.valueOf(w.getWieldPos());
   }

   /** Which animation index itemId currently renders as (sprite - 1), or null if unset/no wieldable at all. */
   public Integer currentAnimationIndexFor(int itemId) {
      if (wieldables == null) {
         return null;
      }
      ItemWieldableDef w = wieldables.get(Integer.valueOf(itemId));
      if (w == null || w.sprite <= 0) {
         return null;
      }
      return Integer.valueOf(w.sprite - 1);
   }

   /** Whether the item is restricted to the female model -- used to pick which body an animation should preview on. */
   public boolean isFemaleOnly(int itemId) {
      if (wieldables == null) {
         return false;
      }
      ItemWieldableDef w = wieldables.get(Integer.valueOf(itemId));
      return w != null && w.femaleOnly();
   }

   public void save() throws IOException {
      defs.save(animations, project.cache("Animations.xml.data"));
      dirty = false;
   }
}
