package org.rscd.toolkit.modules.world;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.List;
import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import org.rscd.toolkit.io.defs.GameObjectLoc;
import org.rscd.toolkit.io.defs.ItemLoc;
import org.rscd.toolkit.io.defs.NPCLoc;

/*
 * The map canvas: one plane's ground+walls rendered into a cached
 * BufferedImage at a fixed base resolution, then scaled by the current zoom
 * in paintComponent -- the image is rebuilt only when the model or the
 * selected plane changes, never on every repaint, which is what keeps
 * panning/zooming smooth over all four ~944x944-tile planes.
 *
 * Pan and zoom assume this panel sits inside a JScrollPane (WorldModule
 * wraps it in one): panning drags the enclosing JViewport's view position
 * directly, and zoom recomputes the viewport's view position so whatever
 * world point was under the cursor (or, for the toolbar buttons, the centre
 * of the visible area) stays there after the zoom changes this panel's
 * preferred size.
 */
final class WorldMapPanel extends JPanel {

   /** Pixels per tile in the cached BufferedImage, before the zoom factor. */
   private static final int BASE_SCALE = 2;

   private static final double MIN_ZOOM = 0.25;
   private static final double MAX_ZOOM = 8.0;
   private static final double WHEEL_STEP = 1.15;
   private static final double BUTTON_STEP = 1.25;

   private static final int IMAGE_WIDTH = Landscape.WIDTH * BASE_SCALE;
   private static final int IMAGE_HEIGHT = Landscape.PLANE_HEIGHT * BASE_SCALE;

   interface HoverListener {
      void hover(int worldX, int localY, Landscape.TileInfo info);

      void exited();
   }

   interface ClickListener {
      void clicked(Landscape.TileInfo info);
   }

   /** Left-drag delivery while paint-drag is enabled (terrain paint mode). */
   interface DragListener {
      void draggedOver(Landscape.TileInfo info);
   }

   private final Landscape landscape;
   private final TilePalette palette;
   private final BufferedImage[] planeImages = new BufferedImage[Landscape.PLANES];

   private int plane;
   private double zoom = 1.0;
   private List<NPCLoc> npcLocs; // null == overlay off
   private List<ItemLoc> itemLocs; // null == overlay off
   private List<GameObjectLoc> objectLocs; // null == overlay off
   private GameObjectLoc selectedObject; // null == nothing picked in the object editor

   private HoverListener hoverListener;
   private ClickListener clickListener;
   private DragListener dragListener;
   private boolean paintDragEnabled;

   private Point pressPoint;

   WorldMapPanel(Landscape landscape, TilePalette palette) {
      this.landscape = landscape;
      this.palette = palette;
      setBackground(Color.BLACK);
      setFocusable(true);
      installMouseHandling();
   }

   void setHoverListener(HoverListener l) {
      this.hoverListener = l;
   }

   void setClickListener(ClickListener l) {
      this.clickListener = l;
   }

   void setDragListener(DragListener l) {
      this.dragListener = l;
   }

   /** While on, left-drag paints instead of panning (right-drag still pans). */
   void setPaintDragEnabled(boolean on) {
      this.paintDragEnabled = on;
   }

   int getPlane() {
      return plane;
   }

   void setPlane(int plane) {
      if (plane != this.plane) {
         this.plane = plane;
         revalidate();
         repaint();
      }
   }

   /** Pass null to turn the overlay off; the base image is unaffected either way. */
   void setNpcOverlay(List<NPCLoc> npcLocs) {
      this.npcLocs = npcLocs;
      repaint();
   }

   /** Pass null to turn the overlay off; the base image is unaffected either way. */
   void setItemOverlay(List<ItemLoc> itemLocs) {
      this.itemLocs = itemLocs;
      repaint();
   }

   /** Pass null to turn the overlay off; the base image is unaffected either way. */
   void setObjectOverlay(List<GameObjectLoc> objectLocs) {
      this.objectLocs = objectLocs;
      repaint();
   }

   /** Pass null to clear the highlight -- the object list itself is untouched either way. */
   void setSelectedObject(GameObjectLoc selectedObject) {
      this.selectedObject = selectedObject;
      repaint();
   }

   /** Drop one plane's cached render after its tiles were edited. */
   void invalidatePlane(int plane) {
      if (plane >= 0 && plane < planeImages.length) {
         planeImages[plane] = null;
      }
      repaint();
   }

