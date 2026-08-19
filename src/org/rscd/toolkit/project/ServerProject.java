package org.rscd.toolkit.project;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/*
 * The rscd-server checkout being edited. All paths flow through here so no
 * module hardcodes where anything lives, and all writes flow through here so
 * no module can forget the backup or the atomic rename.
 *
 * Backups: the first time a session writes a given file, the previous version
 * is copied to <name>.pre-toolkit next to it. One backup per file per session
 * -- repeated saves of the same file keep the state from before the session
 * touched it, which is the version the operator can actually get back to.
 */
public class ServerProject {

   private final File root;
   private final Set<String> backedUp = new HashSet<String>();

   public ServerProject(File root) {
      this.root = root;
   }

   public File root() {
      return root;
   }

   /** conf/server/defs/<name> */
   public File def(String name) {
      return new File(root, "conf/server/defs/" + name);
   }

   /** conf/server/defs/extras/<name> */
   public File defExtra(String name) {
      return new File(root, "conf/server/defs/extras/" + name);
   }

   /** conf/server/locs/<name> */
   public File loc(String name) {
      return new File(root, "conf/server/locs/" + name);
   }

   /** cache_data/<name> */
   public File cache(String name) {
      return new File(root, "cache_data/" + name);
   }

   /** True if this looks like an rscd-server checkout at all. */
   public boolean looksValid() {
      return def("ItemDef.xml.gz").isFile() && cache("Sprites.xml.data").isFile();
   }

   /**
    * Write bytes to target: back up the existing file once per session, write
    * to a sibling temp file, then rename over the target so a crash mid-write
    * never leaves a half file where a def used to be.
    */
   public void write(File target, byte[] data) throws IOException {
      if (target.isFile() && backedUp.add(target.getAbsolutePath())) {
         copy(target, new File(target.getPath() + ".pre-toolkit"));
      }
      File tmp = new File(target.getPath() + ".tmp");
      FileOutputStream out = new FileOutputStream(tmp);
      try {
         out.write(data);
      } finally {
         out.close();
      }
      if (!tmp.renameTo(target)) {
         if (target.exists() && !target.delete()) {
            throw new IOException("Could not replace " + target);
         }
         if (!tmp.renameTo(target)) {
            throw new IOException("Could not move " + tmp + " to " + target);
         }
      }
   }

   private static void copy(File from, File to) throws IOException {
      FileInputStream in = new FileInputStream(from);
      try {
         FileOutputStream out = new FileOutputStream(to);
         try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
               out.write(buf, 0, n);
            }
         } finally {
            out.close();
         }
      } finally {
         in.close();
      }
   }
}
