package org.rscd.toolkit.io.defs;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/*
 * One <ItemWieldableDef> from the extras file ItemWieldableDef.xml: what
 * wearing an item does. sprite is an INDEX into the AnimationDef array (the
 * worn look), NOT a sprite id -- and it travels to the client as a single
 * byte of (index + 1), so only indices 0-254 survive the wire (see
 * examples/KiteShieldBuild's guard). type/wieldPos say which equipment slot
 * it occupies, the *Points fields are the bonuses, requiredStats maps stat
 * index to required level.
 *
 * wieldPos and femaleOnly stay private exactly as the documents expect --
 * XmlObjects and XmlWriter reach private fields via reflection; the setters
 * exist because editor UI code cannot.
 *
 * The server's copy also resolves an affectedTypes list through
 * EntityHandler's loaded ItemAffectedTypes table; the toolkit is a document
 * editor, not a running world, so that lookup lives with whichever module
 * loads the table rather than as a hidden global here.
 */
public class ItemWieldableDef {

   public int sprite;
   public int type;
   private int wieldPos;
   public int armourPoints;
   public int weaponAimPoints;
   public int weaponPowerPoints;
   public int magicPoints;
   public int prayerPoints;
   public int rangePoints;
   public HashMap<Integer, Integer> requiredStats;
   private boolean femaleOnly;

   public int getSprite() {
      return sprite;
   }

   public int getType() {
      return type;
   }

   public int getWieldPos() {
      return wieldPos;
   }

   public void setWieldPos(int wieldPos) {
      this.wieldPos = wieldPos;
   }

   public int getArmourPoints() {
      return armourPoints;
   }

   public int getWeaponAimPoints() {
      return weaponAimPoints;
   }

   public int getWeaponPowerPoints() {
      return weaponPowerPoints;
   }

   public int getMagicPoints() {
      return magicPoints;
   }

   public int getPrayerPoints() {
      return prayerPoints;
   }

   public int getRangePoints() {
      return rangePoints;
   }

   public Set<Map.Entry<Integer, Integer>> getStatsRequired() {
      return requiredStats.entrySet();
   }

   public boolean femaleOnly() {
      return femaleOnly;
   }

   public void setFemaleOnly(boolean femaleOnly) {
      this.femaleOnly = femaleOnly;
   }
}
