package org.rscd.toolkit.io.defs;

/*
 * One <ItemDef> from ItemDef.xml: the item's identity as both server and
 * client see it -- inventory command, price, inventory sprite id, the
 * stack/wield flags, and the colour mask the client tints the sprite with.
 * The array position in the document is the item id.
 */
public class ItemDef extends EntityDef {

   public String command;
   public int basePrice;
   public int sprite;
   public boolean stackable;
   public boolean wieldable;
   public int pictureMask;

   public String getCommand() {
      return command;
   }

   public int getSprite() {
      return sprite;
   }

   public int getBasePrice() {
      return basePrice;
   }

   public boolean isStackable() {
      return stackable;
   }

   public boolean isWieldable() {
      return wieldable;
   }

   public int getPictureMask() {
      return pictureMask;
   }
}
