package org.rscd.toolkit.modules.defs;

import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JTabbedPane;
import org.rscd.toolkit.Module;
import org.rscd.toolkit.io.defs.extras.CerterDef;
import org.rscd.toolkit.io.defs.extras.ChestLootDef;
import org.rscd.toolkit.io.defs.extras.DoorAgilityDef;
import org.rscd.toolkit.io.defs.extras.DoorThievingDef;
import org.rscd.toolkit.io.defs.extras.FiremakingDef;
import org.rscd.toolkit.io.defs.extras.ItemArrowHeadDef;
import org.rscd.toolkit.io.defs.extras.ItemBowStringDef;
import org.rscd.toolkit.io.defs.extras.ItemCookingDef;
import org.rscd.toolkit.io.defs.extras.ItemCraftingDef;
import org.rscd.toolkit.io.defs.extras.ItemDartTipDef;
import org.rscd.toolkit.io.defs.extras.ItemGemDef;
import org.rscd.toolkit.io.defs.extras.ItemHerbDef;
import org.rscd.toolkit.io.defs.extras.ItemHerbSecond;
import org.rscd.toolkit.io.defs.extras.ItemLogCutDef;
import org.rscd.toolkit.io.defs.extras.ItemSmeltingDef;
import org.rscd.toolkit.io.defs.extras.ItemSmithingDef;
import org.rscd.toolkit.io.defs.extras.ItemUnIdentHerbDef;
import org.rscd.toolkit.io.defs.extras.NpcPickpocketDef;
import org.rscd.toolkit.io.defs.extras.ObjectAgilityDef;
import org.rscd.toolkit.io.defs.extras.ObjectChestDef;
import org.rscd.toolkit.io.defs.extras.ObjectFishingDef;
import org.rscd.toolkit.io.defs.extras.ObjectMiningDef;
import org.rscd.toolkit.io.defs.extras.ObjectStallDef;
import org.rscd.toolkit.io.defs.extras.ObjectWoodcuttingDef;
import org.rscd.toolkit.project.ServerProject;

/*
 * Every document in conf/server/defs/extras behind one tabbed module --
 * the skilling tables (mining, fishing, woodcutting, agility, thieving,
 * cooking, smithing...), certers, key-chest loot and the two plain int maps.
 * ItemWieldableDef is deliberately absent: the Items module already owns it.
 *
 * All of these are server-only: no cache twin, Save = edit + server restart.
 */
public class ExtrasModule implements Module {

   private JComponent root;
   private final List<MapDefsPanel> maps = new ArrayList<MapDefsPanel>();
   private final List<ArrayDefsPanel> arrays = new ArrayList<ArrayDefsPanel>();

   public String name() {
      return "Skills/Extras";
   }

   public JComponent ui(ServerProject project) {
      if (root != null) {
         return root;
      }
      Names names = new Names(project);
      JTabbedPane tabs = new JTabbedPane();
      tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);

