package org.rscd.toolkit.modules.world;

/*
 * One .ob3 model out of models36.jag -- parsed for previewing, and since the
 * editor grew out of the preview, mutable and encodable too.
 *
 * Layout (u16s big-endian, i16s signed): vertex count, face count; then the
 * vertex X, Y and Z arrays (i16 each, whole array of X before any Y); then
 * per face: vertex count (u8) -- faces are polygons, not just triangles --
 * then all front fills (i16), all back fills (i16), all intensity flags
 * (u8), and finally each face's vertex index list (u8 per index if the
 * model has fewer than 256 vertices, u16 otherwise).
 *
 * A fill value >= 0 is a texture id; a negative fill encodes a flat 15-bit
 * colour, -1 - (r/8 << 10 | g/8 << 5 | b/8); 32767 marks "no fill". The
 * preview paints textures as a neutral brown (the toolkit does not unpack
 * texture sprites for this) and skips no-fill sides.
 *
 * The intensity flag is a boolean to the client (Model's byte constructor:
 * 0 stays 0 = normally lit, anything else becomes "magic" = drawn
 * full-bright, unshaded). encode() writes back exactly the 0-or-1 shape the
 * client distinguishes, so a parse/encode round trip preserves behaviour
 * even where the original byte was some other non-zero value.
 *
 * Y grows DOWNWARD in model space (ground at 0, a tree's crown at negative
 * Y), which the preview panel accounts for rather than this class.
 *
 * Mutation helpers grow the arrays by copy -- models are a few hundred
 * vertices at most, so simplicity beats cleverness. Coordinates must stay
 * within i16 and a face within 255 vertices or encode() refuses.
 */
final class Ob3Model {

   static final int NO_FILL = 32767;

   int vertexCount;
   int faceCount;
   int[] vx;
   int[] vy;
   int[] vz;
   int[][] faces; // vertex indices per face
   int[] fillFront;
   int[] fillBack;
   int[] intensity; // 0 = lit, nonzero = full-bright (boolean to the client)

   private Ob3Model(int vertexCount, int faceCount) {
      this.vertexCount = vertexCount;
      this.faceCount = faceCount;
      this.vx = new int[vertexCount];
      this.vy = new int[vertexCount];
      this.vz = new int[vertexCount];
      this.faces = new int[faceCount][];
      this.fillFront = new int[faceCount];
      this.fillBack = new int[faceCount];
      this.intensity = new int[faceCount];
   }

   static Ob3Model parse(byte[] d) {
      int o = 0;
      int nv = u16(d, o);
      o += 2;
      int nf = u16(d, o);
      o += 2;
      Ob3Model m = new Ob3Model(nv, nf);
      for (int i = 0; i < nv; i++, o += 2) {
         m.vx[i] = i16(d, o);
      }
      for (int i = 0; i < nv; i++, o += 2) {
         m.vy[i] = i16(d, o);
      }
      for (int i = 0; i < nv; i++, o += 2) {
         m.vz[i] = i16(d, o);
      }
      int[] faceNumVerts = new int[nf];
      for (int i = 0; i < nf; i++) {
         faceNumVerts[i] = d[o++] & 0xFF;
      }
      for (int i = 0; i < nf; i++, o += 2) {
         m.fillFront[i] = i16(d, o);
      }
      for (int i = 0; i < nf; i++, o += 2) {
         m.fillBack[i] = i16(d, o);
      }
      for (int i = 0; i < nf; i++) {
         m.intensity[i] = d[o++] & 0xFF;
      }
      for (int i = 0; i < nf; i++) {
         m.faces[i] = new int[faceNumVerts[i]];
         for (int j = 0; j < faceNumVerts[i]; j++) {
            if (nv < 256) {
               m.faces[i][j] = d[o++] & 0xFF;
            } else {
               m.faces[i][j] = u16(d, o);
               o += 2;
            }
         }
      }
      return m;
   }

