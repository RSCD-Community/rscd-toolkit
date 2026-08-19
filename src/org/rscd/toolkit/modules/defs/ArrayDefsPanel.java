package org.rscd.toolkit.modules.defs;

import java.awt.BorderLayout;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.XmlWriter;
import org.rscd.toolkit.project.ServerProject;

/*
 * Editor for the four <X-array> documents in defs/extras. Two of them are
 * position-indexed (ItemCraftingDef, ItemSmithingDef: the server looks up
 * by array index), so those get the append-only/remove-newest rule; the
 * other two (ItemHerbSecond, KeyChestLoot) are scanned by content and any
 * entry can go. The `positional` flag picks the behaviour.
 *
 * Server-only documents: Save writes one file, restart required.
 */
final class ArrayDefsPanel extends JPanel {

   private final ServerProject project;
   private final Defs defs;
   private final Class<?> type;
   private final String file;
   private final String labelField;
   private final boolean positional;
   private final ValueEditors.RecordEditor editor;
   private final String what;

   private Object[] entries;
   private boolean dirty;

   private final DefaultListModel<String> listModel = new DefaultListModel<String>();
   private final JList<String> list = new JList<String>(listModel);
   private final JLabel status = new JLabel(" ");

   /**
    * @param labelField a field of the entry class whose value goes in the
    *        list label next to the index (e.g. "itemID"), or null
    */
   ArrayDefsPanel(ServerProject project, String what, String file,
         Class<?> type, String labelField, boolean positional) {
      super(new BorderLayout(4, 4));
      this.project = project;
      this.defs = new Defs(project);
      this.what = what;
      this.file = file;
      this.type = type;
      this.labelField = labelField;
      this.positional = positional;
      this.editor = new ValueEditors.RecordEditor(type);

      String loadError = null;
      try {
         entries = (Object[]) defs.load(project.defExtra(file));
      } catch (Exception e) {
         loadError = String.valueOf(e);
         entries = (Object[]) Array.newInstance(type, 0);
      }

      list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      list.addListSelectionListener(new ListSelectionListener() {
         public void valueChanged(ListSelectionEvent e) {
            if (!e.getValueIsAdjusting()) {
               int i = list.getSelectedIndex();
               editor.show(i >= 0 && i < entries.length ? entries[i] : null);
            }
         }
      });

      JPanel buttons = new JPanel();
      buttons.add(ValueEditors.smallButton("Apply", new Runnable() {
         public void run() { apply(); }
      }));
      buttons.add(ValueEditors.smallButton(positional ? "Add (append)" : "Add entry", new Runnable() {
         public void run() { add(); }
      }));
      buttons.add(ValueEditors.smallButton(positional ? "Remove newest" : "Remove entry", new Runnable() {
         public void run() { remove(); }
      }));
      buttons.add(ValueEditors.smallButton("Save", new Runnable() {
         public void run() { save(); }
      }));

      JPanel right = new JPanel(new BorderLayout(4, 4));
      right.setBorder(BorderFactory.createTitledBorder(what));
      right.add(new JScrollPane(editor.ui()), BorderLayout.CENTER);
      right.add(buttons, BorderLayout.SOUTH);

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(list), right);
      split.setDividerLocation(200);
      add(split, BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);

      refresh(0);
      if (loadError != null) {
         status.setText(what + ": " + loadError);
      }
   }

   boolean dirty() {
      return dirty;
   }

   private String label(int i) {
      String extra = "";
      if (labelField != null) {
         try {
            Field f = type.getDeclaredField(labelField);
            f.setAccessible(true);
            extra = "  " + labelField + "=" + f.get(entries[i]);
         } catch (Exception ignored) {
         }
      }
      return i + extra;
   }

   private void refresh(int select) {
      listModel.clear();
      for (int i = 0; i < entries.length; i++) {
         listModel.addElement(label(i));
      }
      if (select >= 0 && select < entries.length) {
         list.setSelectedIndex(select);
         list.ensureIndexIsVisible(select);
      } else {
         editor.show(null);
      }
      status.setText(entries.length + " entries"
         + (positional ? " (index IS the id: edit anywhere, add/remove only at the end)"
                       : " (scanned by content: add/remove freely)"));
   }

   private void apply() {
      int i = list.getSelectedIndex();
      if (i < 0 || i >= entries.length) {
         status.setText("Select an entry first");
         return;
      }
      try {
         entries[i] = editor.take();
      } catch (Exception e) {
         status.setText("Bad value: " + e.getMessage());
         return;
      }
      dirty = true;
      refresh(i);
      status.setText("Applied to entry " + label(i) + " -- Save to keep it");
   }

   private void add() {
      Object fresh;
      int i = list.getSelectedIndex();
      if (i >= 0 && i < entries.length) {
         fresh = defs.xml().read(new XmlWriter(defs.xml()).write(entries[i]));
      } else {
         try {
            fresh = type.getDeclaredConstructor().newInstance();
         } catch (Exception e) {
            status.setText("Cannot construct " + type.getSimpleName());
            return;
         }
      }
      Object[] grown = (Object[]) Array.newInstance(type, entries.length + 1);
      System.arraycopy(entries, 0, grown, 0, entries.length);
      grown[entries.length] = fresh;
      entries = grown;
      dirty = true;
      refresh(entries.length - 1);
      status.setText("Added entry " + (entries.length - 1) + " as a copy -- edit and Apply");
   }

   private void remove() {
      if (entries.length == 0) {
         return;
      }
      int i = positional ? entries.length - 1 : list.getSelectedIndex();
      if (i < 0) {
         status.setText("Select an entry first");
         return;
      }
      if (JOptionPane.showConfirmDialog(this,
            "Remove entry " + label(i) + "?"
               + (positional ? "\n(Only the newest can go -- indexes are ids.)" : ""),
            "Remove entry", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
         return;
      }
      Object[] shrunk = (Object[]) Array.newInstance(type, entries.length - 1);
      System.arraycopy(entries, 0, shrunk, 0, i);
      System.arraycopy(entries, i + 1, shrunk, i, entries.length - i - 1);
      entries = shrunk;
      dirty = true;
      refresh(Math.min(i, entries.length - 1));
   }

   private void save() {
      try {
         defs.save(entries, project.defExtra(file));
         dirty = false;
         status.setText("Saved " + file + " (server-only: restart the server; "
            + "comments in the original file are not kept)");
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Save failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }
}
