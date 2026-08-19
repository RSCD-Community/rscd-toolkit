package org.rscd.toolkit.io.defs;

/*
 * One <ItemLoc> from ItemLoc.xml: a ground-item spawn -- what lies where,
 * how many, and how long it takes to come back after being picked up.
 */
public class ItemLoc {

   public int id;
   public int x;
   public int y;
   public int amount;
   public int respawnTime;

   /*
    * For the definition reader (io/XmlObjects), which fills the fields
    * afterwards -- same reasoning as NPCLoc's own no-arg constructor.
    */
   public ItemLoc() {
   }

   public ItemLoc(int id, int x, int y, int amount, int respawnTime) {
      this.id = id;
      this.x = x;
      this.y = y;
      this.amount = amount;
      this.respawnTime = respawnTime;
   }

   public int getId() {
      return id;
   }

   public int getX() {
      return x;
   }

   public int getY() {
      return y;
   }

   public int getAmount() {
      return amount;
   }

   public int getRespawnTime() {
      return respawnTime;
   }
}