   void zoomIn() {
      zoomAroundViewportCentre(BUTTON_STEP);
   }

   void zoomOut() {
      zoomAroundViewportCentre(1.0 / BUTTON_STEP);
   }

   @Override
   public Dimension getPreferredSize() {
      return new Dimension((int) Math.ceil(IMAGE_WIDTH * zoom), (int) Math.ceil(IMAGE_HEIGHT * zoom));
   }

   @Override
   protected void paintComponent(Graphics g) {
      super.paintComponent(g);
      BufferedImage img = imageFor(plane);
      Graphics2D g2 = (Graphics2D) g.create();
      try {
         // The cached image is indexed by worldX exactly as Landscape reads it
         // off disk -- but worldX does not run west-to-east the way a screen
         // reads left-to-right. Digsite.java's own teleport targets put it at
         // worldX ~14-26, GrandTree.java puts Varrock at ~88 and Karamja at
         // ~337-390 -- and Digsite is well *east* of Varrock in real
         // gameplay, Karamja well *west*. So low worldX is east, not west;
         // drawing the image unmirrored put east on the left of the screen.
         // Mirroring here, once, means everything drawn through g2 after this
         // point (the image, the NPC overlay below) comes out matching live
         // play for free, without touching renderPlane()'s already-correct
         // tile/wall pixel logic.
         g2.translate(zoom * IMAGE_WIDTH, 0);
         g2.scale(-zoom, zoom);
         g2.drawImage(img, 0, 0, null);
         if (objectLocs != null) {
            drawObjectOverlay(g2);
         }
         if (itemLocs != null) {
            drawItemOverlay(g2);
         }
         if (npcLocs != null) {
            drawNpcOverlay(g2);
         }
      } finally {
         g2.dispose();
      }
   }

   // ---- base image: ground colour + walls, cached per plane ----

   private BufferedImage imageFor(int p) {
      BufferedImage img = planeImages[p];
      if (img == null) {
         img = renderPlane(p);
         planeImages[p] = img;
      }
      return img;
   }

   private BufferedImage renderPlane(int p) {
      BufferedImage img = new BufferedImage(IMAGE_WIDTH, IMAGE_HEIGHT, BufferedImage.TYPE_INT_RGB);
      int[] pixels = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();

      // Pass 1: fill each tile's BASE_SCALE x BASE_SCALE block directly in the
      // pixel array -- ~890,000 tiles per plane is too many for per-tile
      // Graphics2D.fillRect calls to stay snappy, but plain array writes are fine.
      for (int worldX = 0; worldX < Landscape.WIDTH; worldX++) {
         int px0 = worldX * BASE_SCALE;
         for (int localY = 0; localY < Landscape.PLANE_HEIGHT; localY++) {
            Landscape.TileInfo t = landscape.tileAt(p, worldX, localY);
            int rgb = colourFor(t).getRGB();
            int py0 = localY * BASE_SCALE;
            for (int dy = 0; dy < BASE_SCALE; dy++) {
               int row = (py0 + dy) * IMAGE_WIDTH + px0;
               for (int dx = 0; dx < BASE_SCALE; dx++) {
                  pixels[row + dx] = rgb;
               }
            }
         }
      }

      // Pass 2: walls and diagonals as dark lines on top, matching the RSC Map
      // Editor's own convention (rscdv25_source/RSC Map Editor/RSC Mapper/Main.java
      // drawTiles()) -- verticalWall on a tile's north edge, horizontalWall on
      // its east edge, diagonalWalls < 12000 rising ("/"), >= 12000 falling ("\").
      Graphics2D g2 = img.createGraphics();
      try {
         g2.setColor(Color.DARK_GRAY);
         for (int worldX = 0; worldX < Landscape.WIDTH; worldX++) {
            int px0 = worldX * BASE_SCALE;
            for (int localY = 0; localY < Landscape.PLANE_HEIGHT; localY++) {
               Landscape.TileInfo t = landscape.tileAt(p, worldX, localY);
               if (t == null) {
                  continue;
               }
               int py0 = localY * BASE_SCALE;
               if (t.verticalWall != 0) {
                  g2.drawLine(px0, py0, px0 + BASE_SCALE, py0);
               }
               if (t.horizontalWall != 0) {
                  g2.drawLine(px0 + BASE_SCALE, py0, px0 + BASE_SCALE, py0 + BASE_SCALE);
               }
               if (t.diagonalWalls > 0 && t.diagonalWalls < 12000) {
                  g2.drawLine(px0, py0 + BASE_SCALE, px0 + BASE_SCALE, py0);
               } else if (t.diagonalWalls > 12000 && t.diagonalWalls < 24000) {
                  g2.drawLine(px0, py0, px0 + BASE_SCALE, py0 + BASE_SCALE);
               }
            }
         }
      } finally {
         g2.dispose();
      }
      return img;
   }

