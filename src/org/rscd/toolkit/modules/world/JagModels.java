package org.rscd.toolkit.modules.world;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.rscd.toolkit.archive.JagContainer;
import org.rscd.toolkit.io.defs.GameObjectDef;
import org.rscd.toolkit.project.ServerProject;

/*
 * The model archive (cache_data/models36.jag) with its entries named.
 *
 * The archive itself stores only name hashes; the names come from the two
 * places the client gets them (mudclient.loadModels): every GameObjectDef's
 * objectModel field, and the client's short hardcoded list of animation-frame
 * models (torches, fires, spell effects). Entries neither source names keep
 * their hash and still preview fine.
 *
 * models36.jag is CLIENT-ONLY -- the server never opens it -- so edits here
 * need a cache deploy and nothing else. It is also the one archive the
 * toolkit writes back stored-flat rather than compressed; see JagContainer.
 */
final class JagModels {

   /** mudclient.loadModels' hardcoded extras, verbatim. */
   private static final String[] CLIENT_EXTRAS = {
      "torcha2", "torcha3", "torcha4", "skulltorcha2", "skulltorcha3", "skulltorcha4",
      "firea2", "firea3", "fireplacea2", "fireplacea3", "firespell2", "firespell3",
      "lightning2", "lightning3", "clawspell2", "clawspell3", "clawspell4", "clawspell5",
      "spellcharge2", "spellcharge3"
   };

   private final ServerProject project;
   private JagContainer archive;
   private String loadError;

   JagModels(ServerProject project) {
      this.project = project;
   }

   /** Null when the archive could not be read; loadError() says why. */
   synchronized JagContainer archive() {
      if (archive == null && loadError == null) {
         try {
            archive = JagContainer.unpack(Files.readAllBytes(project.cache("models36.jag").toPath()));
         } catch (IOException e) {
            loadError = e.toString();
         }
      }
      return archive;
   }

   String loadError() {
      return loadError;
   }

   /** Name every entry the defs (plus the client's own list) can name. */
   synchronized void resolveNames(GameObjectDef[] defs) {
      JagContainer jag = archive();
      if (jag == null) {
         return;
      }
      List<String> candidates = new ArrayList<String>();
      for (GameObjectDef d : defs) {
         if (d.objectModel != null && !d.objectModel.isEmpty()) {
            candidates.add(d.objectModel + ".ob3");
         }
      }
      for (String extra : CLIENT_EXTRAS) {
         candidates.add(extra + ".ob3");
      }
      jag.resolveNames(candidates);
   }

   /** The bare (no .ob3) names of every resolved entry, sorted, for combos. */
   synchronized String[] modelNames() {
      JagContainer jag = archive();
      TreeSet<String> names = new TreeSet<String>();
      if (jag != null) {
         for (JagContainer.Entry e : jag.entries()) {
            if (e.name != null && e.name.endsWith(".ob3")) {
               names.add(e.name.substring(0, e.name.length() - 4));
            }
         }
      }
      return names.toArray(new String[0]);
   }

   /** Parse one model by bare name; null when absent or the archive failed to load. */
   synchronized Ob3Model model(String bareName) {
      JagContainer jag = archive();
      if (jag == null || bareName == null || bareName.isEmpty()) {
         return null;
      }
      JagContainer.Entry e = jag.byName(bareName + ".ob3");
      if (e == null) {
         return null;
      }
      try {
         return Ob3Model.parse(e.data);
      } catch (RuntimeException broken) {
         return null; // a malformed entry previews as nothing rather than throwing
      }
   }

   /** Write the archive back (stored flat) through the backup+atomic path. */
   synchronized void save() throws IOException {
      JagContainer jag = archive();
      if (jag == null) {
         throw new IOException("models36.jag was never loaded: " + loadError);
      }
      project.write(project.cache("models36.jag"), jag.pack());
   }
}
