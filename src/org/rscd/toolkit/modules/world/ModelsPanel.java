package org.rscd.toolkit.modules.world;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JColorChooser;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import org.rscd.toolkit.archive.JagContainer;

/*
 * Browse, preview, EDIT and manage models36.jag itself -- every .ob3 the
 * client can draw. The preview doubles as the editor (see
 * ModelPreviewPanel): select vertices and drag to reshape, add points,
 * stitch selected points into new faces, recolour/flip/delete faces --
 * then "Apply to archive" encodes the working copy back over the entry,
 * and "Save archive" writes the file. Import replaces an existing model or
 * adds a brand-new one under a name of your choosing (which a
 * GameObjectDef's objectModel field can then point at); export gives the
 * raw .ob3 for editing elsewhere; "New model" starts one from nothing.
 *
 * Entries the defs cannot name are listed by their hash and edit fine;
 * they just cannot be exported to a sensible filename. Removing is offered
 * only for entries no GameObjectDef currently references, checked live.
 *
 * The archive is client-only, so Save touches cache_data/models36.jag and
 * nothing server-side; players need a cache deploy to see changes.
 */
final class ModelsPanel extends JPanel {

   private final JagModels models;
   private final ModelPreviewPanel preview = new ModelPreviewPanel();

   private final JTextField filter = new JTextField();
   private final DefaultListModel<String> listModel = new DefaultListModel<String>();
   private final JList<String> list = new JList<String>(listModel);
   private final List<JagContainer.Entry> visible = new ArrayList<JagContainer.Entry>();
   private final JLabel status = new JLabel(" ");
   private final JButton applyBtn = new JButton("Apply to archive");

   private ReferencedCheck referencedCheck;
   private TexturesData textures;
   private final JLabel faceInfo = new JLabel(" ");
   private boolean dirty;
   private File lastDir;

   /** The entry whose working copy is on screen, and whether it has unapplied edits. */
   private JagContainer.Entry editingEntry;
   private boolean editsPending;
   private boolean switching;

   /** Asks the scenery defs whether anything points at a bare model name right now. */
   interface ReferencedCheck {
      boolean referenced(String bareName);
   }

