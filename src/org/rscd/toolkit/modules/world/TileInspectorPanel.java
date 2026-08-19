package org.rscd.toolkit.modules.world;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;

/*
 * Read-only dump of one clicked tile's raw fields -- for checking the
 * archive directly rather than trusting the map's colours and lines.
 * Wall/diagonal bytes also show the door id they resolve to (wall byte - 1;
 * diagonal - 1 or diagonal - 12001, tools/jagcache/walls.py's own
 * convention and WorldLoader.loadSection's), since that is usually what an
 * operator actually wants next, without hiding the raw byte it came from.
 */
final class TileInspectorPanel extends JPanel {

   private final JLabel coordValue = new JLabel("-");
   private final JLabel elevationValue = new JLabel("-");
   private final JLabel textureValue = new JLabel("-");
   private final JLabel overlayValue = new JLabel("-");
   private final JLabel roofValue = new JLabel("-");
   private final JLabel hWallValue = new JLabel("-");
   private final JLabel vWallValue = new JLabel("-");
   private final JLabel diagonalValue = new JLabel("-");
   private final JLabel blankValue = new JLabel("-");

   TileInspectorPanel() {
      super(new GridBagLayout());
      setBorder(BorderFactory.createTitledBorder("Tile inspector"));
      GridBagConstraints gc = new GridBagConstraints();
      gc.insets = new Insets(2, 4, 2, 8);
      gc.anchor = GridBagConstraints.WEST;

      int row = 0;
      row = addRow(gc, row, "Coordinate", coordValue);
      row = addRow(gc, row, "Ground elevation", elevationValue);
      row = addRow(gc, row, "Ground texture", textureValue);
      row = addRow(gc, row, "Ground overlay", overlayValue);
      row = addRow(gc, row, "Roof texture", roofValue);
      row = addRow(gc, row, "Horizontal wall", hWallValue);
      row = addRow(gc, row, "Vertical wall", vWallValue);
      row = addRow(gc, row, "Diagonal walls", diagonalValue);
      row = addRow(gc, row, "Blank tile", blankValue);

      // Filler row so the fields stay pinned to the top as the split pane resizes.
      gc.gridx = 0;
      gc.gridy = row;
      gc.gridwidth = 2;
      gc.weighty = 1;
      add(new JLabel(), gc);

      showNothing();
   }

   private int addRow(GridBagConstraints gc, int row, String label, JLabel value) {
      gc.gridx = 0;
      gc.gridy = row;
      gc.gridwidth = 1;
      gc.weightx = 0;
      gc.weighty = 0;
      add(new JLabel(label + ":"), gc);
      gc.gridx = 1;
      add(value, gc);
      return row + 1;
   }

   void show(Landscape.TileInfo info) {
      if (info == null) {
         showNothing();
         return;
      }
      int flatY = info.localY + info.plane * Landscape.PLANE_HEIGHT;
      coordValue.setText("(" + info.worldX + ", " + flatY + ")  plane " + info.plane);
      elevationValue.setText(String.valueOf(info.groundElevation));
      textureValue.setText(String.valueOf(info.groundTexture));
      overlayValue.setText(info.groundOverlay == 0
         ? "0 (none)"
         : (info.groundOverlay + " (TileDef #" + (info.groundOverlay - 1) + ")"));
      roofValue.setText(String.valueOf(info.roofTexture));
      hWallValue.setText(wallText(info.horizontalWall));
      vWallValue.setText(wallText(info.verticalWall));
      diagonalValue.setText(diagonalText(info.diagonalWalls));
      blankValue.setText(info.isBlank() ? "yes -- no sector data was ever written here" : "no");
   }

   private void showNothing() {
      coordValue.setText("(outside the world)");
      elevationValue.setText("-");
      textureValue.setText("-");
      overlayValue.setText("-");
      roofValue.setText("-");
      hWallValue.setText("-");
      vWallValue.setText("-");
      diagonalValue.setText("-");
      blankValue.setText("-");
   }

   private static String wallText(int wallByte) {
      return wallByte == 0 ? "0 (none)" : (wallByte + " (door id " + (wallByte - 1) + ")");
   }

   private static String diagonalText(int diagonalWalls) {
      if (diagonalWalls == 0) {
         return "0 (none)";
      }
      if (diagonalWalls > 0 && diagonalWalls < 12000) {
         return diagonalWalls + " ( / , door id " + (diagonalWalls - 1) + ")";
      }
      if (diagonalWalls > 12000 && diagonalWalls < 24000) {
         return diagonalWalls + " ( \\ , door id " + (diagonalWalls - 12001) + ")";
      }
      return String.valueOf(diagonalWalls);
   }
}
