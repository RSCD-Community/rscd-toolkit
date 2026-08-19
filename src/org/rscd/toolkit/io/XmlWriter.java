package org.rscd.toolkit.io;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/*
 * The other half of XmlObjects: serialise the same object shapes back to the
 * same documents. The contract is a round trip -- for any document the reader
 * accepts, read(write(read(doc))) must equal read(doc) field for field, and
 * the server's own XmlObjects must read the output identically.
 *
 * SIGNATURES ARE FROZEN -- module code compiles against this surface.
 *
 * ALIAS TABLE. XmlObjects keeps its name->class table private (rightly -- it
 * is that reader's own state, not a public API), so this class recovers the
 * reverse direction with plain reflection on the one HashMap field. That is
 * the same "ordinary reflection over this project's own classes" XmlObjects
 * itself already documents as fine; it needs no --add-opens because both
 * classes live in this project's own unnamed module.
 *
 * FIELD ORDER. The reader matches XML tags to fields by NAME, so order never
 * affects correctness -- (a) and (b) below hold for any order at all. But
 * getting close to byte-identical output (stretch goal (c)) means matching
 * the order the real documents use, and that order is NOT the declaration
 * order in this project's def classes: those were produced by decompiling
 * whatever the live server actually shipped, and the decompiler did not
 * preserve field order faithfully (DoorDef is a clean example -- its own
 * source lists doorType/unknown before modelVar1-3, but every real DoorDef.xml
 * record writes modelVar1-3 first). So the true order was read back out of
 * the real documents in conf/server and cache_data by hand, once, and is
 * hardcoded in FIELD_ORDER below. Any class without an entry there falls back
 * to "this class's own declared fields, then its superclass's" -- which is
 * exactly right for SpellDef/PrayerDef/ItemWieldableDef and a reasonable
 * default for anything not in the known 12 documents this toolkit targets.
 *
 * NULL VS EMPTY. XStream never emitted a tag for a field it never set --
 * NPCDef.drops is genuinely absent (no <drops> element at all) on 21 of 794
 * real records, the ones with no drop table, and re-reading a present-but-
 * empty <drops></drops> would hand them a zero-length array instead of the
 * null they actually have. So a null field is skipped entirely here, never
 * written as an empty container; an empty array/map/collection still writes
 * its open and close tags with nothing between, because that is a materially
 * different, and real, document shape (see ItemWieldableDef's empty
 * <requiredStats>).
 */
public final class XmlWriter {

   private static final String INDENT = "  ";

   /*
    * Per-class document field order, recovered from the real files (see the
    * class comment). Keyed by simple class name because that is what the
    * alias table itself keys on.
    */
   private static final Map<String, String[]> FIELD_ORDER = new HashMap<String, String[]>();
   static {
      FIELD_ORDER.put("ItemDef", new String[] {
         "name", "description", "command", "sprite", "basePrice", "stackable", "wieldable", "pictureMask"
      });
      FIELD_ORDER.put("NPCDef", new String[] {
         "name", "description", "command", "attack", "strength", "hits", "defense", "attackable",
         "aggressive", "respawnTime", "sprites", "hairColour", "topColour", "bottomColour", "skinColour",
         "camera1", "camera2", "walkModel", "combatModel", "combatSprite", "drops"
      });
      FIELD_ORDER.put("ItemDropDef", new String[] { "id", "amount", "weight" });
      FIELD_ORDER.put("ItemWieldableDef", new String[] {
         "sprite", "type", "wieldPos", "armourPoints", "weaponAimPoints", "weaponPowerPoints",
         "magicPoints", "prayerPoints", "rangePoints", "requiredStats", "femaleOnly"
      });
      FIELD_ORDER.put("AnimationDef", new String[] {
         "name", "charColour", "genderModel", "hasA", "hasF", "number"
      });
      FIELD_ORDER.put("DoorDef", new String[] {
         "name", "description", "command1", "command2", "modelVar1", "modelVar2", "modelVar3",
         "doorType", "unknown"
      });
      FIELD_ORDER.put("GameObjectDef", new String[] {
         "name", "description", "command1", "command2", "type", "width", "height", "groundItemVar",
         "objectModel"
      });
      FIELD_ORDER.put("PrayerDef", new String[] { "reqLevel", "drainRate", "name", "description" });
      FIELD_ORDER.put("SpellDef", new String[] {
         "reqLevel", "type", "runeCount", "requiredRunes", "exp", "name", "description"
      });
      FIELD_ORDER.put("TileDef", new String[] { "colour", "unknown", "objectType" });
      FIELD_ORDER.put("NPCLoc", new String[] { "id", "startX", "startY", "minX", "maxX", "minY", "maxY" });
      FIELD_ORDER.put("ItemLoc", new String[] { "id", "x", "y", "amount", "respawnTime" });
      FIELD_ORDER.put("GameObjectLoc", new String[] { "id", "x", "y", "direction", "type" });
   }

