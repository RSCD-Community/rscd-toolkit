package org.rscd.toolkit.io.defs;

/*
 * An <InvItem> line inside a ShopDef's items -- the toolkit's copy of the
 * server's InvItem, holding just what the shop document writes (the server
 * class keeps id on its Entity superclass; name-matching makes that
 * difference invisible here).
 */
public class ShopInvItem {
   public int id;
   public int amount;
}
