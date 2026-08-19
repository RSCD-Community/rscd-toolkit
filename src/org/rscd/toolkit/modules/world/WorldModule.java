package org.rscd.toolkit.modules.world;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;
import org.rscd.toolkit.Module;
import org.rscd.toolkit.io.Defs;
import org.rscd.toolkit.io.defs.GameObjectDef;
import org.rscd.toolkit.io.defs.GameObjectLoc;
import org.rscd.toolkit.io.defs.ItemLoc;
import org.rscd.toolkit.io.defs.NPCLoc;
import org.rscd.toolkit.project.ServerProject;

/*
 * Viewer for the RSCD landscape (see Landscape.java for the on-disk format).
 *
 * WHICH FILE THIS READS -- the server/client split. README.md's own table
 * lists the landscape as cache_data/Landscape.xml.data, but that is the
 * CLIENT's copy: WorldLoader.java, the server's own loader, boots from
 * conf/server/data/Landscape.rscd, a path ServerProject has no accessor for
 * (only def/defExtra/loc/cache -- data/ is new to this module) so it is
 * built directly here. build_landscape.py's own DESTINATIONS list writes
 * both together for exactly this reason: the two drifted for the whole life
 * of the project before the 2026-07-31 rebuild (rscd-authenticity-audit /
 * rscd-landscape-mismatch memory -- "server and client ship different maps,
 * which is why walls block without rendering"). They are byte-identical in
 * this checkout as of 2026-08-03 (cmp confirms it), but that is a fact about
 * this checkout, not a guarantee -- so this module reads the server's own
 * file, conf/server/data/Landscape.rscd, and falls back to the cache_data
 * mirror only if that file is somehow missing.
 *
 * SCOPE. The terrain itself (ground/walls/elevation, Landscape.Sector) is
 * still viewer-only -- Sector.pack()/Landscape.save() are not written yet,
 * see Landscape.java. GameObjectLoc (scenery/wall objects such as trees) is
 * editable: ObjectPlacementPanel place mode adds entries at the clicked
 * tile, clicking an existing marker (outside place mode) selects it for
 * direction editing or removal, and Save writes the list straight back to
 * GameObjectLoc.xml.gz the same way ItemsData.saveItemLocs() writes
 * ItemLoc.xml.gz.
 */
public class WorldModule implements Module {

   private ServerProject project;
   private JComponent root;

   private Landscape landscape;
   private TilePalette palette;

   private WorldMapPanel mapPanel;
   private TileInspectorPanel inspector;
   private ObjectPlacementPanel objectPanel;
   private TerrainEditPanel terrainPanel;
   private SceneryDefsPanel sceneryPanel;
   private BoundaryDefsPanel boundaryPanel;
   private ModelsPanel modelsPanel;
   private TexturesPanel texturesPanel;
   private ShopsPanel shopsPanel;
   private TexturesData texturesData;
   private JagModels models;
   private Landscape.TileInfo lastClicked;
   private Landscape.TileInfo rectCorner;
   private boolean terrainDirty;
   private JComboBox<String> planeSelector;
   private JCheckBox npcOverlayBox;
   private JCheckBox itemOverlayBox;
   private JCheckBox objectOverlayBox;
   private JLabel coordLabel;

   private List<NPCLoc> npcLocs; // loaded lazily -- only if the overlay checkbox is ever switched on
   private List<ItemLoc> itemLocs; // loaded lazily -- only if the overlay checkbox is ever switched on
   private List<GameObjectLoc> objectLocs; // loaded eagerly -- ObjectPlacementPanel edits this list directly
   private GameObjectDef[] objectDefs; // for the placement palette's name search and the selection label
   private GameObjectLoc selectedObject;
   private boolean objectLocsDirty;

   public String name() {
      return "World";
   }