   private final XmlObjects aliases;
   private final Map<Class<?>, String> aliasNames = new HashMap<Class<?>, String>();
   private final Map<Class<?>, List<Field>> fieldOrders = new HashMap<Class<?>, List<Field>>();

   public XmlWriter(XmlObjects aliases) {
      this.aliases = aliases;
      loadAliasNames();
   }

   @SuppressWarnings("unchecked")
   private void loadAliasNames() {
      try {
         Field table = XmlObjects.class.getDeclaredField("aliases");
         table.setAccessible(true);
         Map<String, Class<?>> byName = (Map<String, Class<?>>)table.get(this.aliases);
         for (Map.Entry<String, Class<?>> e : byName.entrySet()) {
            // If two names ever alias the same class, the first one registered
            // wins for writing -- there is exactly one document tag to choose.
            if (!this.aliasNames.containsKey(e.getValue())) {
               this.aliasNames.put(e.getValue(), e.getKey());
            }
         }
      } catch (ReflectiveOperationException e) {
         throw new IllegalStateException("XmlWriter: cannot read XmlObjects' alias table", e);
      }
   }

   /**
    * Serialise obj to an XML document string using the alias table's names,
    * matching the layout of the documents in conf/server (two-space indent,
    * one field per line).
    */
   public String write(Object obj) {
      StringBuilder out = new StringBuilder(1 << 16);
      writeValue(out, obj, 0);
      return out.toString();
   }

   /*
    * ---- values: nodes named after their own type (array root, list/map
    * root, collection elements, map keys and values) ----
    */
   private void writeValue(StringBuilder out, Object v, int depth) {
      if (v == null) {
         // Not reachable from any of the 12 target documents (see the null-vs-
         // empty note above) but a value slot -- unlike a member slot -- has
         // no field name to skip under, so there is nothing sane to do except
         // refuse rather than emit a tag the reader would mis-parse.
         throw new IllegalArgumentException("XmlWriter: cannot write a null value element");
      }

      Class<?> cls = v.getClass();

      if (cls.isArray()) {
         String tag = arrayTag(cls.getComponentType());
         int len = Array.getLength(v);
         openTag(out, tag, depth);
         for (int i = 0; i < len; i++) {
            writeValue(out, Array.get(v, i), depth + 1);
         }
         closeTag(out, tag, depth);
         return;
      }

      if (v instanceof Map<?, ?>) {
         writeMapBody(out, "map", (Map<?, ?>)v, depth);
         return;
      }

      if (v instanceof LinkedList<?>) {
         writeCollectionBody(out, "linked-list", (Collection<?>)v, depth);
         return;
      }

      if (v instanceof Collection<?>) {
         writeCollectionBody(out, "list", (Collection<?>)v, depth);
         return;
      }

      if (v instanceof String) {
         writeLeaf(out, "string", (String)v, depth);
         return;
      }

      String scalar = scalarTag(cls);
      if (scalar != null) {
         writeLeaf(out, scalar, v.toString(), depth);
         return;
      }

      String alias = this.aliasNames.get(cls);
      if (alias == null) {
         throw new IllegalArgumentException("XmlWriter: no alias registered for " + cls.getName());
      }
      writeObjectBody(out, alias, v, depth);
   }

   private String arrayTag(Class<?> component) {
      String scalar = scalarTag(component);
      if (scalar != null) {
         return scalar + "-array";
      }
      if (component == String.class) {
         return "string-array";
      }
      String alias = this.aliasNames.get(component);
      if (alias != null) {
         return alias + "-array";
      }
      throw new IllegalArgumentException("XmlWriter: no tag for array of " + component.getName());
   }

   private void writeMapBody(StringBuilder out, String tag, Map<?, ?> map, int depth) {
      openTag(out, tag, depth);
      for (Map.Entry<?, ?> e : map.entrySet()) {
         openTag(out, "entry", depth + 1);
         writeValue(out, e.getKey(), depth + 2);
         writeValue(out, e.getValue(), depth + 2);
         closeTag(out, "entry", depth + 1);
      }
      closeTag(out, tag, depth);
   }

   private void writeCollectionBody(StringBuilder out, String tag, Collection<?> c, int depth) {
      openTag(out, tag, depth);
      for (Object o : c) {
         writeValue(out, o, depth + 1);
      }
      closeTag(out, tag, depth);
   }

   private void writeObjectBody(StringBuilder out, String tag, Object obj, int depth) {
      openTag(out, tag, depth);
      for (Field f : fieldOrder(obj.getClass())) {
         writeMember(out, f, obj, depth + 1);
      }
      closeTag(out, tag, depth);
   }

