package org.rscd.toolkit.modules.world;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JComboBox;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;

/*
 * Edit the terrain itself -- the seven per-tile fields the Landscape archive
 * stores (see Landscape's class comment for what each means; the tile
 * inspector alongside shows the same fields with their door-id readings).
 *
 * Three ways to use it: click a tile, adjust, Apply; arm paint mode and
 * every map click (or left-drag) stamps a BRUSH of the current values --
 * radius and shape below, so an island's worth of grass is a swipe, not a
 * thousand clicks; or arm rect fill and click two corners. The field
 * checkboxes control WHICH of the seven fields a stamp writes -- unchecked
 * fields keep whatever each tile already had, which is what makes a
 * ground-only brush safe to sweep straight through a village (walls
 * default to off for exactly that reason). "Pick up" reads the last
 * clicked tile into the fields, the eyedropper that makes "clone that
 * grass" a two-click job.
 *
 * The wall fields take the raw landscape bytes (door id + 1; diagonals
 * door id + 1 for /, door id + 12001 for \), matching what the inspector
 * prints, so numbers can be copied straight between the two.
 */
final class TerrainEditPanel extends JPanel {

   interface Listener {
      /** Stamp the current values onto the last clicked tile. */
      void applyToSelected();

      /** Paint mode was toggled -- the map flips left-drag between pan and paint. */
      void paintModeToggled(boolean active);

      /** Read the last clicked tile back into the fields. */
      void pickUpSelected();

      void saveTerrain();
   }

   private final JSpinner elevation = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
   private final JSpinner texture = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
   private final JSpinner overlay = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
   private final JSpinner roof = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
   private final JSpinner hWall = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
   private final JSpinner vWall = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
   private final JSpinner diagonal = new JSpinner(new SpinnerNumberModel(0, 0, 24000, 1));
   private final JToggleButton paintMode = new JToggleButton("Paint mode -- click/drag stamps brush");
   private final JToggleButton rectFill = new JToggleButton("Rect fill -- click 2 corners");
   private final JSpinner brushRadius = new JSpinner(new SpinnerNumberModel(0, 0, 15, 1));
   private final JComboBox<String> brushShape = new JComboBox<String>(new String[] {"Round", "Square"});
   private final JCheckBox stampElevation = new JCheckBox("Elevation", true);
   private final JCheckBox stampTexture = new JCheckBox("Texture", true);
   private final JCheckBox stampOverlay = new JCheckBox("Overlay", true);
   private final JCheckBox stampRoof = new JCheckBox("Roof", true);
   private final JCheckBox stampWalls = new JCheckBox("Walls (h/v/diag)", false);
   private final JLabel status = new JLabel(" ");

   private Listener listener;

