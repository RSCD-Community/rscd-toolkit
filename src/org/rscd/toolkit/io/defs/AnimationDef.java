package org.rscd.toolkit.io.defs;

/*
 * One <AnimationDef> from the cache-only Animations.xml.data -- the client's
 * worn-appearance table; the server never loads it. The array is POSITIONAL:
 * ItemWieldableDef.sprite indexes into it (as index + 1 on the wire), so
 * entries are appended, never inserted. Each case-insensitive-unique name
 * claims a block of 27 sprite-archive slots (15 base, +3 if hasA, +9 if
 * hasF); duplicate names share the earlier entry's frames and differ only by
 * charColour tint.
 */
public class AnimationDef {

   public String name;
   public int charColour;
   public int genderModel;
   public boolean hasA;
   public boolean hasF;
   public int number;

   public String getName() {
      return name;
   }

   public int getCharColour() {
      return charColour;
   }

   public int getGenderModel() {
      return genderModel;
   }

   public boolean hasA() {
      return hasA;
   }

   public boolean hasF() {
      return hasF;
   }

   public int getNumber() {
      return number;
   }
}