   /*
    * ---- members: nodes named after a field; the field's declared type
    * decides the container, matching XmlObjects.member() exactly ----
    */
   private void writeMember(StringBuilder out, Field field, Object owner, int depth) {
      Object value;
      try {
         value = field.get(owner);
      } catch (IllegalAccessException e) {
         throw new IllegalStateException("XmlWriter: cannot read " + field, e);
      }

      // A field XStream never set never got a tag -- see the null-vs-empty
      // note on the class. Re-reading a written-out empty container back
      // would turn this null into a real empty collection, which is not the
      // same value.
      if (value == null) {
         return;
      }

      String name = field.getName();
      Class<?> type = field.getType();

      if (type.isArray()) {
         int len = Array.getLength(value);
         openTag(out, name, depth);
         for (int i = 0; i < len; i++) {
            writeValue(out, Array.get(value, i), depth + 1);
         }
         closeTag(out, name, depth);
         return;
      }

      if (Map.class.isAssignableFrom(type)) {
         writeMapBody(out, name, (Map<?, ?>)value, depth);
         return;
      }

      if (Collection.class.isAssignableFrom(type)) {
         writeCollectionBody(out, name, (Collection<?>)value, depth);
         return;
      }

      if (type == String.class) {
         writeLeaf(out, name, (String)value, depth);
         return;
      }

      if (type.isPrimitive() || isBoxed(type)) {
         writeLeaf(out, name, value.toString(), depth);
         return;
      }

      // A nested object written under its field name rather than an alias --
      // the mirror image of XmlObjects.member()'s own fallback to object().
      writeObjectBody(out, name, value, depth);
   }

   /*
    * ---- field order ----
    */
   private List<Field> fieldOrder(Class<?> cls) {
      List<Field> cached = this.fieldOrders.get(cls);
      if (cached != null) {
         return cached;
      }

      List<Field> ordered = new ArrayList<Field>();
      String[] names = FIELD_ORDER.get(cls.getSimpleName());
      if (names != null) {
         for (String name : names) {
            Field f = findField(cls, name);
            if (f == null) {
               throw new IllegalStateException(
                  "XmlWriter: " + cls.getName() + " has no field \"" + name + "\" (FIELD_ORDER is stale)");
            }
            ordered.add(f);
         }
      } else {
         // No recovered order for this class: its own declared fields, in
         // declaration order, then its superclass's -- right for every class
         // in these documents that has no entry above (SpellDef, PrayerDef,
         // ItemWieldableDef all happen to match this already) and a sane
         // default for anything else XmlObjects can read.
         for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
               if (!Modifier.isStatic(f.getModifiers()) && !f.isSynthetic()) {
                  f.setAccessible(true);
                  ordered.add(f);
               }
            }
         }
      }

      this.fieldOrders.put(cls, ordered);
      return ordered;
   }

   private static Field findField(Class<?> cls, String name) {
      for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
         try {
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f;
         } catch (NoSuchFieldException e) {
            // keep climbing, same as XmlObjects.field()
         }
      }
      return null;
   }

   /*
    * ---- scalars, leaves, indentation ----
    */
   private static boolean isBoxed(Class<?> type) {
      return type == Integer.class || type == Boolean.class || type == Long.class
         || type == Byte.class || type == Short.class || type == Double.class
         || type == Float.class || type == Character.class;
   }

   private static String scalarTag(Class<?> cls) {
      if (cls == Integer.class || cls == int.class) {
         return "int";
      } else if (cls == Long.class || cls == long.class) {
         return "long";
      } else if (cls == Short.class || cls == short.class) {
         return "short";
      } else if (cls == Byte.class || cls == byte.class) {
         return "byte";
      } else if (cls == Boolean.class || cls == boolean.class) {
         return "boolean";
      } else if (cls == Double.class || cls == double.class) {
         return "double";
      } else if (cls == Float.class || cls == float.class) {
         return "float";
      } else if (cls == Character.class || cls == char.class) {
         return "char";
      } else {
         return null;
      }
   }

   private void writeLeaf(StringBuilder out, String tag, String text, int depth) {
      indent(out, depth).append('<').append(tag).append('>').append(escape(text)).append("</").append(tag).append(">\n");
   }

   private void openTag(StringBuilder out, String tag, int depth) {
      indent(out, depth).append('<').append(tag).append(">\n");
   }

   private void closeTag(StringBuilder out, String tag, int depth) {
      indent(out, depth).append("</").append(tag).append(">\n");
   }

   private static StringBuilder indent(StringBuilder out, int depth) {
      for (int i = 0; i < depth; i++) {
         out.append(INDENT);
      }
      return out;
   }

   /** Only the three entities XmlObjects.decode() understands need escaping back. */
   private static String escape(String s) {
      if (s == null) {
         return "";
      }
      boolean plain = true;
      for (int i = 0; i < s.length() && plain; i++) {
         char c = s.charAt(i);
         plain = c != '&' && c != '<' && c != '>';
      }
      if (plain) {
         return s;
      }

      StringBuilder b = new StringBuilder(s.length() + 16);
      for (int i = 0; i < s.length(); i++) {
         char c = s.charAt(i);
         if (c == '&') {
            b.append("&amp;");
         } else if (c == '<') {
            b.append("&lt;");
         } else if (c == '>') {
            b.append("&gt;");
         } else {
            b.append(c);
         }
      }
      return b.toString();
   }
}