   public JComponent ui(ServerProject project) {
      if (root != null) {
         return root; // ui() is documented to build once; a second call is idempotent
      }
      this.project = project;
      try {
         load();
      } catch (Exception e) {
         // A load failure must not take the rest of Main's tab loop down with it.
         root = new JLabel("World: could not load the landscape from " + project.root().getAbsolutePath()
            + " -- " + e, SwingConstants.CENTER);
         return root;
      }
      root = build();
      return root;
   }

   public boolean dirty() {
      return objectLocsDirty || terrainDirty
         || (sceneryPanel != null && sceneryPanel.dirty())
         || (boundaryPanel != null && boundaryPanel.dirty())
         || (modelsPanel != null && modelsPanel.dirty())
         || (texturesPanel != null && texturesPanel.dirty())
         || (shopsPanel != null && shopsPanel.dirty());
   }

   private void load() throws IOException {
      File authoritative = new File(project.root(), "conf/server/data/Landscape.rscd");
      File source = authoritative.isFile() ? authoritative : project.cache("Landscape.xml.data");
      landscape = Landscape.load(source);
      palette = new TilePalette(project);

      Defs defs = new Defs(project);
      objectDefs = (GameObjectDef[]) defs.load(project.def("GameObjectDef.xml.gz"));
      loadObjectLocs();
   }

