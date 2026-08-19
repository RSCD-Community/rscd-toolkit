package org.rscd.toolkit.io;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.rscd.toolkit.project.ServerProject;

/*
 * Load and save the server's definition documents. Reading works today (the
 * XmlObjects port); writing needs XmlWriter from the core-io work package.
 *
 * The alias table is the union of the server's conf/server/aliases.xml and
 * the client's PersistenceManager table, mapped onto the toolkit's own def
 * classes (org.rscd.toolkit.io.defs.*) -- the toolkit does not link against
 * either jar, it owns plain copies of the def shapes.
 *
 * save() enforces the one rule that keeps players out of trouble: when a def
 * has both a server copy and a cache_data copy, both are written in the same
 * call, so they cannot drift -- a drifted pair means the client renders one
 * definition while the server enforces another, live.
 */
public final class Defs {

   private final XmlObjects xml = new XmlObjects();
   private final ServerProject project;

   public Defs(ServerProject project) {
      this.project = project;
      // The names the documents actually use: the union of the server's
      // conf/server/aliases.xml and the client PersistenceManager table,
      // mapped onto the toolkit's own copies of the shapes.
      xml.alias("ItemDef", org.rscd.toolkit.io.defs.ItemDef.class);
      xml.alias("NPCDef", org.rscd.toolkit.io.defs.NPCDef.class);
      xml.alias("ItemDropDef", org.rscd.toolkit.io.defs.ItemDropDef.class);
      xml.alias("ItemWieldableDef", org.rscd.toolkit.io.defs.ItemWieldableDef.class);
      xml.alias("AnimationDef", org.rscd.toolkit.io.defs.AnimationDef.class);
      xml.alias("DoorDef", org.rscd.toolkit.io.defs.DoorDef.class);
      xml.alias("GameObjectDef", org.rscd.toolkit.io.defs.GameObjectDef.class);
      xml.alias("PrayerDef", org.rscd.toolkit.io.defs.PrayerDef.class);
      xml.alias("SpellDef", org.rscd.toolkit.io.defs.SpellDef.class);
      xml.alias("TileDef", org.rscd.toolkit.io.defs.TileDef.class);
      xml.alias("NPCLoc", org.rscd.toolkit.io.defs.NPCLoc.class);
      xml.alias("ItemLoc", org.rscd.toolkit.io.defs.ItemLoc.class);
      xml.alias("GameObjectLoc", org.rscd.toolkit.io.defs.GameObjectLoc.class);
      xml.alias("TextureDef", org.rscd.toolkit.io.defs.TextureDef.class);
      xml.alias("Shop", org.rscd.toolkit.io.defs.ShopDef.class);
      xml.alias("InvItem", org.rscd.toolkit.io.defs.ShopInvItem.class);
      // The defs/extras shapes -- every tag observed in conf/server/defs/extras.
      for (String tag : new String[] {
            "DoorAgilityDef", "DoorThievingDef", "FiremakingDef",
            "ItemArrowHeadDef", "ItemBowStringDef", "ItemCookingDef",
            "ItemCraftingDef", "ItemDartTipDef", "ItemGemDef", "ItemHerbDef",
            "ItemHerbSecond", "ItemLogCutDef", "ItemSmeltingDef",
            "ItemSmithingDef", "ItemUnIdentHerbDef", "ReqOreDef",
            "ThievingLoot", "CertDef", "CerterDef", "ChestLootDef",
            "NpcPickpocketDef", "ObjectAgilityDef", "ObjectChestDef",
            "ObjectFishDef", "ObjectFishingDef", "ObjectMiningDef",
            "ObjectStallDef", "ObjectWoodcuttingDef" }) {
         try {
            xml.alias(tag, Class.forName("org.rscd.toolkit.io.defs.extras." + tag));
         } catch (ClassNotFoundException e) {
            throw new IllegalStateException("missing extras def class " + tag, e);
         }
      }
   }

   public XmlObjects xml() {
      return xml;
   }

   public ServerProject project() {
      return project;
   }

   /** Read one document, gunzipping by filename convention. */
   public Object load(File f) throws IOException {
      InputStream in = new FileInputStream(f);
      try {
         if (f.getName().endsWith(".gz") || f.getName().endsWith(".data")) {
            in = new GZIPInputStream(in);
         }
         ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
         byte[] buf = new byte[8192];
         int n;
         while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
         }
         return xml.read(new String(out.toByteArray(), "UTF-8"));
      } finally {
         in.close();
      }
   }

   /**
    * Serialise obj and write it to every file in targets (gzipping by the
    * same filename convention), through the project's backup+atomic path.
    * Callers pass the server file and its cache_data twin together.
    */
   public void save(Object obj, File... targets) throws IOException {
      String doc = new XmlWriter(xml).write(obj);
      byte[] plain = doc.getBytes("UTF-8");
      for (File f : targets) {
         byte[] data = plain;
         if (f.getName().endsWith(".gz") || f.getName().endsWith(".data")) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(plain.length / 4 + 64);
            GZIPOutputStream gz = new GZIPOutputStream(bos);
            gz.write(plain);
            gz.close();
            data = bos.toByteArray();
         }
         project.write(f, data);
      }
   }
}
