package org.rscd.toolkit.sprite;

import java.awt.image.BufferedImage;

/*
 * One RSC sprite -- decoded to plain ARGB ints so Swing can display and edit
 * it directly, encoded back to the byte layout the client's own sprite
 * loader expects.
 *
 * TWO ON-DISK SHAPES, ONE IN-MEMORY ONE. Probing the real archive settles
 * which shape actually matters: every entry unpacked out of the genuine
 * Sprites.xml.data (via JagArchive) parses cleanly as model/Sprite.java's
 * self-contained "already resolved" layout --
 *
 *   int width; int height; byte requiresShift; int xShift; int yShift;
 *   int fullWidth; int fullHeight;                          (25 bytes)
 *   width*height big-endian ARGB ints                       (the pixels)
 *
 * -- with the trailing byte count matching width*height*4 exactly, no
 * leftover and no shortfall, for every sampled id. That is the format
 * decode()/encode() are built around, and it is also why fullWidth/fullHeight
 * are already this class's field names: they are the same two scale-reference
 * ints GameImage.spriteClip1 reads back out of a loaded Sprite.
 *
 * decode()'s second parameter exists for the OTHER shape this class's own
 * doc-comment history points at: the classic indexed format described by the
 * v25 reference sprite editor's SpriteLoader.loadAnimation -- a shared
 * index.dat holding per-frame width/height/shift/palette metadata, with the
 * matching .dat holding only palette-index bytes, one per pixel. No file
 * anywhere in rscd-server's cache_data is actually shaped like that any more
 * (there is no media.dat/entity.dat/index.dat trio to be found), so this path
 * is carried for completeness and cannot be exercised against real data the
 * way the resolved-format path has been. decode() tries the resolved shape
 * first (it is the one every real entry actually is) and only falls back to
 * the indexed shape -- which needs a non-empty index -- when the byte count
 * does not add up.
 *
 * PIXEL CONVENTION. Both on-disk shapes store transparency as a sentinel
 * (int 0 in the resolved layout, palette slot 0 -- hard-wired to 0xff00ff --
 * in the indexed one); the client blits them with a raw "!=0" test, never
 * through Java's alpha compositing. Scanning every real pixel in
 * Sprites.xml.data shows the resolved layout's non-zero ints actually come in
 * two shapes: most already carry a 0x00 top byte (an implicit-alpha 24-bit
 * RGB, opaque despite the missing alpha bit -- the older convention), but a
 * real minority (77445 of 4012222 sampled) already carry 0xFF there, i.e. a
 * fully-formed opaque ARGB int. Losing track of which shape a pixel came
 * from is exactly what breaks a round trip: collapsing an already-0xFF pixel
 * back down to a bare 24-bit value re-decodes as raw 0 next time through --
 * the transparent sentinel -- silently turning opaque black into a hole.
 * decode() normalises both shapes up to a real ARGB int (0x00FF00FF, alpha
 * 0, for the sentinel; the int unchanged if its top byte is already 0xFF;
 * 0xFF000000 | rgb otherwise) and encode() writes that ARGB straight back
 * unmasked (only the sentinel maps to a literal 0) -- which is stable under
 * repetition: once a pixel's top byte is 0xFF, both directions leave it
 * alone forever. Because 0x00FF00FF-with-alpha-0 is a value only decode()
 * itself ever produces (colours[0] is reserved in the indexed palette, and
 * the resolved layout's own opaque pixels always end up with alpha 0xFF),
 * toImage()/fromImage() need no special-case colour at all -- unlike
 * model/Sprite.java's own toImage(), which has to fake one because its
 * pixels are never real ARGB.
 *
 * SIGNATURES ARE FROZEN -- module code compiles against this surface.
 */
public final class RscSprite {

   public int width;
   public int height;
   public int xOffset;
   public int yOffset;
   public int fullWidth;
   public int fullHeight;
   /** ARGB pixels, width*height; 0xFF00FF magenta is the transparent key. */
   public int[] pixels;

   // Not part of the frozen field set -- kept only so encode() can write
   // back the exact byte a real file had instead of recomputing a guess
   // from xOffset/yOffset (which the indexed format's decode can set true
   // for reasons that have nothing to do with either shift being nonzero).
   private boolean requiresShift;

   public boolean requiresShift() {
      return requiresShift;
   }

   public static RscSprite decode(byte[] dat, byte[] index) {
      if (dat.length >= HEADER_SIZE) {
         int width = i32be(dat, 0);
         int height = i32be(dat, 4);
         if (width > 0 && height > 0 && width < 10000 && height < 10000
               && dat.length == HEADER_SIZE + width * height * 4) {
            return decodeResolved(dat, width, height);
         }
      }
      if (index != null && index.length > 0) {
         return decodeIndexed(dat, index);
      }
      throw new IllegalArgumentException(
            "RscSprite: " + dat.length + " bytes doesn't fit the resolved layout, and no index was given for the indexed one");
   }

   public byte[] encode(byte[] index) {
      // Always the resolved layout: it is the only shape the real archive
      // this toolkit writes back to (Sprites.xml.data) actually uses, and
      // the only one with a verified encoder anywhere in this codebase --
      // same reasoning as JagArchive.pack() always writing a ZIP.
      byte[] out = new byte[HEADER_SIZE + width * height * 4];
      putI32(out, 0, width);
      putI32(out, 4, height);
      out[8] = (byte) (requiresShift ? 1 : 0);
      putI32(out, 9, xOffset);
      putI32(out, 13, yOffset);
      putI32(out, 17, fullWidth);
      putI32(out, 21, fullHeight);
      int p = HEADER_SIZE;
      for (int i = 0; i < pixels.length; i++) {
         int argb = pixels[i];
         // Write the ARGB int through whole, not masked to 24 bits: an
         // already-opaque pixel's 0xFF top byte has to survive, or the next
         // decode reads a bare 24-bit value back and (if its low bits are
         // also 0) mistakes it for the transparent sentinel. See class
         // comment.
         int raw = (argb == TRANSPARENT) ? 0 : argb;
         putI32(out, p, raw);
         p += 4;
      }
      return out;
   }

