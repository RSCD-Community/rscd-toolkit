package org.rscd.toolkit.io.defs;

/*
 * One <PrayerDef> from PrayerDef.xml: the level a prayer unlocks at and how
 * fast it drains prayer points while active.
 */
public class PrayerDef extends EntityDef {

   public int reqLevel;
   public int drainRate;

   public int getReqLevel() {
      return reqLevel;
   }

   public int getDrainRate() {
      return drainRate;
   }
}
