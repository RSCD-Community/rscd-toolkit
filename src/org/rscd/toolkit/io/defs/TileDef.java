package org.rscd.toolkit.io.defs;

/*
 * One <TileDef> from TileDef.xml: how a ground-overlay value renders and
 * behaves -- its map colour, an unlabelled flag the original data carries
 * ("unknown" is the actual tag name in the documents), and the passability
 * class the pathfinder reads.
 */
public class TileDef {

   public int colour;
   public int unknown;
   public int objectType;

   public int getColour() {
      return colour;
   }

   public int getUnknown() {
      return unknown;
   }

   public int getObjectType() {
      return objectType;
   }
}