   /**
    * The exact inverse of parse() -- byte-identical for real archive
    * entries except that any nonzero intensity flag is written as 1 (the
    * client collapses all nonzero values to the same "full-bright" anyway,
    * see the class comment).
    */
   byte[] encode() {
      if (vertexCount > 65535 || faceCount > 65535) {
         throw new IllegalStateException("too many vertices/faces for u16 counts");
      }
      int size = 4 + vertexCount * 6 + faceCount * 6;
      for (int i = 0; i < faceCount; i++) {
         if (faces[i].length > 255) {
            throw new IllegalStateException("face " + i + " has " + faces[i].length + " vertices; the u8 limit is 255");
         }
         size += faces[i].length * (vertexCount < 256 ? 1 : 2);
      }
      byte[] d = new byte[size];
      int o = 0;
      o = putU16(d, o, vertexCount);
      o = putU16(d, o, faceCount);
      for (int i = 0; i < vertexCount; i++) {
         o = putI16(d, o, vx[i], "vertex " + i + " x");
      }
      for (int i = 0; i < vertexCount; i++) {
         o = putI16(d, o, vy[i], "vertex " + i + " y");
      }
      for (int i = 0; i < vertexCount; i++) {
         o = putI16(d, o, vz[i], "vertex " + i + " z");
      }
      for (int i = 0; i < faceCount; i++) {
         d[o++] = (byte) faces[i].length;
      }
      for (int i = 0; i < faceCount; i++) {
         o = putI16(d, o, fillFront[i], "face " + i + " front fill");
      }
      for (int i = 0; i < faceCount; i++) {
         o = putI16(d, o, fillBack[i], "face " + i + " back fill");
      }
      for (int i = 0; i < faceCount; i++) {
         d[o++] = (byte) (intensity[i] == 0 ? 0 : 1);
      }
      for (int i = 0; i < faceCount; i++) {
         for (int v : faces[i]) {
            if (vertexCount < 256) {
               d[o++] = (byte) v;
            } else {
               o = putU16(d, o, v);
            }
         }
      }
      return d;
   }

   Ob3Model copy() {
      Ob3Model m = new Ob3Model(vertexCount, faceCount);
      System.arraycopy(vx, 0, m.vx, 0, vertexCount);
      System.arraycopy(vy, 0, m.vy, 0, vertexCount);
      System.arraycopy(vz, 0, m.vz, 0, vertexCount);
      System.arraycopy(fillFront, 0, m.fillFront, 0, faceCount);
      System.arraycopy(fillBack, 0, m.fillBack, 0, faceCount);
      System.arraycopy(intensity, 0, m.intensity, 0, faceCount);
      for (int i = 0; i < faceCount; i++) {
         m.faces[i] = faces[i].clone();
      }
      return m;
   }

   static Ob3Model empty() {
      return new Ob3Model(0, 0);
   }

   /** Appends a vertex and returns its index. Coordinates are clamped to i16. */
   int addVertex(int x, int y, int z) {
      vx = grow(vx, vertexCount);
      vy = grow(vy, vertexCount);
      vz = grow(vz, vertexCount);
      vx[vertexCount] = clampI16(x);
      vy[vertexCount] = clampI16(y);
      vz[vertexCount] = clampI16(z);
      return vertexCount++;
   }

   void moveVertex(int index, int x, int y, int z) {
      vx[index] = clampI16(x);
      vy[index] = clampI16(y);
      vz[index] = clampI16(z);
   }

   /** Appends a face over existing vertex indices and returns its index. */
   int addFace(int[] vertexIndices, int front, int back, int intensityFlag) {
      int[][] grownFaces = new int[faceCount + 1][];
      System.arraycopy(faces, 0, grownFaces, 0, faceCount);
      grownFaces[faceCount] = vertexIndices.clone();
      faces = grownFaces;
      fillFront = grow(fillFront, faceCount);
      fillBack = grow(fillBack, faceCount);
      intensity = grow(intensity, faceCount);
      fillFront[faceCount] = front;
      fillBack[faceCount] = back;
      intensity[faceCount] = intensityFlag;
      return faceCount++;
   }

