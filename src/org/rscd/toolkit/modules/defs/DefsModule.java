package org.rscd.toolkit.modules.defs;

import javax.swing.JComponent;
import javax.swing.JTabbedPane;
import org.rscd.toolkit.Module;
import org.rscd.toolkit.io.defs.PrayerDef;
import org.rscd.toolkit.io.defs.SpellDef;
import org.rscd.toolkit.io.defs.TileDef;
import org.rscd.toolkit.project.ServerProject;

/*
 * The small def documents that had reader/writer support but no UI:
 * prayers, spells, ground-overlay tiles. Each tab is a SimpleDefsPanel over
 * the server file and its cache_data twin. The twins do NOT share a basename
 * -- PrayerDef.xml.gz's twin is Prayers.xml.data, TileDef's is
 * Tiles.xml.data. The authority on the pairing is the two EntityHandler
 * static blocks (server and client): check both before renaming anything.
 */
public class DefsModule implements Module {

   private JComponent root;
   private SimpleDefsPanel prayers;
   private SimpleDefsPanel spells;
   private SimpleDefsPanel tiles;

   public String name() {
      return "Prayers/Spells/Tiles";
   }

   public JComponent ui(ServerProject project) {
      if (root != null) {
         return root;
      }
      prayers = new SimpleDefsPanel(project, PrayerDef.class, "Prayers",
         "PrayerDef.xml.gz", "Prayers.xml.data",
         new String[] { "name", "description", "reqLevel", "drainRate" });
      spells = new SimpleDefsPanel(project, SpellDef.class, "Spells",
         "SpellDef.xml.gz", "SpellDef.xml.data",
         new String[] { "name", "description", "reqLevel", "type", "runeCount", "requiredRunes", "exp" });
      tiles = new SimpleDefsPanel(project, TileDef.class, "Tiles",
         "TileDef.xml.gz", "Tiles.xml.data",
         new String[] { "colour", "unknown", "objectType" });
      JTabbedPane tabs = new JTabbedPane();
      tabs.addTab("Prayers", prayers);
      tabs.addTab("Spells", spells);
      tabs.addTab("Tiles", tiles);
      root = tabs;
      return root;
   }

   public boolean dirty() {
      return (prayers != null && prayers.dirty())
         || (spells != null && spells.dirty())
         || (tiles != null && tiles.dirty());
   }
}
