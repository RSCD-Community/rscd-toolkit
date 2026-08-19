package org.rscd.toolkit.modules.items;

/*
 * ItemWieldableDef.requiredStats keys are stat ids, not names, and nothing
 * else in this checkout documents the id -> stat mapping. Cross-checked
 * against the live data rather than assumed: Rune long sword (item 75)
 * requires stat 0 = 40, and Rune Plate Mail Body (item 401) requires stat
 * 1 = 40 -- exactly RSC's known 40 Attack / 40 Defense rune requirements.
 * The rest of this order is RSC's standard 18-skill order.
 *
 * Display convenience only: nothing is written back through this array, so
 * a wrong guess here could never corrupt a document, only mislabel a combo
 * box.
 */
final class RscStats {

   static final String[] NAMES = {
      "Attack", "Defense", "Strength", "Hits", "Ranged", "Prayer", "Magic",
      "Cooking", "Woodcutting", "Fletching", "Fishing", "Firemaking",
      "Crafting", "Smithing", "Mining", "Herblaw", "Agility", "Thieving"
   };

   static String name(int statId) {
      return statId >= 0 && statId < NAMES.length ? NAMES[statId] : ("Stat " + statId);
   }

   private RscStats() {
   }
}