   void removeFace(int index) {
      int[][] shrunk = new int[faceCount - 1][];
      System.arraycopy(faces, 0, shrunk, 0, index);
      System.arraycopy(faces, index + 1, shrunk, index, faceCount - 1 - index);
      faces = shrunk;
      fillFront = shrink(fillFront, faceCount, index);
      fillBack = shrink(fillBack, faceCount, index);
      intensity = shrink(intensity, faceCount, index);
      faceCount--;
   }

   /** Reverses winding, which swaps which side the client treats as front. */
   void flipFace(int index) {
      int[] f = faces[index];
      for (int i = 0, j = f.length - 1; i < j; i++, j--) {
         int t = f[i];
         f[i] = f[j];
         f[j] = t;
      }
   }

   /**
    * Drops vertices no face uses (except when the model has no faces at
    * all -- then everything is "unused" and culling would eat work in
    * progress). Returns how many were dropped. Face indices are remapped.
    */
   int dropUnusedVertices() {
      if (faceCount == 0) {
         return 0;
      }
      boolean[] used = new boolean[vertexCount];
      for (int[] f : faces) {
         for (int v : f) {
            used[v] = true;
         }
      }
      int[] remap = new int[vertexCount];
      int kept = 0;
      for (int i = 0; i < vertexCount; i++) {
         if (used[i]) {
            remap[i] = kept;
            vx[kept] = vx[i];
            vy[kept] = vy[i];
            vz[kept] = vz[i];
            kept++;
         }
      }
      int dropped = vertexCount - kept;
      vertexCount = kept;
      for (int[] f : faces) {
         for (int i = 0; i < f.length; i++) {
            f[i] = remap[f[i]];
         }
      }
      return dropped;
   }

   /** The renderable colour of a fill value; -1 for "skip this side". */
   static int fillToRgb(int fill) {
      if (fill == NO_FILL) {
         return -1;
      }
      if (fill >= 0) {
         return 0x8B7355; // texture stand-in
      }
      int packed = -1 - fill;
      int r = (packed >> 10 & 31) * 8;
      int g = (packed >> 5 & 31) * 8;
      int b = (packed & 31) * 8;
      return r << 16 | g << 8 | b;
   }

   /** The inverse: Camera.rgbToFill's exact packing of a 24-bit colour. */
   static int rgbToFill(int rgb) {
      int r = rgb >> 16 & 0xFF, g = rgb >> 8 & 0xFF, b = rgb & 0xFF;
      return -1 - (r / 8 << 10 | g / 8 << 5 | b / 8);
   }

   private static int[] grow(int[] a, int used) {
      int[] g = new int[used + 1];
      System.arraycopy(a, 0, g, 0, used);
      return g;
   }

   private static int[] shrink(int[] a, int used, int at) {
      int[] s = new int[used - 1];
      System.arraycopy(a, 0, s, 0, at);
      System.arraycopy(a, at + 1, s, at, used - 1 - at);
      return s;
   }

   private static int clampI16(int v) {
      return Math.max(-32768, Math.min(32767, v));
   }

   private static int u16(byte[] d, int o) {
      return ((d[o] & 0xFF) << 8) | (d[o + 1] & 0xFF);
   }

   private static int i16(byte[] d, int o) {
      return (short) (((d[o] & 0xFF) << 8) | (d[o + 1] & 0xFF));
   }

   private static int putU16(byte[] d, int o, int v) {
      d[o] = (byte) (v >> 8);
      d[o + 1] = (byte) v;
      return o + 2;
   }

   private static int putI16(byte[] d, int o, int v, String what) {
      if (v < -32768 || v > 32767) {
         throw new IllegalStateException(what + " = " + v + " does not fit a signed 16-bit value");
      }
      return putU16(d, o, v & 0xFFFF);
   }
}
