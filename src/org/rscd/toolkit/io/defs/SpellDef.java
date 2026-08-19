package org.rscd.toolkit.io.defs;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/*
 * One <SpellDef> from SpellDef.xml: a spell's level, type, experience, and
 * its rune cost as a map of item id to count. The field is a concrete
 * HashMap, not Map, because XmlObjects instantiates the declared field type
 * when it reads the <requiredRunes> subtree.
 */
public class SpellDef extends EntityDef {

   public int reqLevel;
   public int type;
   public int runeCount;
   public HashMap<Integer, Integer> requiredRunes;
   public int exp;

   public int getReqLevel() {
      return reqLevel;
   }

   public int getSpellType() {
      return type;
   }

   public int getRuneCount() {
      return runeCount;
   }

   public Set<Map.Entry<Integer, Integer>> getRunesRequired() {
      return requiredRunes.entrySet();
   }

   public int getExp() {
      return exp;
   }
}
