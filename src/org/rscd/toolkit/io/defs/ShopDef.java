package org.rscd.toolkit.io.defs;

import java.util.ArrayList;

/*
 * One shop from the server's locs/Shops.xml.gz (server-only -- the client
 * learns a shop's stock over the wire, so Save here needs a server restart,
 * never a cache deploy). Field declaration order matches the document.
 *
 * items and restockRates run in PARALLEL: restockRates[i] is how fast
 * items[i] walks back toward its equilibrium amount (ms per step). The
 * server tolerates a length mismatch by falling back to respawnRate for
 * every line, but the editor keeps them locked together so per-line rates
 * survive edits. minX..maxX / minY..maxY is the rectangle a player must
 * stand in to keep the shop screen open.
 */
public class ShopDef {
   public String name;
   public boolean general;
   public int sellModifier;
   public int buyModifier;
   public int stockSensitivity;
   public int minX;
   public int maxX;
   public int minY;
   public int maxY;
   public int respawnRate;
   public int declineOption;
   public String greeting;
   public String[] options;
   public ArrayList<Object> items;
   public int[] restockRates;
}
