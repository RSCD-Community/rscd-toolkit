package org.rscd.toolkit.examples;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.rscd.toolkit.archive.JagArchive;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.AnimationDef;
import org.rscd.toolkit.io.defs.ItemDef;
import org.rscd.toolkit.io.defs.ItemWieldableDef;
import org.rscd.toolkit.project.ServerProject;
import org.rscd.toolkit.sprite.EntityFrameLayout;
import org.rscd.toolkit.sprite.RscSprite;

/*
 * A permanent, re-runnable example of scripted toolkit use: give kite shields
 * their own worn appearance instead of borrowing squareshield's frames,
 * exactly the three edits the README's appearance-system section describes
 * ("new frames in the entity archive, appended AnimationDef entries ...,
 * repointed ItemWieldableDef.sprite values").
 *
 * ============================================================================
 * WHY THIS CURRENTLY REFUSES TO WRITE ANYTHING (read this before "fixing" it)
 * ============================================================================
 *
 * The AnimationDef array is walked positionally by two different mechanisms
 * that this class has to agree with:
 *
 *  1. mudclient.loadEntity() (client, mudclient.java:5693-5719) assigns each
 *     UNIQUE name a 27-sprite block in Sprites.xml.data by cumulative offset
 *     -- this is the "archive id" math and it has plenty of headroom
 *     (gameGraphics.sprites has room for 4000, see GameImageMiddleMan
 *     construction at mudclient.java:5507; textures start at 3220, item media
 *     at 2150; the entity block for the current 259-entry / 63-unique-name
 *     table only reaches id 1701). Appending "kiteshield" frames at
 *     1701..1718 is completely safe on this axis.
 *
 *  2. The ARRAY INDEX of an AnimationDef entry is a different number, and
 *     THIS is what actually goes out over the wire per equipped item, and it
 *     is capped at a single byte:
 *       - WieldHandler.java:83 (server): player.updateWornItems(wieldPos,
 *         item.getWieldableDef().getSprite()) -- the raw ItemWieldableDef
 *         .sprite value, verbatim.
 *       - PlayerUpdatePacketBuilder.java:74-77 (server): writes
 *         wornItems.length as one addByte, then each wornItems[slot] as one
 *         MORE addByte((byte) i) -- every slot value truncates mod 256.
 *       - mudclient.java:8916-8922 (client): reads exactly that many
 *         unsigned bytes into mob.animationCount[slot].
 *       - mudclient.java:2195 (client, the player-rendering path -- NOT the
 *         NPC path at mudclient.java:1585, which reads NPCDef.getSprite()
 *         directly and has no wire encoding at all): "int l3 =
 *         mob.animationCount[l2] - 1;" -- THIS is what actually indexes
 *         EntityHandler.getAnimationDef(l3). The "-1" means the wire byte is
 *         (array index + 1), with 0 reserved for "nothing equipped in this
 *         slot".
 *
 *     Proof the "+1" convention is real, not a guess: Crossbow's
 *     ItemWieldableDef.sprite is 107. The AnimationDef array's "crossbow"
 *     entry sits at index 106 -- bordered by nine "squareshield" entries at
 *     97-105 below it and "longbow" at 107 above it. Only (sprite - 1) lands
 *     on "crossbow"; sprite itself would land on "longbow" and every
 *     crossbow would render as a bow. (This same off-by-one was silently
 *     wrong in this toolkit's own AnimationsData.usedByIds() until this
 *     class's development turned it up -- fixed alongside this file.)
 *
 *     Consequence: an item can only ever safely reference AnimationDef array
 *     indices 0..254 (sprite values 1..255). The table already has 259
 *     entries (indices 0..258) -- four of its OWN existing entries (255-258:
 *     a chainmail, a squareshield, a battleaxe and a sword colour variant)
 *     are already past the safe ceiling, just not yet pointed at by any item
 *     (max sprite in ItemWieldableDef.xml.gz today is 238). Appending is the
 *     README's own rule ("Append, never insert -- inserting shifts every
 *     wieldable's sprite index after it"), so the very next entry this class
 *     would add lands at index 259 (sprite 260) -- already unrepresentable.
 *
 * There is no data-only fix past index 254. The byte cap was in BOTH the
 * server's packet builder and the client's packet reader; on 2026-08-05 the
 * per-slot field was widened to a short on both sides in the same change
 * (PlayerUpdatePacketBuilder.java addByte -> addShort, mudclient.java
 * getUnsignedByte -> getUnsigned2Bytes), lifting the ceiling to index 65534.
 *
 * But this toolkit can be pointed at ANY rscd-server checkout, including one
 * that predates that widening -- and writing data past index 254 into a
 * checkout whose server still truncates each slot to a byte produces
 * wrong-item-on-player graphics with no error anywhere. So instead of
 * trusting a constant, guardBeforeWriting() reads the checkout's OWN
 * PlayerUpdatePacketBuilder.java and only proceeds past the one-byte ceiling
 * when the worn-slot loop demonstrably sends shorts. (The server checkout is
 * the proxy for both sides: a world ships its matching client from its own
 * cache_url, so the pair moves together.)
 *
 * Everything below derives kite-shaped frames from the real squareshield
 * frames, computes the exact archive ids and AnimationDef indices, then
 * appends + repoints exactly like the README describes -- guardBeforeWriting()
 * is the only thing standing between "computed" and "written".
 *
 * IDEMPOTENT: if a "kiteshield" AnimationDef already exists, run() returns
 * immediately having changed nothing; on a still-byte-protocol checkout it
 * always reaches the guard and throws the same diagnostic. It never
 * partially writes a file, so re-running it is always safe.
 */
