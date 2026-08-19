package org.rscd.toolkit.archive;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/*
 * The sprite archive container -- Sprites.xml.data, the blob the client
 * reads with MemoryArchive. The toolkit keeps both directions: unpack an
 * archive into named entries, edit some, pack it back.
 *
 * ONE FORMAT. Sprites.xml.data is a genuine PKZIP archive (confirmed with
 * Python's zipfile against the real file: 1701 entries, DEFLATEd, named by
 * decimal id -- NOT a contiguous "0".."1700" despite the count; ids actually
 * run 0..3275 with 65 gaps, e.g. the entity/media/item/texture id ranges
 * documented in mudclient.java's own load* methods don't touch every number
 * in between. Re-verified while building the kite-shield feature, see
 * org.rscd.toolkit.examples.KiteShieldBuild). It is read by MemoryArchive's
 * own central-directory parser, and by GameImage.loadSprite(id, pkg), which
 * looks an entry up with spriteArchive.get(String.valueOf(id)). The name IS
 * the decimal id; nothing hashes it.
 *
 * (Jagex's older 6-byte-header hash-table container -- models36.jag's shape
 * -- was briefly readable here through a codec ported from decompiled client
 * code. That port was removed to keep this repo's provenance clean: this
 * toolkit never edits models, and everything it does edit is the ZIP shape.
 * unpack() now rejects anything that is not a ZIP outright.)
 *
 * pack() writes a ZIP with entry names formed from each Entry.nameHash's
 * decimal string -- exactly what Sprites.xml.data's own entries already are,
 * and exactly what the client looks up.
 *
 * SIGNATURES ARE FROZEN -- module code compiles against this surface.
 */
public final class JagArchive {

   public static final class Entry {
      public final int nameHash;
      public byte[] data;

      public Entry(int nameHash, byte[] data) {
         this.nameHash = nameHash;
         this.data = data;
      }
   }

   private static final int ZIP_LOCAL_HEADER = 0x504B0304;

   /** Jagex's name hash, so entries can be looked up by "kiteshield1.dat" etc. */
   public static int hash(String name) {
      int h = 0;
      String upper = name.toUpperCase();
      for (int i = 0; i < upper.length(); i++) {
         h = h * 61 + upper.charAt(i) - 32;
      }
      return h;
   }

   /** Decode an archive blob into its entries, in stored order. */
   public static List<Entry> unpack(byte[] archive) throws IOException {
      if (isZip(archive)) {
         return unpackZip(archive);
      }
      throw new IOException(
            "not a ZIP archive -- the classic Jagex container (models36.jag's shape) is no longer supported, see class comment");
   }

   /** Encode entries back into an archive blob the client can read. */
   public static byte[] pack(List<Entry> entries) throws IOException {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream(1 << 16);
      ZipOutputStream zip = new ZipOutputStream(bytes);
      // Best compression, same as the v25 sprite editor's SpritePacker --
      // there is no reason to ship these any larger than they have to be.
      zip.setLevel(9);
      for (Entry e : entries) {
         zip.putNextEntry(new ZipEntry(String.valueOf(e.nameHash)));
         zip.write(e.data);
         zip.closeEntry();
      }
      zip.close();
      return bytes.toByteArray();
   }

   private static boolean isZip(byte[] archive) {
      return archive.length >= 4 && u32be(archive, 0) == ZIP_LOCAL_HEADER;
   }

   private static int u32be(byte[] a, int off) {
      return (a[off] & 0xFF) << 24 | (a[off + 1] & 0xFF) << 16 | (a[off + 2] & 0xFF) << 8 | a[off + 3] & 0xFF;
   }

   /*
    * ---- the real Sprites.xml.data shape: a plain ZIP, entries named by
    * their decimal id ----
    */
   private static List<Entry> unpackZip(byte[] archive) throws IOException {
      List<Entry> out = new ArrayList<Entry>();
      ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive));
      try {
         ZipEntry e;
         while ((e = zip.getNextEntry()) != null) {
            ByteArrayOutputStream data = new ByteArrayOutputStream(Math.max(64, (int)e.getSize()));
            byte[] buf = new byte[8192];
            int n;
            while ((n = zip.read(buf)) > 0) {
               data.write(buf, 0, n);
            }
            out.add(new Entry(nameHashOf(e.getName()), data.toByteArray()));
            zip.closeEntry();
         }
      } finally {
         zip.close();
      }
      return out;
   }

   /**
    * Sprites.xml.data's entries are already named by their decimal index, not
    * by a Jagex name to hash -- keeping that number as the identity (instead
    * of hashing the digit string) is what lets pack() hand back a ZIP entry
    * named exactly what GameImage.loadSprite(id, pkg) looks up
    * (spriteArchive.get(String.valueOf(id))). Anything not a plain integer
    * falls back to the real Jagex hash.
    */
   private static int nameHashOf(String zipEntryName) {
      try {
         return Integer.parseInt(zipEntryName);
      } catch (NumberFormatException notNumeric) {
         return hash(zipEntryName);
      }
   }

}