   ModelsPanel(JagModels models, TexturesData textures, ReferencedCheck referencedCheck) {
      super(new BorderLayout(4, 4));
      this.models = models;
      this.textures = textures;
      this.referencedCheck = referencedCheck;
      preview.setModels(models);
      preview.setEditable(true);
      if (textures != null) {
         preview.setTextures(new ModelPreviewPanel.TextureProvider() {
            public java.awt.image.BufferedImage image(int id) {
               return id >= 0 && id < ModelsPanel.this.textures.count()
                  ? ModelsPanel.this.textures.image(id) : null;
            }

            public String name(int id) {
               return ModelsPanel.this.textures.name(id);
            }

            public int count() {
               return ModelsPanel.this.textures.count();
            }
         });
      }
      preview.setOnSelectionChanged(new Runnable() {
         public void run() {
            updateFaceInfo();
         }
      });
      preview.setOnEdited(new Runnable() {
         public void run() {
            editsPending = true;
            applyBtn.setEnabled(true);
            status.setText("Edited -- Apply to archive to keep it, ctrl-z to undo");
         }
      });

      JPanel left = new JPanel(new BorderLayout(2, 2));
      left.add(filter, BorderLayout.NORTH);
      list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      left.add(new JScrollPane(list), BorderLayout.CENTER);
      filter.getDocument().addDocumentListener(new DocumentListener() {
         public void insertUpdate(DocumentEvent e) { refreshList(); }
         public void removeUpdate(DocumentEvent e) { refreshList(); }
         public void changedUpdate(DocumentEvent e) { refreshList(); }
      });
      list.addListSelectionListener(new ListSelectionListener() {
         public void valueChanged(ListSelectionEvent e) {
            if (!e.getValueIsAdjusting() && !switching) {
               showSelected();
            }
         }
      });

      // Editing row -- everything drives the preview's selection.
      JButton addPoint = editBtn("Add point", new Runnable() {
         public void run() {
            if (preview.currentModel() == null) {
               status.setText("Select a model first");
            } else {
               preview.addPoint();
            }
         }
      });
      JButton makeFace = editBtn("Make face...", new Runnable() {
         public void run() { makeFace(); }
      });
      JButton paintFace = editBtn("Paint face...", new Runnable() {
         public void run() { paintFace(); }
      });
      JButton flipFace = editBtn("Flip face", new Runnable() {
         public void run() {
            if (!preview.flipSelectedFace()) {
               status.setText("Click a face first");
            }
         }
      });
      JButton deleteFace = editBtn("Delete face", new Runnable() {
         public void run() {
            if (!preview.deleteSelectedFace()) {
               status.setText("Click a face first");
            }
         }
      });
      JButton dropVerts = editBtn("Drop unused points", new Runnable() {
         public void run() {
            int n = preview.dropUnusedVertices();
            status.setText(n == 0 ? "No unused points" : "Dropped " + n + " unused points");
         }
      });
      JButton undoBtn = editBtn("Undo (ctrl-z)", new Runnable() {
         public void run() { preview.undo(); }
      });
      applyBtn.setEnabled(false);
      applyBtn.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { applyEdits(); }
      });

      JPanel editRow = new JPanel(new GridLayout(2, 4, 2, 2));
      editRow.setBorder(BorderFactory.createTitledBorder("Edit"));
      editRow.add(addPoint);
      editRow.add(makeFace);
      editRow.add(paintFace);
      editRow.add(flipFace);
      editRow.add(deleteFace);
      editRow.add(dropVerts);
      editRow.add(undoBtn);
      editRow.add(applyBtn);

      JButton newModel = new JButton("New model...");
      newModel.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { newModel(); }
      });
      JButton importBtn = new JButton("Import .ob3...");
      importBtn.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { importModel(); }
      });
      JButton export = new JButton("Export...");
      export.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { exportModel(); }
      });
      JButton remove = new JButton("Remove...");
      remove.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { removeModel(); }
      });
      JButton save = new JButton("Save archive");
      save.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { save(); }
      });
      JPanel fileRow = new JPanel();
      fileRow.add(newModel);
      fileRow.add(importBtn);
      fileRow.add(export);
      fileRow.add(remove);
      fileRow.add(save);

      JPanel buttons = new JPanel(new BorderLayout());
      buttons.add(editRow, BorderLayout.NORTH);
      buttons.add(fileRow, BorderLayout.SOUTH);

      JPanel right = new JPanel(new BorderLayout());
      right.setBorder(BorderFactory.createTitledBorder("Preview / editor"));
      right.add(preview, BorderLayout.CENTER);
      JPanel south = new JPanel(new BorderLayout());
      south.add(faceInfo, BorderLayout.NORTH);
      south.add(buttons, BorderLayout.CENTER);
      right.add(south, BorderLayout.SOUTH);

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
      split.setDividerLocation(240);
      add(split, BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);

      refreshList();
   }

   private JButton editBtn(String label, final Runnable action) {
      JButton b = new JButton(label);
      b.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { action.run(); }
      });
      return b;
   }

   boolean dirty() {
      return dirty || editsPending;
   }

   private void refreshList() {
      String q = filter.getText().trim().toLowerCase();
      switching = true;
      try {
         listModel.clear();
         visible.clear();
         JagContainer jag = models.archive();
         if (jag == null) {
            status.setText("models36.jag: " + models.loadError());
            return;
         }
         List<JagContainer.Entry> sorted = new ArrayList<JagContainer.Entry>(jag.entries());
         Collections.sort(sorted, new Comparator<JagContainer.Entry>() {
            public int compare(JagContainer.Entry a, JagContainer.Entry b) {
               return a.displayName().compareTo(b.displayName());
            }
         });
         int reselect = -1;
         for (JagContainer.Entry e : sorted) {
            if (q.isEmpty() || e.displayName().toLowerCase().contains(q)) {
               if (e == editingEntry) {
                  reselect = visible.size();
               }
               listModel.addElement(e.displayName());
               visible.add(e);
            }
         }
         if (reselect >= 0) {
            list.setSelectedIndex(reselect);
         }
         status.setText(jag.entries().size() + " models in the archive");
      } finally {
         switching = false;
      }
   }

   private JagContainer.Entry selected() {
      int row = list.getSelectedIndex();
      return row >= 0 && row < visible.size() ? visible.get(row) : null;
   }

   private static String bare(JagContainer.Entry e) {
      return e.name != null && e.name.endsWith(".ob3")
         ? e.name.substring(0, e.name.length() - 4) : null;
   }

   private void showSelected() {
      JagContainer.Entry e = selected();
      if (e == editingEntry) {
         return;
      }
      if (editsPending && editingEntry != null) {
         int keep = JOptionPane.showConfirmDialog(this,
            "Apply the edits to " + editingEntry.displayName() + " before switching?\n"
               + "(No discards them)",
            "Unapplied edits", JOptionPane.YES_NO_OPTION);
         if (keep == JOptionPane.YES_OPTION) {
            applyTo(editingEntry);
         }
         editsPending = false;
         applyBtn.setEnabled(false);
      }
      editingEntry = e;
      if (e == null) {
         preview.show(null, "(nothing selected)");
         return;
      }
      Ob3Model m;
      try {
         m = Ob3Model.parse(e.data);
      } catch (RuntimeException broken) {
         preview.show(null, e.displayName() + "  [unparseable]");
         return;
      }
      preview.show(m, captionFor(e, m));
   }

   private String captionFor(JagContainer.Entry e, Ob3Model m) {
      String used = "";
      String bareName = bare(e);
      if (bareName != null && referencedCheck != null) {
         used = referencedCheck.referenced(bareName) ? "  [in use]" : "  [unreferenced]";
      }
      return e.displayName() + "  " + m.vertexCount + "v/" + m.faceCount + "f, "
         + e.data.length + " bytes" + used;
   }

   // ---- editing actions ----

   private void makeFace() {
      List<Integer> picked = preview.selectedVertices();
      if (preview.currentModel() == null || picked.size() < 2) {
         status.setText("Shift-click 3+ points in order first (2 makes a line face)");
         return;
      }
      Integer front = chooseFill("Front side (the side wound clockwise)", false);
      if (front == null) {
         return;
      }
      Integer back = chooseFill("Back side", true);
      if (back == null) {
         return;
      }
      preview.makeFace(front.intValue(), back.intValue(), 0);
      status.setText("Face over " + picked.size() + " points -- Flip face if it shows the wrong side");
   }

   private void paintFace() {
      if (preview.selectedFace() < 0) {
         status.setText("Click a face first");
         return;
      }
      Integer front = chooseFill("Front side", true);
      if (front == null) {
         return;
      }
      Integer back = chooseFill("Back side", true);
      if (back == null) {
         return;
      }
      preview.paintSelectedFace(front.intValue(), back.intValue());
   }

   /**
    * One fill value, chosen through the shapes a fill can take: a flat
    * colour (the common case), a texture id, or no fill at all (that side
    * is invisible). Returns null on cancel.
    */
   private Integer chooseFill(String title, boolean offerNone) {
      List<String> options = new ArrayList<String>();
      options.add("Colour...");
      options.add("Texture...");
      if (offerNone) {
         options.add("No fill (invisible side)");
      }
      int pick = JOptionPane.showOptionDialog(this, title, "Choose fill",
         JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null,
         options.toArray(), options.get(0));
      if (pick < 0) {
         return null;
      }
      if (pick == 2) {
         return Integer.valueOf(Ob3Model.NO_FILL);
      }
      if (pick == 1) {
         return chooseTexture();
      }
      Color c = JColorChooser.showDialog(this, title, Color.GRAY);
      if (c == null) {
         return null;
      }
      // The 15-bit packing keeps 5 bits per channel, so the picked colour
      // lands on the nearest /8 step -- same as everything the client draws.
      return Integer.valueOf(Ob3Model.rgbToFill(c.getRGB() & 0xFFFFFF));
   }

   /*
    * The current selection, spelled out -- the fill values a face actually
    * carries were previously write-only (the buttons could set them but
    * nothing showed them). HTML so a flat colour can draw its own swatch.
    */
   private void updateFaceInfo() {
      Ob3Model m = preview.currentModel();
      int f = preview.selectedFace();
      java.util.List<Integer> verts = preview.selectedVertices();
      if (m == null || (f < 0 && verts.isEmpty())) {
         faceInfo.setText(" ");
         return;
      }
      StringBuilder sb = new StringBuilder("<html>");
      if (f >= 0) {
         sb.append("Face ").append(f).append(" (").append(m.faces[f].length).append(" pts)")
            .append(" &nbsp; front: ").append(fillHtml(m.fillFront[f]))
            .append(" &nbsp; back: ").append(fillHtml(m.fillBack[f]))
            .append(" &nbsp; ").append(m.intensity[f] == 0 ? "lit" : "full-bright");
      }
      if (!verts.isEmpty()) {
         if (f >= 0) {
            sb.append(" &nbsp;|&nbsp; ");
         }
         sb.append(verts.size()).append(verts.size() == 1 ? " point" : " points");
         if (verts.size() == 1) {
            int v = verts.get(0).intValue();
            sb.append(" (#").append(v).append(" at ").append(m.vx[v]).append(", ")
               .append(m.vy[v]).append(", ").append(m.vz[v]).append(")");
         }
      }
      faceInfo.setText(sb.append("</html>").toString());
   }

   private String fillHtml(int fill) {
      if (fill == Ob3Model.NO_FILL) {
         return "<i>none</i>";
      }
      if (fill < 0) {
         int rgb = Ob3Model.fillToRgb(fill);
         String hex = String.format("#%06x", rgb);
         return "<span style='background-color:" + hex + "'>&nbsp;&nbsp;&nbsp;</span> " + hex;
      }
      String name = textures != null && fill < textures.count()
         ? textures.name(fill) : "??";
      return "texture " + fill + " (" + name + ")";
   }

   /** Pick a texture from a thumbnail list; null on cancel, else the id. */
   private Integer chooseTexture() {
      if (textures == null || textures.count() == 0) {
         String s = JOptionPane.showInputDialog(this, "Texture id:", "0");
         if (s == null) {
            return null;
         }
         try {
            int id = Integer.parseInt(s.trim());
            return id >= 0 ? Integer.valueOf(id) : null;
         } catch (NumberFormatException bad) {
            return null;
         }
      }
      String[] labels = new String[textures.count()];
      javax.swing.Icon[] icons = new javax.swing.Icon[labels.length];
      for (int i = 0; i < labels.length; i++) {
         labels[i] = i + "  " + textures.name(i);
         java.awt.image.BufferedImage img = textures.image(i);
         if (img != null) {
            icons[i] = new javax.swing.ImageIcon(
               img.getScaledInstance(32, 32, java.awt.Image.SCALE_SMOOTH));
         }
      }
      final JList<String> texList = new JList<String>(labels);
      texList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      final javax.swing.Icon[] iconsRef = icons;
      texList.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
         public java.awt.Component getListCellRendererComponent(JList<?> l, Object value,
               int index, boolean sel, boolean focus) {
            JLabel c = (JLabel) super.getListCellRendererComponent(l, value, index, sel, focus);
            c.setIcon(index >= 0 && index < iconsRef.length ? iconsRef[index] : null);
            return c;
         }
      });
      texList.setSelectedIndex(0);
      JScrollPane scroll = new JScrollPane(texList);
      scroll.setPreferredSize(new java.awt.Dimension(320, 400));
      int ok = JOptionPane.showConfirmDialog(this, scroll, "Choose texture",
         JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
      int row = texList.getSelectedIndex();
      return ok == JOptionPane.OK_OPTION && row >= 0 ? Integer.valueOf(row) : null;
   }

   private void applyEdits() {
      if (editingEntry == null || preview.currentModel() == null) {
         return;
      }
      applyTo(editingEntry);
      editsPending = false;
      applyBtn.setEnabled(false);
      refreshList();
      preview.setCaption(captionFor(editingEntry, preview.currentModel()));
      status.setText("Applied to " + editingEntry.displayName() + " -- Save archive to write the file");
   }

   private void applyTo(JagContainer.Entry entry) {
      try {
         entry.data = preview.currentModel().encode();
         dirty = true;
      } catch (IllegalStateException bad) {
         JOptionPane.showMessageDialog(this, "Cannot encode: " + bad.getMessage(),
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   private void newModel() {
      String name = JOptionPane.showInputDialog(this,
         "Model name (what GameObjectDef.objectModel will say):", "");
      if (name == null || name.trim().isEmpty()) {
         return;
      }
      name = name.trim().toLowerCase();
      JagContainer jag = models.archive();
      if (jag == null) {
         status.setText("models36.jag: " + models.loadError());
         return;
      }
      if (jag.byName(name + ".ob3") != null) {
         status.setText(name + " already exists -- select it to edit");
         return;
      }
      jag.put(name + ".ob3", Ob3Model.empty().encode());
      dirty = true;
      filter.setText("");
      refreshList();
      selectByName(name + ".ob3");
      status.setText("Added empty " + name + ".ob3 -- Add point to start building");
   }

   private void selectByName(String entryName) {
      for (int i = 0; i < visible.size(); i++) {
         if (entryName.equals(visible.get(i).name)) {
            list.setSelectedIndex(i);
            list.ensureIndexIsVisible(i);
            return;
         }
      }
   }

   // ---- file actions ----

   private void importModel() {
      JFileChooser chooser = new JFileChooser(lastDir);
      chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("RSC model", "ob3"));
      if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
         return;
      }
      File source = chooser.getSelectedFile();
      lastDir = source.getParentFile();
      byte[] data;
      try {
         data = Files.readAllBytes(source.toPath());
         Ob3Model.parse(data); // reject files that would crash the client's loader
      } catch (Exception e) {
         JOptionPane.showMessageDialog(this, source.getName() + " is not a readable .ob3: " + e,
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }
      String defaultName = source.getName().toLowerCase().endsWith(".ob3")
         ? source.getName().substring(0, source.getName().length() - 4) : source.getName();
      JagContainer.Entry sel = selected();
      String bareSel = sel != null ? bare(sel) : null;
      String name = (String) JOptionPane.showInputDialog(this,
         "Store under which model name? (what GameObjectDef.objectModel will say;\n"
            + "an existing name replaces that model)",
         "Import model", JOptionPane.QUESTION_MESSAGE, null, null,
         bareSel != null ? bareSel : defaultName);
      if (name == null || name.trim().isEmpty()) {
         return;
      }
      name = name.trim().toLowerCase();
      JagContainer jag = models.archive();
      boolean replaced = jag.byName(name + ".ob3") != null;
      jag.put(name + ".ob3", data);
      dirty = true;
      editingEntry = null; // force a re-show even if the same entry was on screen
      refreshList();
      selectByName(name + ".ob3");
      status.setText((replaced ? "Replaced " : "Added ") + name + ".ob3 -- Save archive to keep it");
   }

   private void exportModel() {
      JagContainer.Entry e = selected();
      if (e == null) {
         return;
      }
      JFileChooser chooser = new JFileChooser(lastDir);
      String bareName = bare(e);
      chooser.setSelectedFile(new File(lastDir,
         (bareName != null ? bareName : "model-" + (e.nameHash & 0xFFFFFFFFL)) + ".ob3"));
      if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
         return;
      }
      File target = chooser.getSelectedFile();
      lastDir = target.getParentFile();
      try {
         Files.write(target.toPath(), e.data);
         status.setText("Exported to " + target.getName());
      } catch (IOException ex) {
         JOptionPane.showMessageDialog(this, "Export failed: " + ex, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   private void removeModel() {
      JagContainer.Entry e = selected();
      if (e == null) {
         return;
      }
      String bareName = bare(e);
      if (bareName != null && referencedCheck != null && referencedCheck.referenced(bareName)) {
         JOptionPane.showMessageDialog(this,
            bareName + " is still named by a GameObjectDef's objectModel field.\n"
               + "Repoint or remove that definition first.",
            "rscd-toolkit", JOptionPane.WARNING_MESSAGE);
         return;
      }
      if (JOptionPane.showConfirmDialog(this,
            "Remove " + e.displayName() + " from the archive?",
            "Remove model", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
         return;
      }
      models.archive().entries().remove(e);
      dirty = true;
      editingEntry = null;
      editsPending = false;
      applyBtn.setEnabled(false);
      refreshList();
      preview.show(null, "(removed)");
   }

   private void save() {
      if (editsPending && editingEntry != null
            && JOptionPane.showConfirmDialog(this,
               "Apply the on-screen edits to " + editingEntry.displayName() + " first?",
               "Unapplied edits", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
         applyEdits();
      }
      try {
         models.save();
         dirty = false;
         status.setText("Saved models36.jag (stored flat) -- client-only, deploy the cache to ship it");
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Save failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }
}