public final class KiteShieldBuild {

   private static final String SOURCE_NAME = "squareshield";
   private static final String TARGET_NAME = "kiteshield";

   /** Sprites.xml.data's resolved-layout transparent sentinel -- see RscSprite's class comment. */
   private static final int TRANSPARENT = 0x00FF00FF;

   /** The largest sprite value a single addByte/getUnsignedByte round trip preserves (pre-widening protocol). */
   private static final int MAX_WIRE_BYTE = 255;

   /** The largest sprite value the widened addShort/getUnsigned2Bytes round trip preserves. */
   private static final int MAX_WIRE_SHORT = 65535;

   public static void main(String[] args) throws Exception {
      File root = new File(args.length > 0 ? args[0] : "../rscd-server");
      ServerProject project = new ServerProject(root);
      if (!project.looksValid()) {
         System.out.println("FAIL -- " + root + " does not look like an rscd-server checkout");
         System.exit(1);
      }
      run(project);
   }

   @SuppressWarnings("unchecked")
   public static void run(ServerProject project) throws IOException {
      Defs defs = new Defs(project);

      AnimationDef[] animations = (AnimationDef[]) defs.load(project.cache("Animations.xml.data"));
      ItemDef[] items = (ItemDef[]) defs.load(project.def("ItemDef.xml.gz"));
      HashMap<Integer, ItemWieldableDef> wieldables =
            (HashMap<Integer, ItemWieldableDef>) defs.load(project.defExtra("ItemWieldableDef.xml.gz"));

      // ---- idempotency: already done? ----
      // The append step (AnimationDef entries + ItemWieldableDef repoints) only
      // ever needs to run once and is correct forever after -- but the 18
      // derived FRAMES themselves are worth re-touching whenever
      // deriveKiteFrame changes (e.g. the rim fix, then the cross emblem),
      // without re-running the append and risking a second set of entries.
      for (AnimationDef a : animations) {
         if (a.name != null && a.name.equalsIgnoreCase(TARGET_NAME)) {
            System.out.println("kiteshield AnimationDef entries already present -- "
                  + "re-deriving the 18 frames only (picks up any deriveKiteFrame change).");
            rederiveFrames(project, animations);
            return;
         }
      }

      // ---- step 1: identify kite shield items ----
      List<Integer> kiteIds = new ArrayList<Integer>();
      for (int id = 0; id < items.length; id++) {
         if (items[id] != null && items[id].name != null && items[id].name.toLowerCase().contains("kite")) {
            kiteIds.add(id);
         }
      }
      java.util.Collections.sort(kiteIds);

      // colour (charColour) -> the squareshield array index it currently borrows, in first-seen order
      LinkedHashMap<Integer, Integer> colourToSourceIndex = new LinkedHashMap<Integer, Integer>();
      // item id -> its colour, for the repoint step
      LinkedHashMap<Integer, Integer> itemColour = new LinkedHashMap<Integer, Integer>();
      List<Integer> untouched = new ArrayList<Integer>();

      System.out.println("=== kite shield items ===");
      for (int id : kiteIds) {
         ItemWieldableDef wd = wieldables.get(Integer.valueOf(id));
         if (wd == null) {
            System.out.println(id + " " + items[id].name + " -- no ItemWieldableDef entry, skipping");
            untouched.add(id);
            continue;
         }
         int arrayIndex = wd.sprite - 1; // see class comment: sprite is array-index + 1 on the wire
         if (arrayIndex < 0 || arrayIndex >= animations.length
               || animations[arrayIndex].name == null
               || !animations[arrayIndex].name.equalsIgnoreCase(SOURCE_NAME)) {
            System.out.println(id + " " + items[id].name + " -- sprite=" + wd.sprite
                  + " does not resolve to a squareshield entry, skipping");
            untouched.add(id);
            continue;
         }
         int colour = animations[arrayIndex].charColour;
         System.out.println(id + " " + items[id].name + " -- sprite=" + wd.sprite
               + " -> AnimationDef[" + arrayIndex + "] (squareshield, charColour=" + colour + ")");
         itemColour.put(id, colour);
         if (!colourToSourceIndex.containsKey(colour)) {
            colourToSourceIndex.put(colour, arrayIndex);
         }
      }

      int newEntryCount = colourToSourceIndex.size();
      int firstNewIndex = animations.length; // append-only -- README: "Append, never insert"
      int lastNewIndex = firstNewIndex + newEntryCount - 1;
      int newArchiveBase = EntityFrameLayout.nextFreeArchiveBase(animations); // == mudclient.loadEntity()'s next animationNumber

      System.out.println();
      System.out.println("would append " + newEntryCount + " \"kiteshield\" AnimationDef entries at indices "
            + firstNewIndex + ".." + lastNewIndex + " (one per distinct colour: " + colourToSourceIndex.keySet() + ")");
      System.out.println("would append 18 new sprite frames at Sprites.xml.data ids " + newArchiveBase
            + ".." + (newArchiveBase + 17) + " (15 base + 3 hasA, per mudclient.loadEntity())");

      // ---- PROTOCOL TRAP: refuse before writing anything, see class comment ----
      guardBeforeWriting(project, lastNewIndex, animations.length);

      // ---- everything past this point is unreachable on this data today,
      // but is the correct, complete implementation for the day it isn't. ----

      byte[] archiveBytes = readBytes(project.cache("Sprites.xml.data"));
      List<JagArchive.Entry> entries = JagArchive.unpack(archiveBytes);
      Map<Integer, JagArchive.Entry> byId = new HashMap<Integer, JagArchive.Entry>();
      for (JagArchive.Entry e : entries) {
         byId.put(Integer.valueOf(e.nameHash), e);
      }

      // step 2: derive the 18 kite frames from the squareshield source (any one colour -- frames are shared)
      int sourceBase = EntityFrameLayout.computeUniqueBase(animations, SOURCE_NAME);
      List<RscSprite> kiteFrames = new ArrayList<RscSprite>(18);
      for (int i = 0; i < 18; i++) {
         JagArchive.Entry src = byId.get(Integer.valueOf(sourceBase + i));
         if (src == null) {
            throw new IllegalStateException("missing squareshield source frame at archive id " + (sourceBase + i));
         }
         RscSprite square = RscSprite.decode(src.data, null);
         kiteFrames.add(deriveKiteFrame(square));
      }

      // step 3: append the 18 new frames to the archive
      for (int i = 0; i < 18; i++) {
         entries.add(new JagArchive.Entry(newArchiveBase + i, kiteFrames.get(i).encode(null)));
      }
      byte[] repacked = JagArchive.pack(entries);

      // step 4: append the AnimationDef entries, one per distinct colour
      AnimationDef[] biggerAnimations = new AnimationDef[animations.length + newEntryCount];
      System.arraycopy(animations, 0, biggerAnimations, 0, animations.length);
      int i = 0;
      Map<Integer, Integer> colourToNewIndex = new LinkedHashMap<Integer, Integer>();
      for (Map.Entry<Integer, Integer> e : colourToSourceIndex.entrySet()) {
         int colour = e.getKey();
         int sourceIndex = e.getValue();
         AnimationDef fresh = new AnimationDef();
         fresh.name = TARGET_NAME;
         fresh.charColour = colour;
         fresh.genderModel = animations[sourceIndex].genderModel; // copied from squareshield, per spec
         fresh.hasA = true;
         fresh.hasF = false;
         fresh.number = 0; // the client recomputes this at load, see mudclient.loadEntity()
         int newIndex = animations.length + i;
         biggerAnimations[newIndex] = fresh;
         colourToNewIndex.put(colour, newIndex);
         i++;
      }

      // step 5: repoint each kite item's ItemWieldableDef.sprite
      for (Map.Entry<Integer, Integer> e : itemColour.entrySet()) {
         int itemId = e.getKey();
         int colour = e.getValue();
         ItemWieldableDef wd = wieldables.get(Integer.valueOf(itemId));
         wd.sprite = colourToNewIndex.get(colour) + 1; // array index -> wire sprite value, see class comment
      }

      // ---- save: cache-only Animations, server+cache Sprites, server-only ItemWieldableDef twins ----
      project.write(project.cache("Sprites.xml.data"), repacked);
      defs.save(biggerAnimations, project.cache("Animations.xml.data"));
      defs.save(wieldables, project.defExtra("ItemWieldableDef.xml"), project.defExtra("ItemWieldableDef.xml.gz"));

      System.out.println("done -- " + newEntryCount + " kiteshield entries appended, "
            + itemColour.size() + " items repointed.");
   }

