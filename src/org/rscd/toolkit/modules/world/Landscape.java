package org.rscd.toolkit.modules.world;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/*
 * The world's tile grid, read from the same zip-of-sectors archive the
 * server boots from and the client streams from in memory. Despite both
 * filenames ending .rscd / .xml.data, this is not XML at all -- it is a
 * plain zip archive. Confirmed from three independent readers rather than
 * guessed from the extension:
 *
 *  - the WRITER: the internal build_landscape.py tooling that produced the
 *    shipped archive opened it with zipfile.ZipFile and packed each sector
 *    as 2304 tiles * 10 bytes;
 *  - the SERVER reader: rscd-server/src/org/rscdaemon/server/io/WorldLoader.java
 *    opens "data/Landscape.rscd" with java.util.zip.ZipFile and unpacks each
 *    entry through model/Sector.java + model/Tile.java;
 *  - the CLIENT reader: rscd-community-client's EngineHandle.java pulls
 *    "Landscape.xml.data" out of Assets (util/Assets.java) into a
 *    util/MemoryArchive.java (a hand-rolled in-memory zip central-directory
 *    reader, chosen over java.util.zip.ZipFile only because the archive is
 *    an embedded resource rather than a file on disk) and unpacks each
 *    entry through client/model/Sector.java + client/model/Tile.java --
 *    byte-for-byte the same field layout as the server's.
 *
 * Entries are named "h{plane}x{sectionX}y{sectionY}", each exactly
 * TILES_PER_SECTOR * 10 bytes, in Tile.pack()'s field order:
 *
 *   groundElevation, groundTexture, groundOverlay, roofTexture,
 *   horizontalWall, verticalWall (one byte each), diagonalWalls (a 4-byte
 *   int, ByteBuffer's default big-endian order -- confirmed against
 *   build_landscape.py's manual pack(), which writes the same 4 bytes
 *   MSB-first by hand).
 *
 * A tile's index within a sector is x*48+y (Sector.setTile(x,y) ==
 * x*48+y), NOT y*48+x.
 *
 * Which section a world tile lives in is not a free choice; it falls out of
 * WorldLoader.loadWorld's own loop (lvl 0..3, sx/sy stepping by 48 from 0):
 *
 *   x = (sx + 2304) / 48                          -- sectionX
 *   y = (sy + lvl*944 + (1776 - lvl*944)) / 48     -- sectionY; the two
 *                                                     lvl*944 terms cancel,
 *                                                     so sectionY depends
 *                                                     only on the in-plane
 *                                                     row, never on lvl
 *
 * which simplifies to sectionX = worldX/48 + 48 and sectionY = localY/48 +
 * 37. Confirmed against the real archive: every one of its 1764 entries has
 * plane in 0..3, sectionX in 48..68, sectionY in 37..57 (21 * 21 * 4 ==
 * 1764, exactly what loadWorld asks loadSection for).
 *
 * The plane itself: World.MAX_HEIGHT == 3776 == 4 * 944, and
 * Formulae.getHeight(y) is literally "return y / 944" -- so a flat world
 * coordinate's plane is y/944 and its in-plane ("local") row is y%944.
 * NPCLoc's startY/minY/maxY are flat coordinates in this same address
 * space, which is what lets a spawn be placed on the right plane here.
 *
 * North is at LOW y, not high y: Point.wildernessLevel() computes
 * "2203 - (y + ...)" and wilderness level rises as that goes UP, i.e. as y
 * goes DOWN -- the wilderness sits at the north edge of the map, at low y.
 * So a tile grid with worldY increasing downward (row 0 at the top) already
 * puts north at the top with no coordinate flip needed.
 */
public final class Landscape {

   /** World.MAX_HEIGHT == 3776 == PLANES * PLANE_HEIGHT. */
   public static final int PLANES = 4;

   /** Formulae.getHeight(y) == y / PLANE_HEIGHT; the in-plane row is y % PLANE_HEIGHT. */
   public static final int PLANE_HEIGHT = 944;

   /** World.MAX_WIDTH; the same for every plane. */
   public static final int WIDTH = 944;

   public static final int SECTOR_SIZE = 48;
   public static final int TILES_PER_SECTOR = SECTOR_SIZE * SECTOR_SIZE;

   /** sectionX == worldX / SECTOR_SIZE + SECTOR_X_BASE -- see class comment. */
   private static final int SECTOR_X_BASE = 48;

   /** sectionY == localY / SECTOR_SIZE + SECTOR_Y_BASE -- independent of plane. */
   private static final int SECTOR_Y_BASE = 37;

   private final Map<String, Sector> sectors;

   private Landscape(Map<String, Sector> sectors) {
      this.sectors = sectors;
   }

