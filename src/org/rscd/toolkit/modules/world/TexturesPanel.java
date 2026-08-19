package org.rscd.toolkit.modules.world;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Image;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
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

/*
 * Browse and CRUD the client's texture table -- see TexturesData for what a
 * texture actually is (an index; def in Textures.xml.data, pixels in the
 * shared Sprites.xml.data at 3220+index) and for why removal is last-only.
 * The big preview draws over a checkerboard so magenta-transparency (webs,
 * railings) is visible as such. Everything here is client-only: Save needs
 * a cache deploy, never a server restart.
 */
final class TexturesPanel extends JPanel {

   private final TexturesData data;
   private final JagModels models;

   private final DefaultListModel<String> listModel = new DefaultListModel<String>();
   private final JList<String> list = new JList<String>(listModel);
   private final JLabel bigPreview = new JLabel("", JLabel.CENTER);
   private final JTextField dataName = new JTextField(12);
   private final JTextField animationName = new JTextField(12);
   private final JLabel detail = new JLabel(" ");
   private final JLabel status = new JLabel(" ");
   private File lastDir;

   TexturesPanel(TexturesData data, JagModels models) {
      super(new BorderLayout(4, 4));
      this.data = data;
      this.models = models;

      list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
      list.setCellRenderer(new DefaultListCellRenderer() {
         public Component getListCellRendererComponent(JList<?> l, Object value,
               int index, boolean sel, boolean focus) {
            JLabel c = (JLabel) super.getListCellRendererComponent(l, value, index, sel, focus);
            BufferedImage img = index >= 0 && index < TexturesPanel.this.data.count()
               ? TexturesPanel.this.data.image(index) : null;
            c.setIcon(img == null ? null
               : new ImageIcon(img.getScaledInstance(32, 32, Image.SCALE_SMOOTH)));
            return c;
         }
      });
      list.addListSelectionListener(new ListSelectionListener() {
         public void valueChanged(ListSelectionEvent e) {
            if (!e.getValueIsAdjusting()) {
               showSelected();
            }
         }
      });

      bigPreview.setOpaque(false);
      JPanel previewWrap = new CheckerPanel();
      previewWrap.setLayout(new BorderLayout());
      previewWrap.add(bigPreview, BorderLayout.CENTER);
      previewWrap.setPreferredSize(new Dimension(280, 280));

      JPanel names = new JPanel();
      names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
      names.add(rowOf(new JLabel("dataName:"), dataName));
      names.add(rowOf(new JLabel("animationName:"), animationName));
      JButton renameBtn = btn("Apply names", new Runnable() {
         public void run() { rename(); }
      });
      names.add(rowOf(renameBtn, new JLabel("(labels only -- the client renders the pixels)")));

      JPanel actions = new JPanel();
      actions.add(btn("Add texture...", new Runnable() {
         public void run() { addTexture(); }
      }));
      actions.add(btn("Replace pixels...", new Runnable() {
         public void run() { replacePixels(); }
      }));
      actions.add(btn("Export PNG...", new Runnable() {
         public void run() { exportPng(); }
      }));
      actions.add(btn("Where used...", new Runnable() {
         public void run() { whereUsed(); }
      }));
      actions.add(btn("Remove last...", new Runnable() {
         public void run() { removeLast(); }
      }));
      actions.add(btn("Save", new Runnable() {
         public void run() { save(); }
      }));

      JPanel right = new JPanel(new BorderLayout(4, 4));
      right.setBorder(BorderFactory.createTitledBorder("Texture"));
      right.add(previewWrap, BorderLayout.CENTER);
      JPanel south = new JPanel(new BorderLayout());
      south.add(detail, BorderLayout.NORTH);
      south.add(names, BorderLayout.CENTER);
      south.add(actions, BorderLayout.SOUTH);
      right.add(south, BorderLayout.SOUTH);

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
         new JScrollPane(list), right);
      split.setDividerLocation(260);
      add(split, BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);

