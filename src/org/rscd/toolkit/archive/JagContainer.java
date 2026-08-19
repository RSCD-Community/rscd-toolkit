package org.rscd.toolkit.archive;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/*
 * Jagex's hash-table container -- the models36.jag shape (JagArchive
 * documents the OTHER shape, the plain ZIP that Sprites.xml.data is; the two
 * coexist because they serve different files).
 *
 * On disk: a 6-byte header (u24 unpacked size, u24 packed size; unequal
 * means the whole body is a headerless bzip2 stream -- see Bzip2), then the
 * body: u16 entry count, count * 10-byte directory rows (u32 name hash, u24
 * entry size, u24 entry size-on-disk), then the entry bodies back to back in
 * directory order.
 *
 * The name hash is not reversible: for each character of the UPPER-CASED
 * name, h = h*61 + c - 32. Callers that want names back supply candidate
 * names (for models36.jag: every GameObjectDef's objectModel plus the
 * client's short hardcoded animation list) and matched entries get their
 * name; the rest keep the hash.
 *
 * WRITING never compresses: the header is written with packed == unpacked
 * (the "stored raw" case every reader accepts) and every entry with size ==
 * size-on-disk. That is deliberate -- entries in a compressed-body archive
 * are raw, and the client's model loader reads entry bytes in place with no
 * per-entry unpack step, so a per-entry-compressed archive would decode as
 * garbage. Uncompressed costs models36.jag ~600k on disk and keeps this
 * writer honest.
 */
public final class JagContainer {

   public static final class Entry {
      public final int nameHash;
      public String name; // resolved from candidates, or null
      public byte[] data;

      public Entry(int nameHash, String name, byte[] data) {
         this.nameHash = nameHash;
         this.name = name;
         this.data = data;
      }

      public String displayName() {
         return name != null ? name : ("#" + (nameHash & 0xFFFFFFFFL));
      }
   }

   private final List<Entry> entries = new ArrayList<Entry>();

   public List<Entry> entries() {
      return entries;
   }

   public static int hash(String name) {
      int h = 0;
      String s = name.toUpperCase();
      for (int i = 0; i < s.length(); i++) {
         h = h * 61 + s.charAt(i) - 32;
      }
      return h;
   }

   public Entry byName(String name) {
      int h = hash(name);
      for (Entry e : entries) {
         if (e.nameHash == h) {
            return e;
         }
      }
      return null;
   }

   /** Add or replace by name. */
   public Entry put(String name, byte[] data) {
      Entry e = byName(name);
      if (e == null) {
         e = new Entry(hash(name), name, data);
         entries.add(e);
      } else {
         e.name = name;
         e.data = data;
      }
      return e;
   }

   public static JagContainer unpack(byte[] raw) throws IOException {
      if (raw.length < 6) {
         throw new IOException("Not a JAG container: only " + raw.length + " bytes");
      }
      int unpacked = u24(raw, 0);
      int packed = u24(raw, 3);
      byte[] body;
      if (packed == unpacked) {
         body = new byte[packed];
         System.arraycopy(raw, 6, body, 0, packed);
      } else {
         body = Bzip2.decode(raw, 6);
         if (body.length != unpacked) {
            throw new IOException("JAG body decoded to " + body.length + ", header said " + unpacked);
         }
      }
      JagContainer jag = new JagContainer();
      int count = ((body[0] & 0xFF) << 8) | (body[1] & 0xFF);
      int off = 2 + count * 10;
      for (int i = 0; i < count; i++) {
         int row = 2 + i * 10;
         int nameHash = ((body[row] & 0xFF) << 24) | ((body[row + 1] & 0xFF) << 16)
            | ((body[row + 2] & 0xFF) << 8) | (body[row + 3] & 0xFF);
         int size = u24(body, row + 4);
         int sizeOnDisk = u24(body, row + 7);
         if (size != sizeOnDisk) {
            // Per-entry compression only ever appears in uncompressed-body
            // archives; the game's model archive is not one of them.
            byte[] entryRaw = new byte[sizeOnDisk];
            System.arraycopy(body, off, entryRaw, 0, sizeOnDisk);
            byte[] data = Bzip2.decode(entryRaw, 0);
            jag.entries.add(new Entry(nameHash, null, data));
         } else {
            byte[] data = new byte[size];
            System.arraycopy(body, off, data, 0, size);
            jag.entries.add(new Entry(nameHash, null, data));
         }
         off += sizeOnDisk;
      }
      return jag;
   }

   /** Give names to every entry whose hash matches a candidate. Returns how many matched. */
   public int resolveNames(Iterable<String> candidates) {
      int matched = 0;
      for (String name : candidates) {
         int h = hash(name);
         for (Entry e : entries) {
            if (e.nameHash == h && e.name == null) {
               e.name = name;
               matched++;
            }
         }
      }
      return matched;
   }

   /** Serialise, stored flat (packed == unpacked) -- see the class comment. */
   public byte[] pack() {
      ByteArrayOutputStream body = new ByteArrayOutputStream();
      body.write(entries.size() >> 8 & 0xFF);
      body.write(entries.size() & 0xFF);
      for (Entry e : entries) {
         w32(body, e.nameHash);
         w24(body, e.data.length);
         w24(body, e.data.length);
      }
      for (Entry e : entries) {
         body.write(e.data, 0, e.data.length);
      }
      byte[] b = body.toByteArray();
      ByteArrayOutputStream out = new ByteArrayOutputStream(b.length + 6);
      w24(out, b.length);
      w24(out, b.length);
      out.write(b, 0, b.length);
      return out.toByteArray();
   }

   private static int u24(byte[] d, int o) {
      return ((d[o] & 0xFF) << 16) | ((d[o + 1] & 0xFF) << 8) | (d[o + 2] & 0xFF);
   }

   private static void w24(ByteArrayOutputStream out, int v) {
      out.write(v >> 16 & 0xFF);
      out.write(v >> 8 & 0xFF);
      out.write(v & 0xFF);
   }

   private static void w32(ByteArrayOutputStream out, int v) {
      out.write(v >> 24 & 0xFF);
      out.write(v >> 16 & 0xFF);
      out.write(v >> 8 & 0xFF);
      out.write(v & 0xFF);
   }
}