   public BufferedImage toImage() {
      BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
      img.setRGB(0, 0, width, height, pixels, 0, width);
      return img;
   }

   public static RscSprite fromImage(BufferedImage img) {
      RscSprite s = new RscSprite();
      s.width = img.getWidth();
      s.height = img.getHeight();
      s.pixels = new int[s.width * s.height];
      img.getRGB(0, 0, s.width, s.height, s.pixels, 0, s.width);
      s.fullWidth = s.width;
      s.fullHeight = s.height;
      // No shift/scale metadata to recover from a plain image -- a fresh
      // sprite drawn from scratch has none until something positions it.
      s.xOffset = 0;
      s.yOffset = 0;
      s.requiresShift = false;
      return s;
   }

   // ---- resolved layout: width, height, requiresShift, xShift, yShift,
   // fullWidth, fullHeight, then width*height big-endian ARGB ints ----

   private static final int HEADER_SIZE = 25;
   private static final int TRANSPARENT = 0x00FF00FF;

   private static RscSprite decodeResolved(byte[] dat, int width, int height) {
      RscSprite s = new RscSprite();
      s.width = width;
      s.height = height;
      s.requiresShift = dat[8] == 1;
      s.xOffset = i32be(dat, 9);
      s.yOffset = i32be(dat, 13);
      s.fullWidth = i32be(dat, 17);
      s.fullHeight = i32be(dat, 21);
      s.pixels = new int[width * height];
      int p = HEADER_SIZE;
      for (int i = 0; i < s.pixels.length; i++) {
         int raw = i32be(dat, p);
         p += 4;
         if (raw == 0) {
            s.pixels[i] = TRANSPARENT;
         } else if (raw >>> 24 == 0xFF) {
            s.pixels[i] = raw; // already a complete ARGB int -- leave it alone
         } else {
            s.pixels[i] = 0xFF000000 | (raw & 0xFFFFFF); // implicit-alpha 24-bit RGB, opaque anyway
         }
      }
      return s;
   }

   // ---- indexed layout: dat holds a u16 pointer into index, then one
   // palette-index byte per pixel; index holds the shared per-frame
   // metadata and palette this pointer resolves to. Ported from the v25
   // reference editor's SpriteLoader.loadAnimation, narrowed to one frame
   // -- unexercised against real data (see class comment), kept for
   // completeness rather than as a tested path. ----

   private static RscSprite decodeIndexed(byte[] dat, byte[] index) {
      int p = u16be(dat, 0);
      int fullWidth = u16be(index, p);
      p += 2;
      int fullHeight = u16be(index, p);
      p += 2;
      int paletteSize = index[p++] & 0xFF;
      int[] colours = new int[paletteSize];
      colours[0] = 0xFF00FF; // reserved -- SpriteLoader hard-wires this slot, never stores it
      for (int c = 1; c < paletteSize; c++) {
         colours[c] = ((index[p] & 0xFF) << 16) | ((index[p + 1] & 0xFF) << 8) | (index[p + 2] & 0xFF);
         p += 3;
      }
      int xShift = index[p++] & 0xFF;
      int yShift = index[p++] & 0xFF;
      boolean requiresShift = xShift != 0 || yShift != 0;
      int width = u16be(index, p);
      p += 2;
      int height = u16be(index, p);
      p += 2;
      int dataLoadStyle = index[p++] & 0xFF;

      byte[] indices = new byte[width * height];
      int dp = 2;
      if (dataLoadStyle == 0) {
         for (int i = 0; i < indices.length; i++) {
            indices[i] = dat[dp++];
            if (indices[i] == 0) {
               requiresShift = true;
            }
         }
      } else {
         for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
               byte v = dat[dp++];
               indices[x + y * width] = v;
               if (v == 0) {
                  requiresShift = true;
               }
            }
         }
      }

      RscSprite s = new RscSprite();
      s.width = width;
      s.height = height;
      s.xOffset = xShift;
      s.yOffset = yShift;
      s.fullWidth = fullWidth;
      s.fullHeight = fullHeight;
      s.requiresShift = requiresShift;
      s.pixels = new int[indices.length];
      for (int i = 0; i < s.pixels.length; i++) {
         int rgb = colours[indices[i] & 0xFF];
         if (rgb == 0) {
            rgb = 1; // true black is bumped off the sentinel, same as the client's own decode
         } else if (rgb == 0xFF00FF) {
            rgb = 0; // the reserved slot is the actual transparent sentinel
         }
         s.pixels[i] = (rgb == 0) ? TRANSPARENT : (0xFF000000 | rgb);
      }
      return s;
   }

   private static int u16be(byte[] a, int off) {
      return (a[off] & 0xFF) << 8 | a[off + 1] & 0xFF;
   }

   private static int i32be(byte[] a, int off) {
      return (a[off] & 0xFF) << 24 | (a[off + 1] & 0xFF) << 16 | (a[off + 2] & 0xFF) << 8 | a[off + 3] & 0xFF;
   }

   private static void putI32(byte[] a, int off, int v) {
      a[off] = (byte) (v >>> 24);
      a[off + 1] = (byte) (v >>> 16);
      a[off + 2] = (byte) (v >>> 8);
      a[off + 3] = (byte) v;
   }
}