   private Color colourFor(Landscape.TileInfo t) {
      if (t == null || t.isBlank()) {
         return palette.voidColour();
      }
      Color overlay = palette.overlay(t.groundOverlay);
      return overlay != null ? overlay : palette.base(t.groundTexture);
   }

   // ---- NPC spawn overlay: drawn live, never baked into the cached image ----

   private void drawNpcOverlay(Graphics2D g2) {
      for (NPCLoc loc : npcLocs) {
         int locPlane = loc.startY / Landscape.PLANE_HEIGHT;
         if (locPlane != plane) {
            continue;
         }
         int minX = Math.min(loc.minX, loc.maxX);
         int maxX = Math.max(loc.minX, loc.maxX);
         int minY = Math.min(loc.minY, loc.maxY) % Landscape.PLANE_HEIGHT;
         int maxY = Math.max(loc.minY, loc.maxY) % Landscape.PLANE_HEIGHT;

         int rx = minX * BASE_SCALE;
         int ry = minY * BASE_SCALE;
         int rw = Math.max(1, (maxX - minX) * BASE_SCALE);
         int rh = Math.max(1, (maxY - minY) * BASE_SCALE);
         g2.setColor(new Color(255, 255, 0, 200));
         g2.drawRect(rx, ry, rw, rh);

         int sx = loc.startX * BASE_SCALE;
         int sy = (loc.startY % Landscape.PLANE_HEIGHT) * BASE_SCALE;
         int dot = Math.max(3, BASE_SCALE * 2);
         g2.setColor(Color.RED);
         g2.fillOval(sx - dot / 2, sy - dot / 2, dot, dot);
      }
   }

   // ---- item spawn overlay: drawn live, never baked into the cached image ----

   private void drawItemOverlay(Graphics2D g2) {
      int dot = Math.max(2, BASE_SCALE);
      g2.setColor(Color.CYAN);
      for (ItemLoc loc : itemLocs) {
         int locPlane = loc.y / Landscape.PLANE_HEIGHT;
         if (locPlane != plane) {
            continue;
         }
         int sx = loc.x * BASE_SCALE;
         int sy = (loc.y % Landscape.PLANE_HEIGHT) * BASE_SCALE;
         g2.fillRect(sx - dot / 2, sy - dot / 2, dot, dot);
      }
   }

   // ---- scenery object overlay: drawn live, never baked into the cached image ----

   private void drawObjectOverlay(Graphics2D g2) {
      int size = Math.max(3, BASE_SCALE * 2);
      for (GameObjectLoc loc : objectLocs) {
         int locPlane = loc.y / Landscape.PLANE_HEIGHT;
         if (locPlane != plane) {
            continue;
         }
         int sx = loc.x * BASE_SCALE;
         int sy = (loc.y % Landscape.PLANE_HEIGHT) * BASE_SCALE;
         boolean isSelected = loc == selectedObject;
         g2.setColor(isSelected ? Color.YELLOW : new Color(80, 160, 255, 220));
         int s = isSelected ? size * 2 : size;
         g2.drawRect(sx - s / 2, sy - s / 2, s, s);
      }
   }

   // ---- pan (drag) / zoom (wheel + buttons) / hover / click ----