   /**
    * Re-derives the 18 "kiteshield" frames from the real squareshield source
    * and overwrites them in place at whichever archive ids they already
    * claimed (found via computeUniqueBase, same walk the original append
    * used) -- no AnimationDef or ItemWieldableDef change, those are already
    * correct from the first run. This is what makes deriveKiteFrame changes
    * (the rim fix, then the brown cross) re-appliable to an already-deployed
    * checkout without re-running the append and risking duplicate entries.
    */
   private static void rederiveFrames(ServerProject project, AnimationDef[] animations) throws IOException {
      byte[] archiveBytes = readBytes(project.cache("Sprites.xml.data"));
      List<JagArchive.Entry> entries = JagArchive.unpack(archiveBytes);
      Map<Integer, JagArchive.Entry> byId = new HashMap<Integer, JagArchive.Entry>();
      for (JagArchive.Entry e : entries) {
         byId.put(Integer.valueOf(e.nameHash), e);
      }

      int sourceBase = EntityFrameLayout.computeUniqueBase(animations, SOURCE_NAME);
      int kiteBase = EntityFrameLayout.computeUniqueBase(animations, TARGET_NAME);

      Map<Integer, byte[]> rebuiltById = new HashMap<Integer, byte[]>();
      for (int i = 0; i < 18; i++) {
         JagArchive.Entry src = byId.get(Integer.valueOf(sourceBase + i));
         if (src == null) {
            throw new IllegalStateException("missing squareshield source frame at archive id " + (sourceBase + i));
         }
         RscSprite square = RscSprite.decode(src.data, null);
         RscSprite kite = deriveKiteFrame(square);
         rebuiltById.put(Integer.valueOf(kiteBase + i), kite.encode(null));
      }

      List<JagArchive.Entry> finalEntries = new ArrayList<JagArchive.Entry>(entries.size());
      for (JagArchive.Entry e : entries) {
         byte[] replacement = rebuiltById.get(Integer.valueOf(e.nameHash));
         finalEntries.add(replacement != null ? new JagArchive.Entry(e.nameHash, replacement) : e);
      }

      byte[] repacked = JagArchive.pack(finalEntries);
      project.write(project.cache("Sprites.xml.data"), repacked);
      System.out.println("done -- 18 kiteshield frames re-derived (archive ids " + kiteBase
            + ".." + (kiteBase + 17) + ").");
   }

