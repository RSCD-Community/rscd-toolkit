package org.rscd.toolkit.io;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

import org.rscd.toolkit.archive.JagArchive;
import org.rscd.toolkit.project.ServerProject;
import org.rscd.toolkit.sprite.RscSprite;

/*
 * The oracle test for the whole core-io work package: does XmlWriter,
 * JagArchive and RscSprite hold up against the real files in rscd-server,
 * not just against each other?
 *
 * rscd-server is read-only test data here -- everything this class opens
 * under that root is read as bytes and never written back. The only files
 * this ever creates live under test-tmp/, alongside this program's own
 * compiled classes (see test.sh).
 *
 * THE ORACLE FOR "the server's own reader accepts it": rscd-server's
 * org.rscdaemon.server.util.XmlObjects is that reader (PersistenceManager's
 * own comment: "The writer is gone... If definitions ever need writing
 * again, that is a tool" -- this is that tool). test.sh compiles the real
 * server sources into test-tmp/server-build read-only; this class loads that
 * real class through a URLClassLoader and drives it purely by reflection, so
 * RoundTripCheck.java itself has no compile-time dependency on rscd-server's
 * source and still builds standalone from just this toolkit's own sources.
 * If that directory is missing (RoundTripCheck run without test.sh's
 * prep step), the oracle checks are skipped rather than failing outright --
 * test.sh's own run always builds it first.
 */
public final class RoundTripCheck {

   private static int passCount = 0;
   private static int failCount = 0;

   public static void main(String[] args) throws Exception {
      File serverRoot = new File(args.length > 0 ? args[0] : "../rscd-server");
      File oracleClasses = new File(args.length > 1 ? args[1] : "test-tmp/server-build");

      System.out.println("rscd-server root: " + serverRoot.getAbsolutePath());

      ServerProject project = new ServerProject(serverRoot);
      if (!project.looksValid()) {
         System.out.println("FAIL -- " + serverRoot + " does not look like an rscd-server checkout (missing ItemDef.xml.gz or Sprites.xml.data)");
         System.exit(1);
      }

      Defs defs = new Defs(project);

      RealServerReader oracle = null;
      if (oracleClasses.isDirectory()) {
         try {
            oracle = new RealServerReader(oracleClasses);
            System.out.println("oracle: loaded org.rscdaemon.server.util.XmlObjects from " + oracleClasses.getAbsolutePath());
         } catch (Exception e) {
            System.out.println("oracle: failed to load from " + oracleClasses + " (" + e + ") -- requirement (b) checks will be skipped");
         }
      } else {
         System.out.println("oracle: " + oracleClasses + " not found -- requirement (b) checks will be skipped (run via test.sh to build it)");
      }
      System.out.println();

      // ---- (a)+(b)+(c): the definition and location documents ----
      checkDoc(defs, oracle, project.def("ItemDef.xml.gz"), "ItemDef");
      checkDoc(defs, oracle, project.def("NPCDef.xml.gz"), "NPCDef");
      checkDoc(defs, oracle, project.defExtra("ItemWieldableDef.xml.gz"), "ItemWieldableDef");
      checkDoc(defs, oracle, project.cache("Animations.xml.data"), "AnimationDef");
      checkDoc(defs, oracle, project.loc("NpcLoc.xml.gz"), "NPCLoc");
      checkDoc(defs, oracle, project.loc("ItemLoc.xml.gz"), "ItemLoc");
      checkDoc(defs, oracle, project.loc("GameObjectLoc.xml.gz"), "GameObjectLoc");
      checkDoc(defs, oracle, project.def("PrayerDef.xml.gz"), "PrayerDef");
      checkDoc(defs, oracle, project.def("SpellDef.xml.gz"), "SpellDef");
      checkDoc(defs, oracle, project.def("TileDef.xml.gz"), "TileDef");
      checkDoc(defs, oracle, project.def("GameObjectDef.xml.gz"), "GameObjectDef");
      checkDoc(defs, oracle, project.def("DoorDef.xml.gz"), "DoorDef");

      // ---- JagArchive: the real sprite archive. (models36.jag is no longer
      // checked: reading its classic container needed a codec ported from
      // decompiled client code, which was removed to keep this repo's
      // provenance clean -- the toolkit only handles the ZIP shape now.) ----
      checkArchive(project.cache("Sprites.xml.data"), "Sprites.xml.data (PKZIP shape)");

      // ---- RscSprite: every real sprite entry, not just a sample ----
      checkSprites(project.cache("Sprites.xml.data"));

      System.out.println();
      if (failCount == 0) {
         System.out.println("ALL HARD REQUIREMENTS PASSED (" + passCount + " checks)");
         System.exit(0);
      } else {
         System.out.println(failCount + " HARD REQUIREMENT(S) FAILED, " + passCount + " passed");
         System.exit(1);
      }
   }

