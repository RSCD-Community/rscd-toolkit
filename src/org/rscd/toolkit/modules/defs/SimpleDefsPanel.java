package org.rscd.toolkit.modules.defs;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.project.ServerProject;

/*
 * One editor for the small id-indexed def documents (prayers, spells,
 * tiles): a reflection form over the def class's public fields, driven by
 * an explicit field list so the display order is the document order. The
 * same append-only/remove-newest rule as the other def panels applies --
 * array position IS the id on both server and client, so the middle of the
 * list can be edited but never shifted.
 *
 * Handles int and String fields directly, and HashMap<Integer,Integer>
 * (SpellDef.requiredRunes) as "id:count, id:count" text. Save writes the
 * server file and its cache_data twin in one call, per Defs.save's rule.
 */
public final class SimpleDefsPanel extends JPanel {

   private final ServerProject project;
   private final Defs defs;
   private final Class<?> type;
   private final String serverFile;
   private final String cacheFile;
   private final String[] fields;
   private final String what;

   private Object[] entries;
   private boolean dirty;
   private String loadError;

   private final DefaultListModel<String> listModel = new DefaultListModel<String>();
   private final JList<String> list = new JList<String>(listModel);
   private final List<JTextField> inputs = new ArrayList<JTextField>();
   private final JLabel status = new JLabel(" ");

   /**
    * @param fields the def class's public field names, in document order --
    *        also what the form shows, top to bottom
    */
   public SimpleDefsPanel(ServerProject project, Class<?> type, String what,
         String serverFile, String cacheFile, String[] fields) {
      super(new BorderLayout(4, 4));
      this.project = project;
      this.defs = new Defs(project);
      this.type = type;
      this.what = what;
      this.serverFile = serverFile;
      this.cacheFile = cacheFile;
      this.fields = fields;

      try {
         entries = (Object[]) defs.load(project.def(serverFile));
      } catch (Exception e) {
         loadError = String.valueOf(e);
         entries = (Object[]) Array.newInstance(type, 0);
      }

      list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      list.addListSelectionListener(new ListSelectionListener() {
         public void valueChanged(ListSelectionEvent e) {
            if (!e.getValueIsAdjusting()) {
               showSelected();
            }
         }
      });

      JPanel form = new JPanel(new GridBagLayout());
      GridBagConstraints c = new GridBagConstraints();
      c.insets = new Insets(2, 4, 2, 4);
      c.anchor = GridBagConstraints.WEST;
      for (int i = 0; i < fields.length; i++) {
         c.gridx = 0;
         c.gridy = i;
         c.weightx = 0;
         c.fill = GridBagConstraints.NONE;
         form.add(new JLabel(fields[i] + ":"), c);
         JTextField input = new JTextField(20);
         inputs.add(input);
         c.gridx = 1;
         c.weightx = 1;
         c.fill = GridBagConstraints.HORIZONTAL;
         form.add(input, c);
      }
      c.gridx = 0;
      c.gridy = fields.length;
      c.gridwidth = 2;
      c.weighty = 1;
      form.add(new JLabel(" "), c);

      JPanel buttons = new JPanel();
      buttons.add(btn("Apply", new Runnable() {
         public void run() { apply(); }
      }));
      buttons.add(btn("Add (append)", new Runnable() {
         public void run() { append(); }
      }));
      buttons.add(btn("Remove newest", new Runnable() {
         public void run() { removeNewest(); }
      }));
      buttons.add(btn("Save", new Runnable() {
         public void run() { save(); }
      }));

      JPanel right = new JPanel(new BorderLayout(4, 4));
      right.setBorder(BorderFactory.createTitledBorder(what));
      right.add(new JScrollPane(form), BorderLayout.CENTER);
      right.add(buttons, BorderLayout.SOUTH);

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(list), right);
      split.setDividerLocation(240);
      add(split, BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);

