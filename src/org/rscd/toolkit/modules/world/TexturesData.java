package org.rscd.toolkit.modules.world;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.rscd.toolkit.archive.JagArchive;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.TextureDef;
import org.rscd.toolkit.project.ServerProject;
import org.rscd.toolkit.sprite.RscSprite;

/*
 * The client's texture table: Textures.xml.data (a TextureDef-array; the
 * texture's id is its INDEX) plus the pixels, which live in the one shared
 * Sprites.xml.data at archive id SPRITE_TEXTURE_START (3220) + index. Both
 * files are client-only; the server never reads textures.
 *
 * IDS ARE INDICES. A model face's fill >= 0 is an index into this array, so
 * inserting or deleting anywhere but the END would silently repaint every
 * face whose texture sits after the edit point. This class therefore only
 * appends and only removes the last entry, and removeLast refuses while any
 * model in models36.jag still references that index.
 *
 * SIZE RULES, from mudclient.loadTextures/Camera.defineTexture: a texture
 * sprite must be square, 64x64 or 128x128 -- the dimension the renderer uses
 * is fullWidth/64 - 1, so fullWidth must equal the real width. The client
 * quantises each texture to a 256-colour palette at load; palette slot 0 is
 * reserved magenta 0xFF00FF, which renders as see-through (that's how webs
 * and railings work), so magenta in an imported PNG is meaningful, not junk.
 *
 * SAVE follows ItemsData.saveIcons' rule for the shared sprite archive:
 * re-read the on-disk file and patch only the entries this module touched,
 * so Items/Animations edits saved from their own modules are never clobbered.
 */
final class TexturesData {

   static final int SPRITE_TEXTURE_START = 3220;
   /**
    * Where the texture region ends: the client's Sprite array holds 4000
    * slots and textures grow up from 3220, so they get everything to the
    * top. New item icons do NOT live up here -- they must stay contiguous
    * in 2150..3149 (see ItemsData.ICON_REGION_END for why the client
    * forces that), so the two regions cannot collide.
    */
   static final int TEXTURE_REGION_END = 4000;

   private final ServerProject project;
   private final Defs defs;

   private List<TextureDef> textures;
   private List<JagArchive.Entry> spriteEntries;
   private Map<Integer, JagArchive.Entry> spriteEntryById;
   private final Map<Integer, byte[]> dirtySpriteBytes = new HashMap<Integer, byte[]>();
   /** Archive ids whose entries this module deleted (removeLast). */
   private final List<Integer> deletedSpriteIds = new ArrayList<Integer>();
   private boolean defsDirty;
   private String loadError;

   TexturesData(ServerProject project) {
      this.project = project;
      this.defs = new Defs(project);
      try {
         TextureDef[] arr = (TextureDef[]) defs.load(project.cache("Textures.xml.data"));
         textures = new ArrayList<TextureDef>();
         for (TextureDef t : arr) {
            textures.add(t);
         }
         byte[] archiveBytes = Files.readAllBytes(project.cache("Sprites.xml.data").toPath());
         spriteEntries = JagArchive.unpack(archiveBytes);
         spriteEntryById = new HashMap<Integer, JagArchive.Entry>();
         for (JagArchive.Entry e : spriteEntries) {
            spriteEntryById.put(Integer.valueOf(e.nameHash), e);
         }
      } catch (Exception e) {
         loadError = String.valueOf(e);
         textures = new ArrayList<TextureDef>();
      }
   }

   String loadError() {
      return loadError;
   }

   int count() {
      return textures.size();
   }

   TextureDef def(int id) {
      return textures.get(id);
   }

   /** "wall/door", "water", ... -- the searchable label. */
   String name(int id) {
      if (id < 0 || id >= textures.size()) {
         return "(no such texture)";
      }
      TextureDef t = textures.get(id);
      String a = t.animationName == null ? "" : t.animationName.trim();
      return a.isEmpty() ? t.dataName : t.dataName + "/" + a;
   }

   /** Null if the sprite entry is missing or unreadable. */
   RscSprite sprite(int id) {
      if (spriteEntryById == null) {
         return null;
      }
      JagArchive.Entry e = spriteEntryById.get(Integer.valueOf(SPRITE_TEXTURE_START + id));
      if (e == null) {
         return null;
      }
      try {
         return RscSprite.decode(e.data, null);
      } catch (RuntimeException broken) {
         return null;
      }
   }

   /** The texture as an image, magenta rendered transparent -- how the client shows it. */
   BufferedImage image(int id) {
      RscSprite s = sprite(id);
      return s == null ? null : s.toImage();
   }

   void rename(int id, String dataName, String animationName) {
      TextureDef t = textures.get(id);
      t.dataName = dataName == null ? "" : dataName.trim();
      t.animationName = animationName == null ? "" : animationName.trim();
      defsDirty = true;
   }