   TerrainEditPanel() {
      super(new BorderLayout(4, 4));
      setBorder(BorderFactory.createTitledBorder("Terrain editor"));

      JPanel form = new JPanel(new GridBagLayout());
      GridBagConstraints c = new GridBagConstraints();
      c.insets = new Insets(2, 4, 2, 4);
      c.anchor = GridBagConstraints.WEST;
      int row = 0;
      row = formRow(form, c, row, "Ground elevation", elevation);
      row = formRow(form, c, row, "Ground texture", texture);
      row = formRow(form, c, row, "Ground overlay", overlay);
      row = formRow(form, c, row, "Roof texture", roof);
      row = formRow(form, c, row, "Horizontal wall", hWall);
      row = formRow(form, c, row, "Vertical wall", vWall);
      row = formRow(form, c, row, "Diagonal walls", diagonal);
      row = formRow(form, c, row, "Brush radius (tiles)", brushRadius);
      row = formRow(form, c, row, "Brush shape", brushShape);
      JPanel stamps = new JPanel(new java.awt.GridLayout(0, 2, 0, 0));
      stamps.setBorder(BorderFactory.createTitledBorder("Fields a stamp writes"));
      stamps.add(stampElevation);
      stamps.add(stampTexture);
      stamps.add(stampOverlay);
      stamps.add(stampRoof);
      stamps.add(stampWalls);
      c.gridx = 0;
      c.gridy = row++;
      c.gridwidth = 2;
      c.fill = GridBagConstraints.HORIZONTAL;
      form.add(stamps, c);
      c.fill = GridBagConstraints.NONE;
      c.gridwidth = 1;
      c.gridx = 0;
      c.gridy = row;
      c.gridwidth = 2;
      c.weighty = 1;
      form.add(new JLabel(), c);
      add(form, BorderLayout.CENTER);

      JButton apply = new JButton("Apply to tile");
      apply.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (listener != null) {
               listener.applyToSelected();
            }
         }
      });
      JButton pickUp = new JButton("Pick up tile");
      pickUp.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (listener != null) {
               listener.pickUpSelected();
            }
         }
      });
      JButton save = new JButton("Save terrain");
      save.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (listener != null) {
               listener.saveTerrain();
            }
         }
      });
      JPanel buttons = new JPanel(new GridBagLayout());
      GridBagConstraints bc = new GridBagConstraints();
      bc.gridx = 0;
      bc.fill = GridBagConstraints.HORIZONTAL;
      bc.weightx = 1;
      bc.insets = new Insets(2, 2, 2, 2);
      paintMode.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (paintMode.isSelected()) {
               rectFill.setSelected(false);
            }
            if (listener != null) {
               listener.paintModeToggled(paintMode.isSelected());
            }
         }
      });
      rectFill.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (rectFill.isSelected()) {
               paintMode.setSelected(false);
               if (listener != null) {
                  listener.paintModeToggled(false);
               }
               status.setText("Click the first corner");
            }
         }
      });
      buttons.add(apply, bc);
      buttons.add(pickUp, bc);
      buttons.add(paintMode, bc);
      buttons.add(rectFill, bc);
      buttons.add(save, bc);
      buttons.add(status, bc);
      add(buttons, BorderLayout.SOUTH);
   }

   private int formRow(JPanel form, GridBagConstraints c, int row, String label, JComponent field) {
      c.gridx = 0;
      c.gridy = row;
      c.weightx = 0;
      form.add(new JLabel(label + ":"), c);
      c.gridx = 1;
      c.weightx = 1;
      c.fill = GridBagConstraints.HORIZONTAL;
      form.add(field, c);
      c.fill = GridBagConstraints.NONE;
      return row + 1;
   }

   void setListener(Listener listener) {
      this.listener = listener;
   }

   boolean isPaintModeActive() {
      return paintMode.isSelected();
   }

   boolean isRectFillActive() {
      return rectFill.isSelected();
   }

   int brushRadius() {
      return ((Number) brushRadius.getValue()).intValue();
   }

   boolean roundBrush() {
      return brushShape.getSelectedIndex() == 0;
   }

   boolean stampElevation() { return stampElevation.isSelected(); }
   boolean stampTexture() { return stampTexture.isSelected(); }
   boolean stampOverlay() { return stampOverlay.isSelected(); }
   boolean stampRoof() { return stampRoof.isSelected(); }
   boolean stampWalls() { return stampWalls.isSelected(); }

   void setStatus(String text) {
      status.setText(text);
   }

   void setValues(Landscape.TileInfo info) {
      elevation.setValue(Integer.valueOf(info.groundElevation));
      texture.setValue(Integer.valueOf(info.groundTexture));
      overlay.setValue(Integer.valueOf(info.groundOverlay));
      roof.setValue(Integer.valueOf(info.roofTexture));
      hWall.setValue(Integer.valueOf(info.horizontalWall));
      vWall.setValue(Integer.valueOf(info.verticalWall));
      diagonal.setValue(Integer.valueOf(Math.max(0, info.diagonalWalls)));
   }

   int elevation() { return ((Number) elevation.getValue()).intValue(); }
   int texture() { return ((Number) texture.getValue()).intValue(); }
   int overlay() { return ((Number) overlay.getValue()).intValue(); }
   int roof() { return ((Number) roof.getValue()).intValue(); }
   int hWall() { return ((Number) hWall.getValue()).intValue(); }
   int vWall() { return ((Number) vWall.getValue()).intValue(); }
   int diagonal() { return ((Number) diagonal.getValue()).intValue(); }
}