   private JComponent build() {
      mapPanel = new WorldMapPanel(landscape, palette);
      inspector = new TileInspectorPanel();
      objectPanel = new ObjectPlacementPanel();
      objectPanel.setDefs(objectDefs);
      terrainPanel = new TerrainEditPanel();
      coordLabel = new JLabel(" ");

      mapPanel.setHoverListener(new WorldMapPanel.HoverListener() {
         public void hover(int worldX, int localY, Landscape.TileInfo info) {
            showCoord(worldX, localY, info);
         }

         public void exited() {
            coordLabel.setText(" ");
         }
      });
      mapPanel.setClickListener(new WorldMapPanel.ClickListener() {
         public void clicked(Landscape.TileInfo info) {
            inspector.show(info);
            lastClicked = info;
            if (info != null && terrainPanel.isRectFillActive()) {
               rectFillClick(info);
            } else if (info != null && terrainPanel.isPaintModeActive()) {
               stampBrush(info);
            } else {
               handleObjectClick(info);
            }
         }
      });
      mapPanel.setDragListener(new WorldMapPanel.DragListener() {
         private int lastX = Integer.MIN_VALUE, lastY = Integer.MIN_VALUE, lastPlane = -1;

         public void draggedOver(Landscape.TileInfo info) {
            if (info == null || !terrainPanel.isPaintModeActive()) {
               return;
            }
            if (info.worldX == lastX && info.localY == lastY && info.plane == lastPlane) {
               return; // same tile as the last stamp -- drags fire per pixel, not per tile
            }
            lastX = info.worldX;
            lastY = info.localY;
            lastPlane = info.plane;
            stampBrush(info);
         }
      });
      objectPanel.setListener(new ObjectPlacementPanel.Listener() {
         public void removeSelected() {
            removeSelectedObject();
         }

         public void directionEdited(int newDirection) {
            editSelectedDirection(newDirection);
         }
      });
      terrainPanel.setListener(new TerrainEditPanel.Listener() {
         public void applyToSelected() {
            applyTerrain(lastClicked);
         }

         public void paintModeToggled(boolean active) {
            mapPanel.setPaintDragEnabled(active);
         }

         public void pickUpSelected() {
            if (lastClicked != null) {
               terrainPanel.setValues(lastClicked);
               terrainPanel.setStatus("Picked up (" + lastClicked.worldX + ", "
                  + (lastClicked.localY + lastClicked.plane * Landscape.PLANE_HEIGHT) + ")");
            } else {
               terrainPanel.setStatus("Click a tile first");
            }
         }

         public void saveTerrain() {
            saveLandscape();
         }
      });

      JScrollPane scroll = new JScrollPane(mapPanel);
      scroll.getHorizontalScrollBar().setUnitIncrement(32);
      scroll.getVerticalScrollBar().setUnitIncrement(32);

      JPanel center = new JPanel(new BorderLayout());
      center.add(buildToolbar(), BorderLayout.NORTH);
      center.add(scroll, BorderLayout.CENTER);
      center.add(coordLabel, BorderLayout.SOUTH);

      JButton save = new JButton("Save objects");
      save.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            try {
               saveObjectLocs();
               JOptionPane.showMessageDialog(root, "Saved.", "rscd-toolkit", JOptionPane.INFORMATION_MESSAGE);
            } catch (IOException ex) {
               JOptionPane.showMessageDialog(root, "Save failed: " + ex, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
            }
         }
      });
      JPanel rightSide = new JPanel(new BorderLayout(4, 4));
      JTabbedPane rightTabs = new JTabbedPane();
      rightTabs.addTab("Tile inspector", new JScrollPane(inspector));
      rightTabs.addTab("Objects", objectPanel);
      rightTabs.addTab("Terrain", new JScrollPane(terrainPanel));
      rightSide.add(rightTabs, BorderLayout.CENTER);
      rightSide.add(save, BorderLayout.SOUTH);

      JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, center, rightSide);
      split.setResizeWeight(1.0);
      split.setDividerLocation(760);

      refreshObjectOverlay();

      /*
       * The definition/model tabs around the map. Built here, after the map
       * split exists, so a models36.jag problem cannot take the map down:
       * JagModels reports its load error through every preview instead of
       * throwing.
       */
      models = new JagModels(project);
      models.resolveNames(objectDefs);
      sceneryPanel = new SceneryDefsPanel(project, objectDefs, models, new SceneryDefsPanel.Listener() {
         public void defsSaved(GameObjectDef[] defs) {
            objectDefs = defs;
            objectPanel.setDefs(defs);
            models.resolveNames(defs);
         }
      });
      org.rscd.toolkit.io.defs.DoorDef[] doorDefs;
      try {
         doorDefs = (org.rscd.toolkit.io.defs.DoorDef[]) new Defs(project).load(project.def("DoorDef.xml.gz"));
      } catch (Exception e) {
         doorDefs = new org.rscd.toolkit.io.defs.DoorDef[0];
      }
      boundaryPanel = new BoundaryDefsPanel(project, doorDefs);
      texturesData = new TexturesData(project);
      texturesPanel = new TexturesPanel(texturesData, models);
      modelsPanel = new ModelsPanel(models, texturesData, new ModelsPanel.ReferencedCheck() {
         public boolean referenced(String bareName) {
            for (GameObjectDef d : sceneryPanel.defsArray()) {
               if (bareName.equals(d.objectModel)) {
                  return true;
               }
            }
            return false;
         }
      });

      JTabbedPane top = new JTabbedPane();
      top.addTab("Map", split);
      top.addTab("Scenery defs", sceneryPanel);
      top.addTab("Boundary defs", boundaryPanel);
      top.addTab("Models", modelsPanel);
      top.addTab("Textures", texturesPanel);
      shopsPanel = new ShopsPanel(project);
      top.addTab("Shops", shopsPanel);
      return top;
   }

   private void applyTerrain(Landscape.TileInfo info) {
      if (info == null) {
         terrainPanel.setStatus("Click a tile first");
         return;
      }
      if (!stampTile(info.plane, info.worldX, info.localY)) {
         terrainPanel.setStatus("No sector data at that tile -- nothing to write into");
         return;
      }
      terrainDirty = true;
      mapPanel.invalidatePlane(info.plane);
      Landscape.TileInfo fresh = landscape.tileAt(info.plane, info.worldX, info.localY);
      lastClicked = fresh;
      inspector.show(fresh);
      terrainPanel.setStatus("Stamped (" + info.worldX + ", "
         + (info.localY + info.plane * Landscape.PLANE_HEIGHT) + ") -- Save terrain to keep it");
   }

   /*
    * One masked tile write: only the fields whose checkbox is on take the
    * panel's value, everything else keeps what the tile already had -- what
    * lets a ground-only brush sweep straight through a village without
    * flattening its walls.
    */
   private boolean stampTile(int plane, int worldX, int localY) {
      Landscape.TileInfo cur = landscape.tileAt(plane, worldX, localY);
      if (cur == null) {
         return false;
      }
      return landscape.setTile(plane, worldX, localY,
         terrainPanel.stampElevation() ? terrainPanel.elevation() : cur.groundElevation,
         terrainPanel.stampTexture() ? terrainPanel.texture() : cur.groundTexture,
         terrainPanel.stampOverlay() ? terrainPanel.overlay() : cur.groundOverlay,
         terrainPanel.stampRoof() ? terrainPanel.roof() : cur.roofTexture,
         terrainPanel.stampWalls() ? terrainPanel.hWall() : cur.horizontalWall,
         terrainPanel.stampWalls() ? terrainPanel.vWall() : cur.verticalWall,
         terrainPanel.stampWalls() ? terrainPanel.diagonal() : cur.diagonalWalls);
   }

   private void stampBrush(Landscape.TileInfo center) {
      int r = terrainPanel.brushRadius();
      boolean round = terrainPanel.roundBrush();
      int stamped = 0;
      for (int dx = -r; dx <= r; dx++) {
         for (int dy = -r; dy <= r; dy++) {
            if (round && dx * dx + dy * dy > r * r) {
               continue;
            }
            if (stampTile(center.plane, center.worldX + dx, center.localY + dy)) {
               stamped++;
            }
         }
      }
      terrainDirty = terrainDirty || stamped > 0;
      mapPanel.invalidatePlane(center.plane);
      terrainPanel.setStatus("Stamped " + stamped + (stamped == 1 ? " tile at (" : " tiles around (")
         + center.worldX + ", " + (center.localY + center.plane * Landscape.PLANE_HEIGHT)
         + ") -- Save terrain to keep it");
   }

   private void rectFillClick(Landscape.TileInfo info) {
      if (rectCorner == null || rectCorner.plane != info.plane) {
         rectCorner = info;
         terrainPanel.setStatus("Corner 1 at (" + info.worldX + ", "
            + (info.localY + info.plane * Landscape.PLANE_HEIGHT) + ") -- click the far corner");
         return;
      }
      int x0 = Math.min(rectCorner.worldX, info.worldX), x1 = Math.max(rectCorner.worldX, info.worldX);
      int y0 = Math.min(rectCorner.localY, info.localY), y1 = Math.max(rectCorner.localY, info.localY);
      long area = (long) (x1 - x0 + 1) * (y1 - y0 + 1);
      if (area > 20000 && JOptionPane.showConfirmDialog(root,
            "Fill " + area + " tiles? (That is a big rectangle -- there is no undo,\n"
               + "though nothing is written to disk until Save terrain.)",
            "Large fill", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
         rectCorner = null;
         terrainPanel.setStatus("Rect fill cancelled");
         return;
      }
      int stamped = 0;
      for (int x = x0; x <= x1; x++) {
         for (int y = y0; y <= y1; y++) {
            if (stampTile(info.plane, x, y)) {
               stamped++;
            }
         }
      }
      rectCorner = null;
      terrainDirty = terrainDirty || stamped > 0;
      mapPanel.invalidatePlane(info.plane);
      terrainPanel.setStatus("Filled " + stamped + " tiles (" + x0 + "-" + x1 + ", " + y0 + "-" + y1
         + ") -- Save terrain to keep it");
   }

   /*
    * The terrain has two homes, exactly like the paired defs: the server
    * boots conf/server/data/Landscape.rscd, players download
    * cache_data/Landscape.xml.data, and the split shipping different maps is
    * the documented walls-that-don't-render bug. One byte[] written to both
    * through the backup+atomic path.
    */
   private void saveLandscape() {
      try {
         byte[] packed = landscape.packArchive();
         project.write(new File(project.root(), "conf/server/data/Landscape.rscd"), packed);
         project.write(project.cache("Landscape.xml.data"), packed);
         terrainDirty = false;
         terrainPanel.setStatus("Saved both landscape copies (server + cache)");
      } catch (IOException e) {
         JOptionPane.showMessageDialog(root, "Terrain save failed: " + e,
            "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   private void handleObjectClick(Landscape.TileInfo info) {
      if (info == null) {
         return;
      }
      if (objectPanel.isPlaceModeActive()) {
         int defId = objectPanel.selectedDefId();
         if (defId < 0) {
            JOptionPane.showMessageDialog(root, "Pick an object in the palette list first.");
            return;
         }
         placeObject(defId, objectPanel.selectedDirection(), objectPanel.selectedType(), info);
      } else {
         selectObjectAt(info);
      }
   }

   private void placeObject(int defId, int direction, int type, Landscape.TileInfo info) {
      int flatY = info.localY + info.plane * Landscape.PLANE_HEIGHT;
      GameObjectLoc fresh = new GameObjectLoc(defId, info.worldX, flatY, direction, type);
      objectLocs.add(fresh);
      objectLocsDirty = true;
      selectObject(fresh);
      refreshObjectOverlay();
   }

   private void removeSelectedObject() {
      if (selectedObject != null) {
         objectLocs.remove(selectedObject);
         objectLocsDirty = true;
         selectObject(null);
         refreshObjectOverlay();
      }
   }

   private void editSelectedDirection(int newDirection) {
      if (selectedObject != null) {
         selectedObject.direction = newDirection;
         objectLocsDirty = true;
         mapPanel.repaint();
      }
   }

   private void selectObjectAt(Landscape.TileInfo info) {
      int flatY = info.localY + info.plane * Landscape.PLANE_HEIGHT;
      GameObjectLoc found = null;
      for (GameObjectLoc loc : objectLocs) {
         if (loc.x == info.worldX && loc.y == flatY) {
            found = loc;
            break;
         }
      }
      selectObject(found);
   }

   private void selectObject(GameObjectLoc loc) {
      selectedObject = loc;
      objectPanel.showSelected(loc);
      mapPanel.setSelectedObject(loc);
   }

   private JPanel buildToolbar() {
      JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT));

      bar.add(new JLabel("Plane:"));
      planeSelector = new JComboBox<String>(new String[]{"0 (ground)", "1", "2", "3"});
      planeSelector.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            mapPanel.setPlane(planeSelector.getSelectedIndex());
            refreshNpcOverlay();
            refreshItemOverlay();
            refreshObjectOverlay();
            inspector.show(null);
         }
      });
      bar.add(planeSelector);

      JButton zoomOut = new JButton("-");
      zoomOut.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            mapPanel.zoomOut();
         }
      });
      JButton zoomIn = new JButton("+");
      zoomIn.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            mapPanel.zoomIn();
         }
      });
      bar.add(zoomOut);
      bar.add(zoomIn);
      bar.add(new JLabel("(mouse wheel also zooms; drag to pan)"));

      npcOverlayBox = new JCheckBox("Overlay: NPC spawns");
      npcOverlayBox.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (npcOverlayBox.isSelected() && npcLocs == null) {
               loadNpcLocs();
            }
            refreshNpcOverlay();
         }
      });
      bar.add(npcOverlayBox);

      itemOverlayBox = new JCheckBox("Overlay: Item spawns");
      itemOverlayBox.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            if (itemOverlayBox.isSelected() && itemLocs == null) {
               loadItemLocs();
            }
            refreshItemOverlay();
         }
      });
      bar.add(itemOverlayBox);

      objectOverlayBox = new JCheckBox("Overlay: Objects", true);
      objectOverlayBox.addActionListener(new ActionListener() {
         public void actionPerformed(ActionEvent e) {
            refreshObjectOverlay();
         }
      });
      bar.add(objectOverlayBox);

      bar.add(new JLabel(landscape.sectorCount() + " sectors loaded"));
      return bar;
   }

   private void loadNpcLocs() {
      try {
         Defs defs = new Defs(project);
         Object raw = defs.load(project.loc("NpcLoc.xml.gz"));
         List<NPCLoc> list = new ArrayList<NPCLoc>();
         for (Object o : (List<?>) raw) {
            list.add((NPCLoc) o);
         }
         npcLocs = list;
      } catch (Exception e) {
         npcLocs = new ArrayList<NPCLoc>();
         npcOverlayBox.setSelected(false);
         JOptionPane.showMessageDialog(root, "Could not load NpcLoc.xml.gz:\n" + e,
            "NPC overlay", JOptionPane.ERROR_MESSAGE);
      }
   }

   private void refreshNpcOverlay() {
      mapPanel.setNpcOverlay(npcOverlayBox.isSelected() ? npcLocs : null);
   }

   private void loadItemLocs() {
      try {
         Defs defs = new Defs(project);
         Object raw = defs.load(project.loc("ItemLoc.xml.gz"));
         List<ItemLoc> list = new ArrayList<ItemLoc>();
         for (Object o : (List<?>) raw) {
            list.add((ItemLoc) o);
         }
         itemLocs = list;
      } catch (Exception e) {
         itemLocs = new ArrayList<ItemLoc>();
         itemOverlayBox.setSelected(false);
         JOptionPane.showMessageDialog(root, "Could not load ItemLoc.xml.gz:\n" + e,
            "Item overlay", JOptionPane.ERROR_MESSAGE);
      }
   }

   private void refreshItemOverlay() {
      mapPanel.setItemOverlay(itemOverlayBox.isSelected() ? itemLocs : null);
   }

   /*
    * Called once from load(), before the UI exists -- unlike the NPC/item
    * overlays (still lazy, view-only), this list is what the object editor
    * mutates directly, so it must be available before buildToolbar() decides
    * the "Overlay: Objects" checkbox's default state.
    */
   private void loadObjectLocs() {
      try {
         Defs defs = new Defs(project);
         Object raw = defs.load(project.loc("GameObjectLoc.xml.gz"));
         List<GameObjectLoc> list = new ArrayList<GameObjectLoc>();
         for (Object o : (List<?>) raw) {
            list.add((GameObjectLoc) o);
         }
         objectLocs = list;
      } catch (Exception e) {
         objectLocs = new ArrayList<GameObjectLoc>();
      }
   }

   private void saveObjectLocs() throws IOException {
      Defs defs = new Defs(project);
      defs.save(objectLocs, project.loc("GameObjectLoc.xml"), project.loc("GameObjectLoc.xml.gz"));
      objectLocsDirty = false;
   }

   private void refreshObjectOverlay() {
      mapPanel.setObjectOverlay(objectOverlayBox.isSelected() ? objectLocs : null);
   }

   private void showCoord(int worldX, int localY, Landscape.TileInfo info) {
      int plane = mapPanel.getPlane();
      int flatY = localY + plane * Landscape.PLANE_HEIGHT;
      String blank = info != null && info.isBlank() ? "  [blank]" : "";
      coordLabel.setText("(" + worldX + ", " + flatY + ")   plane " + plane + ", local y " + localY + blank);
   }

   // ---- test-only hooks (package-private; not part of the frozen Module API) ----

   Landscape landscapeForTest() {
      return landscape;
   }

   TilePalette paletteForTest() {
      return palette;
   }

   WorldMapPanel mapPanelForTest() {
      return mapPanel;
   }

   List<GameObjectLoc> objectLocsForTest() {
      return objectLocs;
   }

   void placeObjectForTest(int defId, int direction, int type, int plane, int worldX, int localY) {
      placeObject(defId, direction, type, landscape.tileAt(plane, worldX, localY));
   }

   void selectObjectAtForTest(int plane, int worldX, int localY) {
      selectObjectAt(landscape.tileAt(plane, worldX, localY));
   }

   void removeSelectedObjectForTest() {
      removeSelectedObject();
   }

   void editSelectedDirectionForTest(int newDirection) {
      editSelectedDirection(newDirection);
   }

   void saveObjectLocsForTest() throws IOException {
      saveObjectLocs();
   }
}
