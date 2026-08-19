package org.rscd.toolkit.sprite;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.rscd.toolkit.io.defs.AnimationDef;

/*
 * Mirrors mudclient.loadEntity() (mudclient.java:5693-5719): each
 * case-insensitive-unique AnimationDef.name claims a fixed 27-slot block in
 * Sprites.xml.data, in table order. Verified against the real archive
 * (org.rscd.toolkit.examples.KiteShieldBuild's derivation, and again while
 * building the Animations frame viewer): a def with hasA=hasF=false only has
 * archive entries for the first 15 of its 27 slots; hasA=true adds 3 more
 * (18 total); hasA=hasF=true fills all 27. No real def has hasF=true alone
 * to confirm that combination separately, but the two confirmed cases are
 * both exactly 15 + 3*hasA + 9*hasF with no gap in between, so the slots
 * are contiguous from 0 regardless of which flag contributed them.
 *
 * Extracted from KiteShieldBuild, which originally carried computeUniqueBase
 * and nextFreeArchiveBase privately -- the Animations module's frame viewer
 * needs the identical walk to find a def's own frames, so this moved here
 * rather than being duplicated a second time.
 */
public final class EntityFrameLayout {

   /** Slots reserved per unique name, whether or not all of them hold a real frame -- see class comment. */
   public static final int BLOCK_SIZE = 27;

   /**
    * The archive id the FIRST occurrence of name was assigned. Mirrors
    * mudclient.loadEntity() exactly.
    */
   public static int computeUniqueBase(AnimationDef[] animations, String name) {
      Map<String, Integer> assigned = new LinkedHashMap<String, Integer>();
      int animationNumber = 0;
      for (AnimationDef a : animations) {
         String key = a.name.toLowerCase();
         if (!assigned.containsKey(key)) {
            assigned.put(key, Integer.valueOf(animationNumber));
            animationNumber += BLOCK_SIZE;
         }
      }
      Integer got = assigned.get(name.toLowerCase());
      if (got == null) {
         throw new IllegalStateException("no AnimationDef named " + name);
      }
      return got.intValue();
   }

   /** The archive id a brand-new unique name appended at the end would claim -- same walk, no target. */
   public static int nextFreeArchiveBase(AnimationDef[] animations) {
      Set<String> seen = new HashSet<String>();
      int animationNumber = 0;
      for (AnimationDef a : animations) {
         if (seen.add(a.name.toLowerCase())) {
            animationNumber += BLOCK_SIZE;
         }
      }
      return animationNumber;
   }

   /**
    * How many of a def's 27 slots actually hold a real frame in the archive
    * -- 15 base, +3 if hasA, +9 if hasF. See class comment for the real-data
    * verification.
    */
   public static int frameCount(AnimationDef def) {
      return 15 + (def.hasA ? 3 : 0) + (def.hasF ? 9 : 0);
   }

   private EntityFrameLayout() {
   }
}
