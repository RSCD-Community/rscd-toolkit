package org.rscd.toolkit.modules.world;

import java.awt.Color;
import java.io.IOException;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.TileDef;
import org.rscd.toolkit.project.ServerProject;

/*
 * Ground colour for the map view, built from two fields the real client and
 * server already read to answer the same two questions -- not invented for
 * this viewer:
 *
 *  - the base shade for bare ground (no overlay) comes from EngineHandle's
 *    own groundTextureArray gradient, indexed by groundTexture
 *    (rscd-community-client src/org/rscdaemon/client/Camera.java:3265,
 *    method305(r,g,b); EngineHandle.java's constructor, ~line 1443-1457,
 *    builds the 256-entry table this reproduces verbatim, arithmetic and
 *    all);
 *  - a groundOverlay > 0 overrides that with TileDef[overlay-1].colour --
 *    exactly how WorldLoader.loadSection decides whether the ground is
 *    walkable (rscd-server src/org/rscdaemon/server/io/WorldLoader.java,
 *    "EntityHandler.getTileDef(groundOverlay - 1).getObjectType()").
 *
 * Both fields pack a flat colour the same way: colour == -1 - ((r/8)*1024 +
 * (g/8)*32 + (b/8)), i.e. a negated 15-bit high-colour word (5 bits each of
 * r, g, b). Decoding is the exact inverse. Checked against the real
 * TileDef.xml.gz (25 entries, the genuine vanilla count per
 * tools/jagcache/README.md): colour == -1 decodes to black and marks the two
 * entries whose "unknown" flag is the same one WorldLoader reads as
 * "indoors" -- consistent with a void/blocked appearance, not a guess.
 *
 * Not every TileDef colour is negative, though: several of the real entries
 * are small non-negative numbers (1, 3, 25, 32, even a bare 12345678) that
 * are texture references, not colours -- those overlays are Jagex bitmaps
 * (wood flooring, water animation, ...) this toolkit has no image data for.
 * Those fall back to a plain placeholder, shaded only by whether
 * TileDef.objectType marks the ground blocked, rather than an invented RGB.
 */
public final class TilePalette {

   private static final Color VOID_COLOUR = Color.BLACK;

   /** Placeholder for a textured overlay with no flat RGB in TileDef -- see class comment. */
   private static final Color TEXTURED_WALKABLE = new Color(196, 176, 132);

   /** Same, but TileDef.objectType != 0 (WorldLoader would mark this ground blocked). */
   private static final Color TEXTURED_BLOCKED = new Color(120, 108, 84);

   private final int[] textureGradient = new int[256];
   private final TileDef[] tileDefs;

   public TilePalette(ServerProject project) {
      buildGradient();
      tileDefs = loadTileDefs(project);
   }

   private static TileDef[] loadTileDefs(ServerProject project) {
      try {
         Defs defs = new Defs(project);
         Object doc = defs.load(project.def("TileDef.xml.gz"));
         return doc instanceof TileDef[] ? (TileDef[]) doc : new TileDef[0];
      } catch (IOException e) {
         return new TileDef[0]; // overlay colouring degrades to the bare texture gradient
      }
   }

   /*
    * EngineHandle's constructor (client): four 64-entry bands forming one
    * continuous 256-entry gradient -- white fading to green (grass
    * highlight to shadow), green to olive, olive to brown, and brown back to
    * green. Reproduced exactly, including the truncating int casts.
    */
   private void buildGradient() {
      for (int i = 0; i < 64; i++) {
         textureGradient[i] = packRgb(255 - i * 4, 255 - (int) (i * 1.75), 255 - i * 4);
      }
      for (int i = 0; i < 64; i++) {
         textureGradient[i + 64] = packRgb(i * 3, 144, 0);
      }
      for (int i = 0; i < 64; i++) {
         textureGradient[i + 128] = packRgb(192 - (int) (i * 1.5), 144 - (int) (i * 1.5), 0);
      }
      for (int i = 0; i < 64; i++) {
         textureGradient[i + 192] = packRgb((int) (96 - i * 1.5), (int) (48 + i * 1.5), 0);
      }
   }

   private static int packRgb(int r, int g, int b) {
      return (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
   }

   private static int clamp(int v) {
      return v < 0 ? 0 : (v > 255 ? 255 : v);
   }

   /** The base ground colour for a bare tile (groundOverlay == 0), from its groundTexture byte. */
   public Color base(int groundTexture) {
      return new Color(textureGradient[groundTexture & 0xFF]);
   }

   /** The overlay colour for a groundOverlay byte, or null for 0 (no overlay -- use base()). */
   public Color overlay(int groundOverlay) {
      int idx = (groundOverlay & 0xFF) - 1;
      if (idx < 0) {
         return null;
      }
      if (idx >= tileDefs.length) {
         return TEXTURED_WALKABLE; // overlay id outside the loaded TileDef table
      }
      TileDef def = tileDefs[idx];
      if (def.colour < 0) {
         return decodeRgb16(def.colour);
      }
      return def.objectType != 0 ? TEXTURED_BLOCKED : TEXTURED_WALKABLE;
   }

   public Color voidColour() {
      return VOID_COLOUR;
   }

   /** Inverse of the client's method305: colour == -1 - ((r/8)*1024 + (g/8)*32 + (b/8)). */
   private static Color decodeRgb16(int colour) {
      int n = -1 - colour;
      int r = ((n >> 10) & 31) << 3;
      int g = ((n >> 5) & 31) << 3;
      int b = (n & 31) << 3;
      return new Color(r, g, b);
   }
}