   /** Square, 64 or 128 -- the only sizes Camera's texture pools hold. */
   static String sizeProblem(BufferedImage img) {
      int w = img.getWidth(), h = img.getHeight();
      if (w != h || (w != 64 && w != 128)) {
         return w + "x" + h + " -- textures must be exactly 64x64 or 128x128";
      }
      return null;
   }

   void replacePixels(int id, BufferedImage img) {
      RscSprite s = RscSprite.fromImage(img);
      s.fullWidth = s.width; // drives Camera's 64-vs-128 pool choice
      s.fullHeight = s.height;
      int archiveId = SPRITE_TEXTURE_START + id;
      byte[] encoded = s.encode(null);
      JagArchive.Entry e = spriteEntryById.get(Integer.valueOf(archiveId));
      if (e == null) {
         e = new JagArchive.Entry(archiveId, encoded);
         spriteEntries.add(e);
         spriteEntryById.put(Integer.valueOf(archiveId), e);
      } else {
         e.data = encoded;
      }
      deletedSpriteIds.remove(Integer.valueOf(archiveId));
      dirtySpriteBytes.put(Integer.valueOf(archiveId), encoded);
   }

   /** The archive entry a new texture would land on, if something already sits there. */
   JagArchive.Entry entryInTheWay() {
      if (spriteEntryById == null) {
         return null;
      }
      return spriteEntryById.get(Integer.valueOf(SPRITE_TEXTURE_START + textures.size()));
   }

   /** Appends def + pixels as the new last texture; returns its id. */
   int add(String dataName, String animationName, BufferedImage img) {
      int id = textures.size();
      TextureDef t = new TextureDef();
      t.dataName = dataName == null ? "" : dataName.trim();
      t.animationName = animationName == null ? "" : animationName.trim();
      textures.add(t);
      defsDirty = true;
      replacePixels(id, img);
      return id;
   }

   /**
    * Every model in models36.jag with a face filled with texture id --
    * "name (front)" style entries; empty means safe to remove/repaint.
    */
   List<String> modelsUsing(int id, JagModels models) {
      List<String> out = new ArrayList<String>();
      if (models == null || models.archive() == null) {
         return out;
      }
      for (org.rscd.toolkit.archive.JagContainer.Entry e : models.archive().entries()) {
         Ob3Model m;
         try {
            m = Ob3Model.parse(e.data);
         } catch (RuntimeException broken) {
            continue;
         }
         int faces = 0;
         for (int f = 0; f < m.faceCount; f++) {
            if (m.fillFront[f] == id || m.fillBack[f] == id) {
               faces++;
            }
         }
         if (faces > 0) {
            out.add(e.displayName() + " (" + faces + (faces == 1 ? " face)" : " faces)"));
         }
      }
      return out;
   }

   /** Only the LAST texture is removable (ids are indices). Caller checks usage first. */
   void removeLast() {
      int id = textures.size() - 1;
      if (id < 0) {
         return;
      }
      textures.remove(id);
      defsDirty = true;
      int archiveId = SPRITE_TEXTURE_START + id;
      JagArchive.Entry e = spriteEntryById.remove(Integer.valueOf(archiveId));
      if (e != null) {
         spriteEntries.remove(e);
      }
      dirtySpriteBytes.remove(Integer.valueOf(archiveId));
      deletedSpriteIds.add(Integer.valueOf(archiveId));
   }

   boolean dirty() {
      return defsDirty || !dirtySpriteBytes.isEmpty() || !deletedSpriteIds.isEmpty();
   }

   void save() throws IOException {
      if (defsDirty) {
         defs.save(textures.toArray(new TextureDef[0]), project.cache("Textures.xml.data"));
         defsDirty = false;
      }
      if (!dirtySpriteBytes.isEmpty() || !deletedSpriteIds.isEmpty()) {
         byte[] onDisk = Files.readAllBytes(project.cache("Sprites.xml.data").toPath());
         List<JagArchive.Entry> current = JagArchive.unpack(onDisk);
         Map<Integer, byte[]> toAdd = new HashMap<Integer, byte[]>(dirtySpriteBytes);
         for (java.util.Iterator<JagArchive.Entry> it = current.iterator(); it.hasNext();) {
            JagArchive.Entry e = it.next();
            if (deletedSpriteIds.contains(Integer.valueOf(e.nameHash))) {
               it.remove();
               continue;
            }
            byte[] edited = toAdd.remove(Integer.valueOf(e.nameHash));
            if (edited != null) {
               e.data = edited;
            }
         }
         for (Map.Entry<Integer, byte[]> fresh : toAdd.entrySet()) {
            current.add(new JagArchive.Entry(fresh.getKey().intValue(), fresh.getValue()));
         }
         project.write(project.cache("Sprites.xml.data"), JagArchive.pack(current));
         dirtySpriteBytes.clear();
         deletedSpriteIds.clear();
      }
   }
}