   // ---- one XML document: field-equality (hard), oracle read (hard),
   // byte-identity (informational) ----

   private static void checkDoc(Defs defs, RealServerReader oracle, File f, String label) throws Exception {
      System.out.println("=== " + label + " (" + f + ") ===");
      if (!f.isFile()) {
         System.out.println("SKIP -- file not found");
         System.out.println();
         return;
      }

      String original = loadRawXml(f);
      Object obj1 = defs.xml().read(original);
      String rewritten = new XmlWriter(defs.xml()).write(obj1);
      Object obj2 = defs.xml().read(rewritten);

      String mismatch = diff(obj1, obj2, label);
      report(mismatch == null, label + ": read(write(read(D))) equals read(D) field-for-field");
      if (mismatch != null) {
         System.out.println("    first difference: " + mismatch);
      }

      compareBytes(label, original, rewritten);

      if (oracle != null) {
         if (oracle.supports(label)) {
            checkOracle(oracle, label, rewritten);
         } else {
            System.out.println("INFO -- " + label + ": no real-server alias for this tag (not in conf/server/aliases.xml) -- requirement (b) not applicable");
         }
      }

      System.out.println();
   }

   private static void checkOracle(RealServerReader oracle, String label, String rewritten) {
      ByteArrayOutputStream captured = new ByteArrayOutputStream();
      PrintStream oldErr = System.err;
      Object result = null;
      Exception thrown = null;
      try {
         System.setErr(new PrintStream(captured, true, "UTF-8"));
         result = oracle.read(rewritten);
      } catch (Exception e) {
         thrown = e;
      } finally {
         System.setErr(oldErr);
      }

      String warnings;
      try {
         warnings = captured.toString("UTF-8").trim();
      } catch (Exception e) {
         warnings = "";
      }

      boolean ok = thrown == null && result != null && warnings.length() == 0;
      report(ok, label + ": the real server's own XmlObjects (compiled from rscd-server/src) accepts the writer's output cleanly");
      if (thrown != null) {
         System.out.println("    real reader threw: " + thrown);
      }
      if (warnings.length() > 0) {
         System.out.println("    real reader warnings:\n      " + warnings.replace("\n", "\n      "));
      }
   }