      refreshList(0);
      if (data.loadError() != null) {
         status.setText("Textures: " + data.loadError());
      }
   }

   boolean dirty() {
      return data.dirty();
   }

   private JButton btn(String label, final Runnable action) {
      JButton b = new JButton(label);
      b.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) { action.run(); }
      });
      return b;
   }

   private static JPanel rowOf(Component a, Component b) {
      JPanel p = new JPanel();
      p.setLayout(new BoxLayout(p, BoxLayout.X_AXIS));
      p.add(a);
      p.add(Box.createHorizontalStrut(6));
      p.add(b);
      p.add(Box.createHorizontalGlue());
      return p;
   }

   private void refreshList(int select) {
      listModel.clear();
      for (int i = 0; i < data.count(); i++) {
         listModel.addElement(i + "  " + data.name(i));
      }
      if (select >= 0 && select < data.count()) {
         list.setSelectedIndex(select);
         list.ensureIndexIsVisible(select);
      }
      status.setText(data.count() + " textures (model face fill >= 0 is an index into this list)");
   }

   private int selectedId() {
      return list.getSelectedIndex();
   }

   private void showSelected() {
      int id = selectedId();
      if (id < 0) {
         bigPreview.setIcon(null);
         detail.setText(" ");
         return;
      }
      org.rscd.toolkit.sprite.RscSprite s = data.sprite(id);
      if (s == null) {
         bigPreview.setIcon(null);
         detail.setText("Texture " + id + ": sprite entry " + (TexturesData.SPRITE_TEXTURE_START + id)
            + " missing from Sprites.xml.data -- the client would crash loading this");
      } else {
         BufferedImage img = s.toImage();
         int scale = Math.max(1, 256 / Math.max(s.width, 1));
         bigPreview.setIcon(new ImageIcon(img.getScaledInstance(
            s.width * scale, s.height * scale, Image.SCALE_FAST)));
         detail.setText("Texture " + id + " -- " + s.width + "x" + s.height
            + ", sprite entry " + (TexturesData.SPRITE_TEXTURE_START + id)
            + " (magenta = see-through in game)");
      }
      dataName.setText(data.def(id).dataName);
      animationName.setText(data.def(id).animationName);
   }

   private void rename() {
      int id = selectedId();
      if (id < 0) {
         status.setText("Select a texture first");
         return;
      }
      data.rename(id, dataName.getText(), animationName.getText());
      refreshList(id);
      status.setText("Renamed texture " + id + " -- Save to keep it");
   }

   private BufferedImage pickPng() {
      JFileChooser chooser = new JFileChooser(lastDir);
      chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PNG image", "png"));
      if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
         return null;
      }
      File f = chooser.getSelectedFile();
      lastDir = f.getParentFile();
      BufferedImage img;
      try {
         img = javax.imageio.ImageIO.read(f);
      } catch (IOException e) {
         img = null;
      }
      if (img == null) {
         JOptionPane.showMessageDialog(this, "Could not read " + f.getName(),
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return null;
      }
      String problem = TexturesData.sizeProblem(img);
      if (problem != null) {
         JOptionPane.showMessageDialog(this, f.getName() + " is " + problem
            + "\n(the client's texture pools only hold those two sizes)",
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return null;
      }
      return img;
   }

   private void addTexture() {
      // The slot a new texture would land on is SPRITE_TEXTURE_START + count.
      // The one shared sprite archive has neighbours up there (an orphan
      // entry at 3275; new item icons allocate above the texture region), so
      // anything already sitting on the slot is a hard stop, not a prompt --
      // overwriting it would corrupt whatever points at it.
      org.rscd.toolkit.archive.JagArchive.Entry inTheWay = data.entryInTheWay();
      int newId = data.count();
      if (TexturesData.SPRITE_TEXTURE_START + newId >= TexturesData.TEXTURE_REGION_END) {
         JOptionPane.showMessageDialog(this,
            "Texture region is full (" + newId + " textures; sprite ids "
               + TexturesData.SPRITE_TEXTURE_START + "-" + (TexturesData.TEXTURE_REGION_END - 1) + ").",
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }
      if (inTheWay != null) {
         int go = JOptionPane.showConfirmDialog(this,
            "Sprite archive entry " + inTheWay.nameHash + " already exists where texture "
               + newId + "'s pixels go.\nNothing in the vanilla client loads that slot"
               + " (textures stop at " + (data.count() - 1) + ", item icons allocate higher),\n"
               + "but if you put it there yourself, cancel and check first. Overwrite it?",
            "Slot occupied", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
         if (go != JOptionPane.OK_OPTION) {
            return;
         }
      }
      String dn = JOptionPane.showInputDialog(this, "dataName (searchable label):", "");
      if (dn == null || dn.trim().isEmpty()) {
         return;
      }
      String an = JOptionPane.showInputDialog(this, "animationName (usually blank):", "");
      if (an == null) {
         return;
      }
      BufferedImage img = pickPng();
      if (img == null) {
         return;
      }
      int id = data.add(dn, an, img);
      refreshList(id);
      status.setText("Added texture " + id + " -- Save, then paint model faces with it");
   }

   private void replacePixels() {
      int id = selectedId();
      if (id < 0) {
         status.setText("Select a texture first");
         return;
      }
      List<String> users = data.modelsUsing(id, models);
      if (!users.isEmpty()) {
         String some = users.size() > 12
            ? users.subList(0, 12).toString() + " ... +" + (users.size() - 12) + " more"
            : users.toString();
         if (JOptionPane.showConfirmDialog(this,
               "Texture " + id + " is painted on " + users.size() + " model(s):\n" + some
                  + "\nReplacing the pixels changes all of them. Continue?",
               "Texture in use", JOptionPane.OK_CANCEL_OPTION,
               JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
         }
      }
      BufferedImage img = pickPng();
      if (img == null) {
         return;
      }
      data.replacePixels(id, img);
      refreshList(id);
      showSelected();
      status.setText("Replaced texture " + id + "'s pixels -- Save to keep it");
   }

   private void exportPng() {
      int id = selectedId();
      org.rscd.toolkit.sprite.RscSprite s = id >= 0 ? data.sprite(id) : null;
      if (s == null) {
         status.setText("Select a texture first");
         return;
      }
      JFileChooser chooser = new JFileChooser(lastDir);
      chooser.setSelectedFile(new File(lastDir,
         "texture-" + id + "-" + data.name(id).replace('/', '-') + ".png"));
      if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
         return;
      }
      File target = chooser.getSelectedFile();
      lastDir = target.getParentFile();
      try {
         javax.imageio.ImageIO.write(s.toImage(), "png", target);
         status.setText("Exported to " + target.getName());
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Export failed: " + e,
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   private void whereUsed() {
      int id = selectedId();
      if (id < 0) {
         status.setText("Select a texture first");
         return;
      }
      List<String> users = data.modelsUsing(id, models);
      JOptionPane.showMessageDialog(this,
         users.isEmpty()
            ? "No model face is painted with texture " + id + "."
            : "Texture " + id + " is on:\n" + join(users),
         "Where used", JOptionPane.INFORMATION_MESSAGE);
   }

   private static String join(List<String> lines) {
      StringBuilder sb = new StringBuilder();
      for (String l : lines) {
         sb.append(l).append('\n');
      }
      return sb.toString();
   }

   private void removeLast() {
      int id = data.count() - 1;
      if (id < 0) {
         return;
      }
      List<String> users = data.modelsUsing(id, models);
      if (!users.isEmpty()) {
         JOptionPane.showMessageDialog(this,
            "Texture " + id + " (the only removable one -- ids are indices) is still painted on:\n"
               + join(users) + "Repaint those faces first.",
            "rscd-toolkit", JOptionPane.WARNING_MESSAGE);
         return;
      }
      if (JOptionPane.showConfirmDialog(this,
            "Remove texture " + id + " (" + data.name(id) + ")?\n"
               + "(Only the last texture can go -- ids are indices, so removing an\n"
               + "earlier one would repaint every face with a higher texture id.)",
            "Remove texture", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
         return;
      }
      data.removeLast();
      refreshList(data.count() - 1);
      status.setText("Removed texture " + id + " -- Save to keep it");
   }

   private void save() {
      try {
         data.save();
         status.setText("Saved Textures.xml.data + Sprites.xml.data -- client-only, deploy the cache to ship");
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Save failed: " + e,
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   /** Grey checkerboard, so transparency reads as transparency. */
   private static final class CheckerPanel extends JPanel {
      protected void paintComponent(Graphics g) {
         super.paintComponent(g);
         int cell = 12;
         for (int y = 0; y < getHeight(); y += cell) {
            for (int x = 0; x < getWidth(); x += cell) {
               g.setColor((x / cell + y / cell) % 2 == 0
                  ? new Color(90, 90, 90) : new Color(120, 120, 120));
               g.fillRect(x, y, cell, cell);
            }
         }
      }
   }
}