   /**
    * The protocol trap. On the original protocol only array indices 0..254
    * (sprite values 1..255) survive PlayerUpdatePacketBuilder.java's addByte /
    * mudclient.java's getUnsignedByte round trip; see class comment for the
    * full trace and the crossbow/longbow proof that array index = sprite - 1.
    * Past that ceiling, this only proceeds when the checkout's own server
    * source demonstrably sends each worn slot as a short (the 2026-08-05
    * widening) -- a constant can't know which protocol generation the checkout
    * this toolkit was pointed at is on.
    */
   private static void guardBeforeWriting(ServerProject project, int lastNewIndex, int tableSizeBefore)
         throws IOException {
      int lastNewSprite = lastNewIndex + 1;
      if (lastNewSprite <= MAX_WIRE_BYTE) {
         return; // representable even on the original one-byte protocol
      }
      if (lastNewSprite <= MAX_WIRE_SHORT && wornSlotsSentAsShorts(project)) {
         return;
      }
      throw new IllegalStateException(
            "BLOCKED: the new \"kiteshield\" AnimationDef entries would occupy array index "
                  + lastNewIndex + " (ItemWieldableDef.sprite=" + lastNewSprite + "), but this rscd-server "
                  + "checkout's PlayerUpdatePacketBuilder.java does not (verifiably) send each equipped-item "
                  + "sprite as an addShort -- on the original protocol each slot is a single addByte the "
                  + "client reads back as one unsigned byte minus one, so only sprite values 1.." + MAX_WIRE_BYTE
                  + " (array indices 0.." + (MAX_WIRE_BYTE - 1) + ") round-trip correctly, and the AnimationDef "
                  + "table already has " + tableSizeBefore + " entries (indices 0.." + (tableSizeBefore - 1)
                  + "). Writing anyway would silently render the wrong item on every player wearing one. "
                  + "Widen the appearance packet's per-slot field to a short on BOTH the server "
                  + "(PlayerUpdatePacketBuilder.java) and the client (mudclient.java's appearance read) and "
                  + "rerun -- refusing to write anything. See the KiteShieldBuild acceptance report for the "
                  + "full citation trail.");
   }