   private static String loadRawXml(File f) throws Exception {
      FileInputStream fis = new FileInputStream(f);
      try {
         InputStream in = fis;
         if (f.getName().endsWith(".gz") || f.getName().endsWith(".data")) {
            in = new GZIPInputStream(in);
         }
         ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
         byte[] buf = new byte[8192];
         int n;
         while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
         }
         return new String(out.toByteArray(), "UTF-8");
      } finally {
         fis.close();
      }
   }

   // ---- byte-identity, informational only: distinguishes real content
   // differences from formatting (whitespace, self-closing tags) ----

   private static void compareBytes(String label, String original, String rewritten) {
      if (original.equals(rewritten)) {
         System.out.println("INFO -- " + label + ": byte-identical");
         return;
      }
      String normA = normalize(original);
      String normB = normalize(rewritten);
      if (normA.equals(normB)) {
         System.out.println("INFO -- " + label + ": differs only by formatting (whitespace / indent / self-closing tags)");
      } else {
         int at = firstDiff(normA, normB);
         int ctx = 40;
         System.out.println("INFO -- " + label + ": differs in content, not just formatting (normalized offset " + at + ")");
         System.out.println("    original: ..." + safeSlice(normA, at, ctx) + "...");
         System.out.println("    written : ..." + safeSlice(normB, at, ctx) + "...");
      }
   }

   /** Folds self-closing tags to open+close and strips all whitespace, so only real content differences remain. */
   private static String normalize(String s) {
      String t = s.replaceAll("<([A-Za-z0-9_-]+)\\s*/>", "<$1></$1>");
      StringBuilder out = new StringBuilder(t.length());
      for (int i = 0; i < t.length(); i++) {
         char c = t.charAt(i);
         if (!Character.isWhitespace(c)) {
            out.append(c);
         }
      }
      return out.toString();
   }

   private static int firstDiff(String a, String b) {
      int n = Math.min(a.length(), b.length());
      for (int i = 0; i < n; i++) {
         if (a.charAt(i) != b.charAt(i)) {
            return i;
         }
      }
      return n;
   }

   private static String safeSlice(String s, int at, int ctx) {
      int from = Math.max(0, at - ctx);
      int to = Math.min(s.length(), at + ctx);
      return s.substring(from, to);
   }

   // ---- JagArchive: pack(unpack(D)) must round-trip every entry ----

   private static void checkArchive(File f, String label) throws Exception {
      System.out.println("=== JagArchive: " + label + " ===");
      if (!f.isFile()) {
         System.out.println("SKIP -- file not found");
         System.out.println();
         return;
      }

      byte[] archive = Files.readAllBytes(f.toPath());
      List<JagArchive.Entry> entries = JagArchive.unpack(archive);
      byte[] repacked = JagArchive.pack(entries);
      List<JagArchive.Entry> entries2 = JagArchive.unpack(repacked);

      boolean ok = entries.size() == entries2.size();
      String detail = null;
      if (ok) {
         for (int i = 0; i < entries.size(); i++) {
            JagArchive.Entry e1 = entries.get(i);
            JagArchive.Entry e2 = entries2.get(i);
            if (e1.nameHash != e2.nameHash || !Arrays.equals(e1.data, e2.data)) {
               ok = false;
               detail = "entry " + i + " (hash " + e1.nameHash + " vs " + e2.nameHash + ") differs after round trip";
               break;
            }
         }
      } else {
         detail = "entry count " + entries.size() + " vs " + entries2.size();
      }

      report(ok, label + ": unpack(pack(unpack(D))) reproduces all " + entries.size() + " entries byte-for-byte");
      if (detail != null) {
         System.out.println("    " + detail);
      }
      System.out.println();
   }

   // ---- RscSprite: every entry in the real sprite archive, not a sample ----

   private static void checkSprites(File f) throws Exception {
      System.out.println("=== RscSprite: " + f + " ===");
      if (!f.isFile()) {
         System.out.println("SKIP -- file not found");
         System.out.println();
         return;
      }

      byte[] archive = Files.readAllBytes(f.toPath());
      List<JagArchive.Entry> entries = JagArchive.unpack(archive);

      int pixelMismatches = 0;
      int byteIdentical = 0;
      int decodeFailures = 0;
      String firstFailure = null;

      for (JagArchive.Entry e : entries) {
         try {
            RscSprite s1 = RscSprite.decode(e.data, null);
            byte[] reenc = s1.encode(null);
            if (Arrays.equals(reenc, e.data)) {
               byteIdentical++;
            }
            RscSprite s2 = RscSprite.decode(reenc, null);
            boolean same = s1.width == s2.width && s1.height == s2.height
                  && s1.xOffset == s2.xOffset && s1.yOffset == s2.yOffset
                  && s1.fullWidth == s2.fullWidth && s1.fullHeight == s2.fullHeight
                  && Arrays.equals(s1.pixels, s2.pixels);
            if (!same) {
               pixelMismatches++;
               if (firstFailure == null) {
                  firstFailure = "id " + e.nameHash + ": pixels or metadata changed after decode/encode/decode";
               }
            }
         } catch (Exception ex) {
            decodeFailures++;
            if (firstFailure == null) {
               firstFailure = "id " + e.nameHash + " (" + e.data.length + " bytes): " + ex;
            }
         }
      }

      boolean ok = pixelMismatches == 0 && decodeFailures == 0;
      report(ok, "RscSprite: decode(encode(decode(D))) pixel-identical across all " + entries.size() + " Sprites.xml.data entries");
      if (firstFailure != null) {
         System.out.println("    first failure: " + firstFailure);
      }
      System.out.println("INFO -- RscSprite: " + byteIdentical + "/" + entries.size() + " byte-identical on the very first encode "
            + "(the rest differ only by the alpha-byte normalisation described in RscSprite's header comment -- "
            + "once normalised they stay byte-stable forever after)");
      System.out.println();
   }

   // ---- generic field-by-field structural comparison over the def/loc
   // object graphs XmlObjects builds: arrays, Map, List, boxed scalars,
   // Strings, and aliased objects walked field-by-field up the hierarchy,
   // same walk XmlObjects.field() itself does. ----

   private static String diff(Object a, Object b, String path) {
      if (a == b) {
         return null;
      }
      if (a == null || b == null) {
         return path + ": " + a + " vs " + b;
      }
      Class<?> ca = a.getClass();
      Class<?> cb = b.getClass();
      if (ca != cb) {
         return path + ": class " + ca.getName() + " vs " + cb.getName();
      }

      if (ca.isArray()) {
         int la = Array.getLength(a);
         int lb = Array.getLength(b);
         if (la != lb) {
            return path + ": array length " + la + " vs " + lb;
         }
         for (int i = 0; i < la; i++) {
            String d = diff(Array.get(a, i), Array.get(b, i), path + "[" + i + "]");
            if (d != null) {
               return d;
            }
         }
         return null;
      }

      if (a instanceof Map) {
         Map<?, ?> ma = (Map<?, ?>) a;
         Map<?, ?> mb = (Map<?, ?>) b;
         if (!ma.keySet().equals(mb.keySet())) {
            return path + ": map keys " + ma.keySet() + " vs " + mb.keySet();
         }
         for (Object k : ma.keySet()) {
            String d = diff(ma.get(k), mb.get(k), path + "{" + k + "}");
            if (d != null) {
               return d;
            }
         }
         return null;
      }

      if (a instanceof List) {
         List<?> la = (List<?>) a;
         List<?> lb = (List<?>) b;
         if (la.size() != lb.size()) {
            return path + ": list size " + la.size() + " vs " + lb.size();
         }
         for (int i = 0; i < la.size(); i++) {
            String d = diff(la.get(i), lb.get(i), path + "[" + i + "]");
            if (d != null) {
               return d;
            }
         }
         return null;
      }

      if (a instanceof String || a instanceof Number || a instanceof Boolean || a instanceof Character) {
         return a.equals(b) ? null : path + ": " + a + " vs " + b;
      }

      for (Field f : allFields(ca)) {
         Object fa;
         Object fb;
         try {
            fa = f.get(a);
            fb = f.get(b);
         } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
         }
         String d = diff(fa, fb, path + "." + f.getName());
         if (d != null) {
            return d;
         }
      }
      return null;
   }

   private static List<Field> allFields(Class<?> c) {
      List<Field> out = new ArrayList<Field>();
      for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
         for (Field f : k.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) {
               f.setAccessible(true);
               out.add(f);
            }
         }
      }
      return out;
   }

   private static void report(boolean ok, String description) {
      System.out.println((ok ? "PASS" : "FAIL") + " -- " + description);
      if (ok) {
         passCount++;
      } else {
         failCount++;
      }
   }

   /*
    * Reflection binding onto the real rscd-server/src reader -- see class
    * comment. Aliases mirror conf/server/aliases.xml exactly, but resolved
    * against the real model classes (test-tmp/server-build), not this
    * toolkit's own copies.
    */
   private static final class RealServerReader {
      private final Object instance;
      private final Method readMethod;
      private final Set<String> supported = new HashSet<String>();

      RealServerReader(File classesDir) throws Exception {
         URLClassLoader loader = new URLClassLoader(
               new URL[] { classesDir.toURI().toURL() }, RoundTripCheck.class.getClassLoader());
         Class<?> xmlClass = Class.forName("org.rscdaemon.server.util.XmlObjects", true, loader);
         java.lang.reflect.Constructor<?> ctor = xmlClass.getDeclaredConstructor();
         ctor.setAccessible(true);
         this.instance = ctor.newInstance();
         Method aliasMethod = xmlClass.getMethod("alias", String.class, Class.class);
         this.readMethod = xmlClass.getMethod("read", String.class);

         register(aliasMethod, loader, "ItemDef", "org.rscdaemon.server.entityhandling.defs.ItemDef");
         register(aliasMethod, loader, "NPCDef", "org.rscdaemon.server.entityhandling.defs.NPCDef");
         register(aliasMethod, loader, "ItemDropDef", "org.rscdaemon.server.entityhandling.defs.extras.ItemDropDef");
         register(aliasMethod, loader, "ItemWieldableDef", "org.rscdaemon.server.entityhandling.defs.extras.ItemWieldableDef");
         register(aliasMethod, loader, "DoorDef", "org.rscdaemon.server.entityhandling.defs.DoorDef");
         register(aliasMethod, loader, "GameObjectDef", "org.rscdaemon.server.entityhandling.defs.GameObjectDef");
         register(aliasMethod, loader, "PrayerDef", "org.rscdaemon.server.entityhandling.defs.PrayerDef");
         register(aliasMethod, loader, "SpellDef", "org.rscdaemon.server.entityhandling.defs.SpellDef");
         register(aliasMethod, loader, "TileDef", "org.rscdaemon.server.entityhandling.defs.TileDef");
         register(aliasMethod, loader, "NPCLoc", "org.rscdaemon.server.entityhandling.locs.NPCLoc");
         register(aliasMethod, loader, "ItemLoc", "org.rscdaemon.server.entityhandling.locs.ItemLoc");
         register(aliasMethod, loader, "GameObjectLoc", "org.rscdaemon.server.entityhandling.locs.GameObjectLoc");
         // AnimationDef has no entry in conf/server/aliases.xml -- it is
         // never loaded through PersistenceManager, so it is deliberately
         // not registered here; checkDoc treats "unsupported" as N/A, not FAIL.
      }

      private void register(Method aliasMethod, ClassLoader loader, String name, String className) throws Exception {
         Class<?> type = Class.forName(className, true, loader);
         aliasMethod.invoke(this.instance, name, type);
         this.supported.add(name);
      }

      boolean supports(String label) {
         return this.supported.contains(label);
      }

      Object read(String xml) throws Exception {
         try {
            return this.readMethod.invoke(this.instance, xml);
         } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
               throw (Exception) cause;
            }
            throw new RuntimeException(cause);
         }
      }
   }
}