      refreshList(0);
      if (loadError != null) {
         status.setText(what + ": " + loadError);
      }
   }

   public boolean dirty() {
      return dirty;
   }

   private JButton btn(String label, final Runnable action) {
      JButton b = new JButton(label);
      b.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { action.run(); }
      });
      return b;
   }

   private String labelFor(int id) {
      Object def = entries[id];
      String name = null;
      try {
         Field f = fieldOf("name");
         if (f != null) {
            name = (String) f.get(def);
         }
      } catch (Exception ignored) {
      }
      return id + (name == null || name.isEmpty() ? "" : "  " + name);
   }

   private Field fieldOf(String name) {
      for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
         try {
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f;
         } catch (NoSuchFieldException keepClimbing) {
         }
      }
      return null;
   }

   private void refreshList(int select) {
      listModel.clear();
      for (int i = 0; i < entries.length; i++) {
         listModel.addElement(labelFor(i));
      }
      if (select >= 0 && select < entries.length) {
         list.setSelectedIndex(select);
         list.ensureIndexIsVisible(select);
      }
      status.setText(entries.length + " " + what.toLowerCase()
         + " (id = position: edit anywhere, add/remove only at the end)");
   }

   private void showSelected() {
      int id = list.getSelectedIndex();
      if (id < 0 || id >= entries.length) {
         return;
      }
      for (int i = 0; i < fields.length; i++) {
         try {
            Field f = fieldOf(fields[i]);
            inputs.get(i).setText(toText(f.get(entries[id])));
         } catch (Exception e) {
            inputs.get(i).setText("");
         }
      }
   }

   @SuppressWarnings("unchecked")
   private static String toText(Object v) {
      if (v == null) {
         return "";
      }
      if (v instanceof HashMap<?, ?>) {
         StringBuilder sb = new StringBuilder();
         for (java.util.Map.Entry<Integer, Integer> e
               : new java.util.TreeMap<Integer, Integer>((HashMap<Integer, Integer>) v).entrySet()) {
            if (sb.length() > 0) {
               sb.append(", ");
            }
            sb.append(e.getKey()).append(':').append(e.getValue());
         }
         return sb.toString();
      }
      return String.valueOf(v);
   }

   private void apply() {
      int id = list.getSelectedIndex();
      if (id < 0 || id >= entries.length) {
         status.setText("Select an entry first");
         return;
      }
      try {
         for (int i = 0; i < fields.length; i++) {
            Field f = fieldOf(fields[i]);
            setFromText(entries[id], f, inputs.get(i).getText());
         }
      } catch (Exception e) {
         status.setText("Bad value: " + e.getMessage());
         return;
      }
      dirty = true;
      refreshList(id);
      status.setText("Applied to " + labelFor(id) + " -- Save to keep it");
   }

   private static void setFromText(Object def, Field f, String text) throws Exception {
      Class<?> t = f.getType();
      text = text.trim();
      if (t == int.class) {
         f.setInt(def, Integer.parseInt(text));
      } else if (t == boolean.class) {
         f.setBoolean(def, Boolean.parseBoolean(text));
      } else if (t == String.class) {
         f.set(def, text);
      } else if (HashMap.class.isAssignableFrom(t)) {
         HashMap<Integer, Integer> map = new HashMap<Integer, Integer>();
         if (!text.isEmpty()) {
            for (String pair : text.split(",")) {
               String[] kv = pair.trim().split(":");
               if (kv.length != 2) {
                  throw new IllegalArgumentException("'" + pair.trim() + "' is not id:count");
               }
               map.put(Integer.valueOf(kv[0].trim()), Integer.valueOf(kv[1].trim()));
            }
         }
         f.set(def, map);
      } else {
         throw new IllegalArgumentException(f.getName() + " has unsupported type " + t.getSimpleName());
      }
   }

   private void append() {
      try {
         Object fresh = type.getDeclaredConstructor().newInstance();
         // Start from the last entry's values -- like the other def panels'
         // copy-existing flow, it beats a form of zeros.
         if (entries.length > 0) {
            Object last = entries[entries.length - 1];
            for (String name : fields) {
               Field f = fieldOf(name);
               Object v = f.get(last);
               f.set(fresh, v instanceof HashMap<?, ?> ? new HashMap<Object, Object>((HashMap<?, ?>) v) : v);
            }
         }
         Object[] grown = (Object[]) Array.newInstance(type, entries.length + 1);
         System.arraycopy(entries, 0, grown, 0, entries.length);
         grown[entries.length] = fresh;
         entries = grown;
         dirty = true;
         refreshList(entries.length - 1);
         status.setText("Added id " + (entries.length - 1) + " -- edit its fields and Apply");
      } catch (Exception e) {
         status.setText("Cannot append: " + e);
      }
   }

   private void removeNewest() {
      if (entries.length == 0) {
         return;
      }
      int id = entries.length - 1;
      if (JOptionPane.showConfirmDialog(this,
            "Remove " + labelFor(id) + "? (Only the newest can go -- ids are positions.\n"
               + "Make sure nothing in the game still references id " + id + ".)",
            "Remove newest", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
         return;
      }
      Object[] shrunk = (Object[]) Array.newInstance(type, entries.length - 1);
      System.arraycopy(entries, 0, shrunk, 0, shrunk.length);
      entries = shrunk;
      dirty = true;
      refreshList(entries.length - 1);
   }

   private void save() {
      try {
         File server = project.def(serverFile);
         File cache = project.cache(cacheFile);
         defs.save(entries, server, cache);
         dirty = false;
         status.setText("Saved " + serverFile + " + cache twin " + cacheFile
            + " -- restart the server AND deploy the cache");
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Save failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }
}
