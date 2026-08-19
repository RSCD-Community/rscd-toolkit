package org.rscd.toolkit.modules.common;

/*
 * A raw PNG's alpha=0 pixels are rarely the exact 0x00FF00FF sentinel
 * RscSprite.encode() looks for (see RscSprite's own class comment, "PIXEL
 * CONVENTION") -- most image editors export transparency as alpha=0 over
 * black or whatever colour was last there. Left unconverted, encode() would
 * write those pixels as ordinary opaque ARGB ints (the client blits with a
 * raw "!=0" test, never real alpha compositing), turning every transparent
 * area of an imported replacement into a solid colour hole. Anything
 * mostly-transparent collapses to the sentinel; everything else is forced
 * fully opaque, matching how decode() already treats every non-sentinel
 * pixel it reads back out of the real archive.
 *
 * Shared by every module that imports a replacement frame/icon from a file
 * (Animations' frame grid, Items' icon preview) so this rule can't drift
 * between them.
 */
public final class SpriteImportNormalizer {

   public static int[] normalize(int[] rgba) {
      int[] out = new int[rgba.length];
      for (int i = 0; i < rgba.length; i++) {
         int argb = rgba[i];
         int alpha = argb >>> 24;
         out[i] = (alpha < 128) ? 0x00FF00FF : (0xFF000000 | (argb & 0xFFFFFF));
      }
      return out;
   }

   private SpriteImportNormalizer() {
   }
}