   /** Read every sector out of a Landscape archive (either copy -- see class comment, both are meant to agree). */
   public static Landscape load(File archiveFile) throws IOException {
      Map<String, Sector> map = new HashMap<String, Sector>();
      ZipFile zip = new ZipFile(archiveFile);
      try {
         Enumeration<? extends ZipEntry> entries = zip.entries();
         while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            byte[] data = readAll(zip.getInputStream(entry));
            if (data.length >= TILES_PER_SECTOR * 10) {
               map.put(entry.getName(), Sector.unpack(data));
            }
         }
      } finally {
         zip.close();
      }
      return new Landscape(map);
   }

   private static byte[] readAll(InputStream in) throws IOException {
      try {
         ByteArrayOutputStream out = new ByteArrayOutputStream(TILES_PER_SECTOR * 10);
         byte[] buf = new byte[8192];
         int n;
         while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
         }
         return out.toByteArray();
      } finally {
         in.close();
      }
   }

   public int sectorCount() {
      return sectors.size();
   }

   /**
    * Overwrite one tile's fields. Returns false when the coordinate has no
    * sector at all (nothing to write into -- the archive only holds the 1764
    * sections loadWorld asks for, and a tile outside them cannot be created
    * here without inventing a whole new section, which no reader would ask
    * for anyway).
    */
   public boolean setTile(int plane, int worldX, int localY, int groundElevation, int groundTexture,
         int groundOverlay, int roofTexture, int horizontalWall, int verticalWall, int diagonalWalls) {
      if (!inRange(plane, worldX, localY)) {
         return false;
      }
      Sector s = sectorFor(plane, worldX, localY);
      if (s == null) {
         return false;
      }
      int i = worldX % SECTOR_SIZE * SECTOR_SIZE + localY % SECTOR_SIZE;
      s.groundElevation[i] = (byte) groundElevation;
      s.groundTexture[i] = (byte) groundTexture;
      s.groundOverlay[i] = (byte) groundOverlay;
      s.roofTexture[i] = (byte) roofTexture;
      s.horizontalWall[i] = (byte) horizontalWall;
      s.verticalWall[i] = (byte) verticalWall;
      s.diagonalWalls[i] = diagonalWalls;
      return true;
   }

   /**
    * Every sector packed back into the same zip-of-sectors shape load()
    * reads. The caller writes the SAME bytes to both homes -- the server's
    * conf/server/data/Landscape.rscd and the client's
    * cache_data/Landscape.xml.data -- through ServerProject.write so both
    * get the backup+atomic path; letting them drift is a documented
    * player-visible bug class (walls that block without rendering; see the
    * class comment).
    *
    * Entries are written in sorted-name order. The zip central directory is
    * what both readers walk, so order is not load-bearing, but deterministic
    * output diffs cleanly.
    */
   public byte[] packArchive() throws IOException {
      String[] names = sectors.keySet().toArray(new String[0]);
      java.util.Arrays.sort(names);
      ByteArrayOutputStream bos = new ByteArrayOutputStream(1 << 22);
      java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bos);
      /*
       * Say DEFLATED out loud, at the best level, and never leave it to the
       * stream's defaults. The client downloads this archive and then holds
       * every byte of it for the life of the process (client util/Assets), so
       * its stored size is permanently resident in every player's and every
       * bot's heap. A copy once shipped with all 1,764 entries STORED: 40.8MB
       * where 891KB would do, on every launch, and nothing failed -- a stored
       * zip is a valid zip -- so it went unnoticed for a long time. The
       * sector data is tile records that deflate ~46x; there is no reason to
       * ever write one uncompressed.
       */
      zip.setMethod(java.util.zip.ZipOutputStream.DEFLATED);
      zip.setLevel(9);
      for (String name : names) {
         zip.putNextEntry(new ZipEntry(name));
         zip.write(sectors.get(name).pack());
         zip.closeEntry();
      }
      zip.close();
      return bos.toByteArray();
   }

   /** True if plane/worldX/localY name a real tile slot (may still resolve to a blank tile). */
   public boolean inRange(int plane, int worldX, int localY) {
      return plane >= 0 && plane < PLANES && worldX >= 0 && worldX < WIDTH && localY >= 0 && localY < PLANE_HEIGHT;
   }

   private Sector sectorFor(int plane, int worldX, int localY) {
      int sectionX = worldX / SECTOR_SIZE + SECTOR_X_BASE;
      int sectionY = localY / SECTOR_SIZE + SECTOR_Y_BASE;
      return sectors.get("h" + plane + "x" + sectionX + "y" + sectionY);
   }

   /**
    * The raw fields of one tile, or null if there is no sector data at this
    * location at all (outside inRange(), or -- defensively -- a corrupt or
    * partial archive; every entry loadWorld asks for exists in a well-formed
    * one, per the class comment). Callers paint a null the same as a blank
    * tile: void, black.
    */
   public TileInfo tileAt(int plane, int worldX, int localY) {
      if (!inRange(plane, worldX, localY)) {
         return null;
      }
      Sector s = sectorFor(plane, worldX, localY);
      if (s == null) {
         return null;
      }
      int tx = worldX % SECTOR_SIZE;
      int ty = localY % SECTOR_SIZE;
      int i = tx * SECTOR_SIZE + ty; // Sector.setTile(x,y) -> x*48+y
      return new TileInfo(plane, worldX, localY,
         s.groundElevation[i] & 0xFF, s.groundTexture[i] & 0xFF, s.groundOverlay[i] & 0xFF,
         s.roofTexture[i] & 0xFF, s.horizontalWall[i] & 0xFF, s.verticalWall[i] & 0xFF, s.diagonalWalls[i]);
   }

   /**
    * One sector: 2304 tiles, kept as structure-of-arrays rather than 2304
    * Tile objects -- the whole landscape is 1764 sectors, and a Tile-per-tile
    * model would be ~4M small objects for a viewer that only ever reads
    * whole columns of one field at a time. This also leaves an obvious seat
    * for per-tile mutation later (flip one byte in one array) without
    * changing the shape of anything that reads it.
    */
   static final class Sector {
      final byte[] groundElevation = new byte[TILES_PER_SECTOR];
      final byte[] groundTexture = new byte[TILES_PER_SECTOR];
      final byte[] groundOverlay = new byte[TILES_PER_SECTOR];
      final byte[] roofTexture = new byte[TILES_PER_SECTOR];
      final byte[] horizontalWall = new byte[TILES_PER_SECTOR];
      final byte[] verticalWall = new byte[TILES_PER_SECTOR];
      final int[] diagonalWalls = new int[TILES_PER_SECTOR];

      /** The exact inverse of unpack() -- same field order, same big-endian int. */
      byte[] pack() {
         byte[] data = new byte[TILES_PER_SECTOR * 10];
         int o = 0;
         for (int i = 0; i < TILES_PER_SECTOR; i++) {
            data[o++] = groundElevation[i];
            data[o++] = groundTexture[i];
            data[o++] = groundOverlay[i];
            data[o++] = roofTexture[i];
            data[o++] = horizontalWall[i];
            data[o++] = verticalWall[i];
            data[o++] = (byte) (diagonalWalls[i] >> 24);
            data[o++] = (byte) (diagonalWalls[i] >> 16);
            data[o++] = (byte) (diagonalWalls[i] >> 8);
            data[o++] = (byte) diagonalWalls[i];
         }
         return data;
      }

      /** Tile.unpack's exact field order, replicated 2304 times in a row (not planar). */
      static Sector unpack(byte[] data) {
         Sector s = new Sector();
         int o = 0;
         for (int i = 0; i < TILES_PER_SECTOR; i++) {
            s.groundElevation[i] = data[o++];
            s.groundTexture[i] = data[o++];
            s.groundOverlay[i] = data[o++];
            s.roofTexture[i] = data[o++];
            s.horizontalWall[i] = data[o++];
            s.verticalWall[i] = data[o++];
            s.diagonalWalls[i] = ((data[o] & 0xFF) << 24) | ((data[o + 1] & 0xFF) << 16)
               | ((data[o + 2] & 0xFF) << 8) | (data[o + 3] & 0xFF);
            o += 4;
         }
         return s;
      }
   }

   /** One tile's raw fields, snapshotted for rendering and the inspector panel. All unsigned 0-255 except diagonalWalls. */
   public static final class TileInfo {
      public final int plane;
      public final int worldX;
      public final int localY;
      public final int groundElevation;
      public final int groundTexture;
      public final int groundOverlay;
      public final int roofTexture;
      public final int horizontalWall;
      public final int verticalWall;
      public final int diagonalWalls;

      TileInfo(int plane, int worldX, int localY, int groundElevation, int groundTexture, int groundOverlay,
            int roofTexture, int horizontalWall, int verticalWall, int diagonalWalls) {
         this.plane = plane;
         this.worldX = worldX;
         this.localY = localY;
         this.groundElevation = groundElevation;
         this.groundTexture = groundTexture;
         this.groundOverlay = groundOverlay;
         this.roofTexture = roofTexture;
         this.horizontalWall = horizontalWall;
         this.verticalWall = verticalWall;
         this.diagonalWalls = diagonalWalls;
      }

      /**
       * Every field zero is how a never-populated tile looks on disk --
       * Thordur's Black Hole is documented (Point.java's inBlackHole comment)
       * as "byte-for-byte blank in Landscape.rscd", not as a tile with some
       * specific texture id. So the void test is "all seven fields are zero",
       * not "groundTexture == 0" alone -- the latter is an ordinary value the
       * .hei delta accumulator can land on anywhere in real terrain.
       */
      public boolean isBlank() {
         return groundElevation == 0 && groundTexture == 0 && groundOverlay == 0 && roofTexture == 0
            && horizontalWall == 0 && verticalWall == 0 && diagonalWalls == 0;
      }
   }
}