   private void installMouseHandling() {
      MouseAdapter mouse = new MouseAdapter() {
         @Override
         public void mousePressed(MouseEvent e) {
            pressPoint = e.getPoint();
            requestFocusInWindow();
         }

         @Override
         public void mouseReleased(MouseEvent e) {
            if (pressPoint != null) {
               int dist = Math.abs(e.getX() - pressPoint.x) + Math.abs(e.getY() - pressPoint.y);
               if (dist < 4 && clickListener != null) {
                  clickListener.clicked(tileAtComponentPoint(e.getPoint()));
               }
            }
            pressPoint = null;
         }

         @Override
         public void mouseExited(MouseEvent e) {
            if (hoverListener != null) {
               hoverListener.exited();
            }
         }
      };
      addMouseListener(mouse);

      addMouseMotionListener(new MouseMotionAdapter() {
         @Override
         public void mouseDragged(MouseEvent e) {
            if (paintDragEnabled && dragListener != null
                  && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
               dragListener.draggedOver(tileAtComponentPoint(e.getPoint()));
               reportHover(e.getPoint());
               return;
            }
            if (pressPoint != null) {
               panBy(e.getX() - pressPoint.x, e.getY() - pressPoint.y);
               // getPoint() is in this panel's own coordinate space, which does
               // not shift when the enclosing viewport scrolls, so re-basing the
               // drag origin here keeps every subsequent delta small and local.
               pressPoint = e.getPoint();
            }
            reportHover(e.getPoint());
         }

         @Override
         public void mouseMoved(MouseEvent e) {
            reportHover(e.getPoint());
         }
      });

      addMouseWheelListener(new MouseWheelListener() {
         @Override
         public void mouseWheelMoved(MouseWheelEvent e) {
            double factor = Math.pow(WHEEL_STEP, -e.getWheelRotation());
            zoomAt(factor, e.getPoint());
         }
      });
   }

   private void reportHover(Point panelPoint) {
      if (hoverListener == null) {
         return;
      }
      int worldX = worldXAt(panelPoint.x);
      int localY = localYAt(panelPoint.y);
      if (landscape.inRange(plane, worldX, localY)) {
         hoverListener.hover(worldX, localY, landscape.tileAt(plane, worldX, localY));
      } else {
         hoverListener.exited();
      }
   }

   private Landscape.TileInfo tileAtComponentPoint(Point panelPoint) {
      return landscape.tileAt(plane, worldXAt(panelPoint.x), localYAt(panelPoint.y));
   }

   /** Inverts paintComponent's mirror transform -- screen x runs opposite to worldX. */
   private int worldXAt(int panelX) {
      int baseX = (int) (panelX / zoom);
      return Math.floorDiv(IMAGE_WIDTH - 1 - baseX, BASE_SCALE);
   }

   private int localYAt(int panelY) {
      int baseY = (int) (panelY / zoom);
      return Math.floorDiv(baseY, BASE_SCALE);
   }

   private JViewport enclosingViewport() {
      return getParent() instanceof JViewport ? (JViewport) getParent() : null;
   }

   private void panBy(int dx, int dy) {
      JViewport vp = enclosingViewport();
      if (vp == null) {
         return;
      }
      Point pos = vp.getViewPosition();
      Point next = new Point(pos.x - dx, pos.y - dy);
      clampToView(vp, next);
      vp.setViewPosition(next);
   }

   private void zoomAroundViewportCentre(double factor) {
      JViewport vp = enclosingViewport();
      Point anchor = vp == null
         ? new Point((int) (getPreferredSize().width / 2), (int) (getPreferredSize().height / 2))
         : SwingUtilities.convertPoint(vp, vp.getWidth() / 2, vp.getHeight() / 2, this);
      zoomAt(factor, anchor);
   }

   /** anchorInPanel is this panel's own (pre-zoom-change) coordinate space -- e.g. a mouse event's getPoint(). */
   private void zoomAt(double factor, Point anchorInPanel) {
      JViewport vp = enclosingViewport();
      double baseAnchorX = anchorInPanel.x / zoom;
      double baseAnchorY = anchorInPanel.y / zoom;
      Point viewportAnchor = vp == null ? null : SwingUtilities.convertPoint(this, anchorInPanel, vp);

      double newZoom = zoom * factor;
      zoom = newZoom < MIN_ZOOM ? MIN_ZOOM : (newZoom > MAX_ZOOM ? MAX_ZOOM : newZoom);
      revalidate();

      if (vp != null && viewportAnchor != null) {
         int newX = (int) Math.round(baseAnchorX * zoom) - viewportAnchor.x;
         int newY = (int) Math.round(baseAnchorY * zoom) - viewportAnchor.y;
         Point next = new Point(newX, newY);
         clampToView(vp, next);
         vp.setViewPosition(next);
      }
      repaint();
   }

   private void clampToView(JViewport vp, Point p) {
      Dimension pref = getPreferredSize();
      int maxX = Math.max(0, pref.width - vp.getWidth());
      int maxY = Math.max(0, pref.height - vp.getHeight());
      p.x = Math.max(0, Math.min(p.x, maxX));
      p.y = Math.max(0, Math.min(p.y, maxY));
   }
}
