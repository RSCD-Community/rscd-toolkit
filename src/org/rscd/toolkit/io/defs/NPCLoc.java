package org.rscd.toolkit.io.defs;

/*
 * One <NPCLoc> from NpcLoc.xml: an NPC spawn point plus the rectangle it is
 * allowed to wander in. The no-prefix accessors (startX() etc.) are the
 * surface the server established and the NPCs module compiles against.
 */
public class NPCLoc {

   public int id;
   public int startX;
   public int minX;
   public int maxX;
   public int startY;
   public int minY;
   public int maxY;

   /*
    * For the definition reader (io/XmlObjects), which fills the fields
    * afterwards. XStream never called a constructor at all -- it allocated
    * through sun.reflect.ReflectionFactory, which is exactly the JDK internal
    * this project is getting off -- so a constructor that does nothing
    * reproduces the old behaviour precisely: every field starts at its default
    * and the document sets it.
    */
   public NPCLoc() {
   }

   public NPCLoc(int id, int startX, int startY, int minX, int maxX, int minY, int maxY) {
      this.id = id;
      this.startX = startX;
      this.startY = startY;
      this.minX = minX;
      this.maxX = maxX;
      this.minY = minY;
      this.maxY = maxY;
   }

   public int getId() {
      return id;
   }

   public int startX() {
      return startX;
   }

   public int minX() {
      return minX;
   }

   public int maxX() {
      return maxX;
   }

   public int startY() {
      return startY;
   }

   public int minY() {
      return minY;
   }

   public int maxY() {
      return maxY;
   }
}
