package org.rscd.toolkit.io.defs;

/*
 * Base of every named definition document: the <name> and <description> tags
 * all of them open with. Field names ARE the XML tag names -- XmlObjects and
 * XmlWriter both bind fields by reflection, so renaming one silently changes
 * the documents this toolkit reads and writes.
 */
public abstract class EntityDef {

   public String name;
   public String description;

   public String getName() {
      return name;
   }

   public String getDescription() {
      return description;
   }
}
