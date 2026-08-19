package org.rscd.toolkit.io.defs;

/*
 * One row of an NPC's <drops> table (nested inside NPCDef). Weight 0 means a
 * guaranteed drop handed out before the weighted roll; id -2 is the rare
 * drop table sentinel; any other negative id is a weighted "nothing" -- the
 * NPCs module renders all four cases distinctly.
 */
public class ItemDropDef {

   public int id;
   public int amount;
   public int weight;

   public int getID() {
      return id;
   }

   public int getAmount() {
      return amount;
   }

   public int getWeight() {
      return weight;
   }
}