      map(tabs, project, names, "Mining", "ObjectMining.xml.gz", Names.Kind.OBJECT,
         new ValueEditors.RecordEditor(ObjectMiningDef.class));
      map(tabs, project, names, "Woodcutting", "ObjectWoodcutting.xml.gz", Names.Kind.OBJECT,
         new ValueEditors.RecordEditor(ObjectWoodcuttingDef.class));
      map(tabs, project, names, "Fishing", "ObjectFishing.xml.gz", Names.Kind.OBJECT,
         new ValueEditors.DeepListEditor(ObjectFishingDef.class, true));
      map(tabs, project, names, "Agility objects", "ObjectAgility.xml.gz", Names.Kind.OBJECT,
         new ValueEditors.RecordEditor(ObjectAgilityDef.class));
      map(tabs, project, names, "Agility doors", "DoorAgility.xml.gz", Names.Kind.DOOR,
         new ValueEditors.RecordEditor(DoorAgilityDef.class));
      map(tabs, project, names, "Chests", "ObjectChest.xml.gz", Names.Kind.OBJECT,
         new ValueEditors.RecordEditor(ObjectChestDef.class));
      map(tabs, project, names, "Stalls", "ObjectStall.xml.gz", Names.Kind.OBJECT,
         new ValueEditors.RecordEditor(ObjectStallDef.class));
      map(tabs, project, names, "Pickpocket", "NpcPickpocket.xml.gz", Names.Kind.NPC,
         new ValueEditors.RecordEditor(NpcPickpocketDef.class));
      map(tabs, project, names, "Thieving doors", "DoorThieving.xml.gz", Names.Kind.DOOR,
         new ValueEditors.RecordEditor(DoorThievingDef.class));
      map(tabs, project, names, "Certers", "NpcCerters.xml.gz", Names.Kind.NPC,
         new ValueEditors.RecordEditor(CerterDef.class));
      map(tabs, project, names, "Cooking", "ItemCookingDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(ItemCookingDef.class));
      map(tabs, project, names, "Firemaking", "FiremakingDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(FiremakingDef.class));
      map(tabs, project, names, "Smelting", "ItemSmeltingDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(ItemSmeltingDef.class));
      map(tabs, project, names, "Herb ident", "ItemUnIdentHerbDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(ItemUnIdentHerbDef.class));
      map(tabs, project, names, "Herb potions", "ItemHerbDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(ItemHerbDef.class));
      map(tabs, project, names, "Gem cutting", "ItemGemDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(ItemGemDef.class));
      map(tabs, project, names, "Fletching logs", "ItemLogCutDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(ItemLogCutDef.class));
      map(tabs, project, names, "Arrow heads", "ItemArrowHeadDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(ItemArrowHeadDef.class));
      map(tabs, project, names, "Bow strings", "ItemBowStringDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(ItemBowStringDef.class));
      map(tabs, project, names, "Dart tips", "ItemDartTipDef.xml.gz", Names.Kind.ITEM,
         new ValueEditors.RecordEditor(ItemDartTipDef.class));
      map(tabs, project, names, "Edible heals", "ItemEdibleHeals.xml.gz", Names.Kind.ITEM,
         new ValueEditors.TextEditor(int.class));
      map(tabs, project, names, "Spell aggro lvl", "SpellAggressiveLvl.xml.gz", Names.Kind.SPELL,
         new ValueEditors.TextEditor(int.class));
      map(tabs, project, names, "Affected types", "ItemAffectedTypes.xml.gz", Names.Kind.NONE,
         new ValueEditors.IntListEditor());

      array(tabs, project, "Crafting", "ItemCraftingDef.xml.gz", ItemCraftingDef.class, "itemID", true);
      array(tabs, project, "Smithing", "ItemSmithingDef.xml.gz", ItemSmithingDef.class, "itemID", true);
      array(tabs, project, "Herb seconds", "ItemHerbSecond.xml.gz", ItemHerbSecond.class, "potionID", false);
      array(tabs, project, "Key chest loot", "KeyChestLoot.xml.gz", ChestLootDef.class, "weight", false);

      root = tabs;
      return root;
   }

   private void map(JTabbedPane tabs, ServerProject project, Names names,
         String title, String file, Names.Kind kind, ValueEditors.ValueEditor editor) {
      MapDefsPanel panel = new MapDefsPanel(project, title, file, names, kind, editor);
      maps.add(panel);
      tabs.addTab(title, panel);
   }

   private void array(JTabbedPane tabs, ServerProject project, String title,
         String file, Class<?> type, String labelField, boolean positional) {
      ArrayDefsPanel panel = new ArrayDefsPanel(project, title, file, type, labelField, positional);
      arrays.add(panel);
      tabs.addTab(title, panel);
   }

   public boolean dirty() {
      for (MapDefsPanel p : maps) {
         if (p.dirty()) {
            return true;
         }
      }
      for (ArrayDefsPanel p : arrays) {
         if (p.dirty()) {
            return true;
         }
      }
      return false;
   }
}
