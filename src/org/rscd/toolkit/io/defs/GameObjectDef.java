package org.rscd.toolkit.io.defs;

/*
 * One <GameObjectDef> from Objects.xml (conf name GameObjectDef.xml): a
 * scenery object -- its footprint in tiles, its 3D model name, and its
 * pathing type. The command getters lower-case on the way out for the same
 * reason DoorDef's do: mixed-case documents, lower-case comparisons.
 */
public class GameObjectDef extends EntityDef {

   public String command1;
   public String command2;
   public int type;
   public int width;
   public int height;
   public int groundItemVar;
   public String objectModel;

   public String getObjectModel() {
      return objectModel;
   }

   public String getCommand1() {
      return command1.toLowerCase();
   }

   public String getCommand2() {
      return command2.toLowerCase();
   }

   public int getType() {
      return type;
   }

   public int getWidth() {
      return width;
   }

   public int getHeight() {
      return height;
   }

   public int getGroundItemVar() {
      return groundItemVar;
   }
}
