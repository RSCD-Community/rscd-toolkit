package org.rscd.toolkit;

import java.awt.BorderLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import org.rscd.toolkit.project.ServerProject;

/*
 * Application shell. Modules are looked up by class name so that adding one
 * never means editing this file -- a module that is not compiled in yet is
 * simply skipped, which also lets the modules be built independently.
 */
public class Main {

   /*
    * The planned tabs, in display order. Each names a class implementing
    * Module with a public no-args constructor. Absent classes are skipped.
    */
   private static final String[] MODULE_CLASSES = {
      "org.rscd.toolkit.modules.items.ItemsModule",
      "org.rscd.toolkit.modules.animations.AnimationsModule",
      "org.rscd.toolkit.modules.npcs.NpcsModule",
      "org.rscd.toolkit.modules.sprites.SpritesModule",
      "org.rscd.toolkit.modules.world.WorldModule",
      "org.rscd.toolkit.modules.defs.DefsModule",
      "org.rscd.toolkit.modules.defs.ExtrasModule",
   };

   public static void main(String[] args) {
      final File root = new File(args.length > 0 ? args[0] : "../rscd-server");
      SwingUtilities.invokeLater(new Runnable() {
         public void run() {
            open(root);
         }
      });
   }

   private static void open(File root) {
      ServerProject project = new ServerProject(root);
      if (!project.looksValid()) {
         JOptionPane.showMessageDialog(null,
            root.getAbsolutePath() + "\n\ndoes not look like an rscd-server checkout\n"
               + "(expected conf/server/defs/ItemDef.xml.gz and cache_data/Sprites.xml.data).\n\n"
               + "Usage: ./run.sh [path-to-rscd-server]",
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }

      final java.util.List<Module> modules = new java.util.ArrayList<Module>();
      JTabbedPane tabs = new JTabbedPane();
      for (String className : MODULE_CLASSES) {
         Module m;
         try {
            m = (Module)Class.forName(className).getDeclaredConstructor().newInstance();
         } catch (ClassNotFoundException absent) {
            continue;
         } catch (Exception broken) {
            System.err.println("Module " + className + " failed to start: " + broken);
            continue;
         }
         modules.add(m);
         tabs.addTab(m.name(), m.ui(project));
      }
      if (tabs.getTabCount() == 0) {
         tabs.addTab("No modules", new JLabel(
            "No editor modules are compiled in yet. See README.md.", SwingConstants.CENTER));
      }

      final JFrame frame = new JFrame("rscd-toolkit — " + root.getAbsolutePath());
      frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
      frame.addWindowListener(new WindowAdapter() {
         public void windowClosing(WindowEvent e) {
            for (Module m : modules) {
               if (m.dirty()) {
                  int choice = JOptionPane.showConfirmDialog(frame,
                     "\"" + m.name() + "\" has unsaved edits. Quit anyway?",
                     "Unsaved edits", JOptionPane.YES_NO_OPTION);
                  if (choice != JOptionPane.YES_OPTION) {
                     return;
                  }
                  break;
               }
            }
            frame.dispose();
         }
      });
      frame.getContentPane().add(tabs, BorderLayout.CENTER);
      frame.setSize(1100, 780);
      frame.setLocationRelativeTo(null);
      frame.setVisible(true);
   }
}
