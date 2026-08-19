package org.rscd.toolkit.modules.defs;

import java.util.HashMap;
import java.util.Map;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.EntityDef;
import org.rscd.toolkit.project.ServerProject;

/*
 * Lazy id-to-name lookup for the extras panels' key lists: an ObjectMining
 * key is a scenery object id, a NpcPickpocket key an npc id, and so on. Each
 * kind's def document loads on first use and is shared by every panel.
 */
final class Names {

   enum Kind { ITEM, OBJECT, NPC, DOOR, SPELL, NONE }

   private final ServerProject project;
   private final Defs defs;
   private final Map<Kind, Object[]> loaded = new HashMap<Kind, Object[]>();

   Names(ServerProject project) {
      this.project = project;
      this.defs = new Defs(project);
   }

   String name(Kind kind, int id) {
      if (kind == Kind.NONE) {
         return "";
      }
      Object[] table = table(kind);
      if (table == null || id < 0 || id >= table.length || !(table[id] instanceof EntityDef)) {
         return "";
      }
      String name = ((EntityDef) table[id]).name;
      return name == null ? "" : name;
   }

   private Object[] table(Kind kind) {
      if (loaded.containsKey(kind)) {
         return loaded.get(kind);
      }
      String file;
      switch (kind) {
         case ITEM: file = "ItemDef.xml.gz"; break;
         case OBJECT: file = "GameObjectDef.xml.gz"; break;
         case NPC: file = "NPCDef.xml.gz"; break;
         case DOOR: file = "DoorDef.xml.gz"; break;
         case SPELL: file = "SpellDef.xml.gz"; break;
         default: return null;
      }
      Object[] table = null;
      try {
         table = (Object[]) defs.load(project.def(file));
      } catch (Exception nameless) {
      }
      loaded.put(kind, table);
      return table;
   }
}