   /**
    * True only when the checkout's PlayerUpdatePacketBuilder.java worn-items
    * loop verifiably writes shorts: finds the "for (... getWornItems())" loop
    * and checks the statement inside its braces is an addShort, not addByte.
    * Anything unreadable or unrecognisable answers false -- the caller then
    * refuses, which fails safe (no write) rather than fails broken (bad
    * graphics on a byte-protocol server).
    */
   private static boolean wornSlotsSentAsShorts(ServerProject project) throws IOException {
      File builder = new File(project.root(),
            "src/org/rscdaemon/server/packetbuilder/client/PlayerUpdatePacketBuilder.java");
      if (!builder.isFile()) {
         return false;
      }
      String source = new String(readBytes(builder), "UTF-8");
      int loop = source.indexOf("getWornItems()) {");
      if (loop < 0) {
         return false;
      }
      int close = source.indexOf('}', loop);
      if (close < 0) {
         return false;
      }
      String body = source.substring(loop, close);
      return body.contains("addShort") && !body.contains("addByte");
   }

   /**
    * A classic heater/kite silhouette derived from a squareshield frame:
    * round/flat top kept exactly as the source drew it, tapering smoothly to
    * a point over the bottom portion. Dimensions, offsets, fullWidth/
    * fullHeight and every KEPT pixel's exact ARGB value are untouched --
    * which is what keeps the grey "metal" pixels tinting under charColour
    * exactly the way they do for squareshield (GameImage.spritePlotTransparent
    * only recolours a pixel when r==g==b; anything else, including any
    * coloured trim this sprite has, passes through unchanged either way).
    *
    * THE RIM. squareshield's own silhouette carries a ~1px bright highlight
    * (the "silver border") right at its outer edge, with the fill colour one
    * step darker just inside it -- confirmed by sampling real frames: e.g.
    * frame 0's left column is 0xE4D9E4 (luminance ~224) against an 0xA9A1A9
    * (luminance ~166) fill just inside it. That rim sits at the FULL-WIDTH
    * outer columns. A naive taper (keep source pixel if its column is inside
    * the shrinking half-width, else drop it) clips exactly those outer
    * columns away as soon as the taper narrows past them, so every row in
    * the tapered region loses its rim and exposes bare fill colour at the
    * new edge -- the "condensed to a point, lost its border" look. The fix
    * repaints a rim along the NEW edge the taper creates, sampling the real
    * rim/bevel colours from the frame's own last untouched row so a
    * left-lit frame and a right-lit frame each keep whichever side actually
    * has the highlight in that frame, rather than guessing one colour for
    * all 18.
    *
    * Derives IN PLACE on the freshly-decoded source sprite and returns it,
    * rather than copying fields into a new RscSprite: the header has one
    * field this method must preserve but cannot see -- the private
    * requiresShift byte, deliberately outside the frozen public surface.
    * An earlier version built a new RscSprite and copied every public field,
    * which silently encoded requiresShift=0; GameImage draws a shift-less
    * entity sprite as the WHOLE 64x102 frame cell instead of a cropped
    * rectangle offset inside it, so every kite shield rendered torso-sized
    * and misplaced. Mutating the decode keeps the entire header byte-for-
    * byte and only touches pixels.
    */
   static RscSprite deriveKiteFrame(RscSprite square) {
      RscSprite kite = square;
      int w = square.width, h = square.height;
      int[] sourcePixels = square.pixels;
      kite.pixels = new int[sourcePixels.length];

      // top ~45% of the frame is the shield's rounded/flat top -- kept at
      // full width, same as a real heater shield's silhouette; the rest
      // tapers linearly to a point at the last row.
      int topRow = (int) Math.round(h * 0.45);
      double centreX = (w - 1) / 2.0;
      double fullHalfWidth = w / 2.0;
      int taperRows = h - 1 - topRow;

      // ---- sample the real rim/bevel colours from the last untouched row,
      // one per side -- this is the source's own edge treatment, not a guess ----
      int sampleRow = Math.min(topRow, h - 1);
      int rowBase0 = sampleRow * w;
      int lx0 = -1, rx0 = -1;
      for (int x = 0; x < w; x++) {
         if (sourcePixels[rowBase0 + x] != TRANSPARENT) {
            if (lx0 < 0) {
               lx0 = x;
            }
            rx0 = x;
         }
      }
      int leftRim = TRANSPARENT, leftBevel = TRANSPARENT, rightRim = TRANSPARENT, rightBevel = TRANSPARENT;
      if (lx0 >= 0) {
         leftRim = sourcePixels[rowBase0 + lx0];
         leftBevel = sourcePixels[rowBase0 + Math.min(lx0 + 1, rx0)];
         rightRim = sourcePixels[rowBase0 + rx0];
         rightBevel = sourcePixels[rowBase0 + Math.max(rx0 - 1, lx0)];
      }

      for (int y = 0; y < h; y++) {
         int rowBase = y * w;
         if (y <= topRow || taperRows <= 0) {
            System.arraycopy(sourcePixels, rowBase, kite.pixels, rowBase, w); // untouched
            continue;
         }

         double t = (double) (y - topRow) / (double) taperRows; // 0 at topRow, 1 at the last row
         double allowedHalfWidth = fullHalfWidth * (1.0 - t);

         int lx = -1, rx = -1;
         for (int x = 0; x < w; x++) {
            int i = rowBase + x;
            int srcPixel = sourcePixels[i];
            boolean withinTaper = Math.abs(x - centreX) + 0.5 <= allowedHalfWidth;
            if (srcPixel != TRANSPARENT && withinTaper) {
               kite.pixels[i] = srcPixel;
               if (lx < 0) {
                  lx = x;
               }
               rx = x;
            } else {
               kite.pixels[i] = TRANSPARENT;
            }
         }
         if (lx < 0) {
            continue; // taper fully closed this row (shouldn't happen before the last row, but stay safe)
         }

         // repaint the rim the taper just clipped away, following the
         // narrowing edge down to the point -- symmetric, unless the row is
         // too narrow to hold both sides without them colliding.
         if (rx - lx >= 3) {
            if (leftRim != TRANSPARENT) {
               kite.pixels[rowBase + lx] = leftRim;
               kite.pixels[rowBase + lx + 1] = leftBevel;
            }
            if (rightRim != TRANSPARENT) {
               kite.pixels[rowBase + rx] = rightRim;
               kite.pixels[rowBase + rx - 1] = rightBevel;
            }
         } else {
            // the point itself -- too narrow for two independent rims, so
            // just cap it with whichever rim colour this frame actually has.
            int tipColour = (leftRim != TRANSPARENT) ? leftRim : rightRim;
            if (tipColour != TRANSPARENT) {
               for (int x = lx; x <= rx; x++) {
                  kite.pixels[rowBase + x] = tipColour;
               }
            }
         }
      }
      return kite;
   }

   private static byte[] readBytes(File f) throws IOException {
      return java.nio.file.Files.readAllBytes(f.toPath());
   }

   private KiteShieldBuild() {
   }
}
