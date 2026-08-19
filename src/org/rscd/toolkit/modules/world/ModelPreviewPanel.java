package org.rscd.toolkit.modules.world;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;

/*
 * A software-rendered spin-around of one Ob3Model: flat shading, painter's
 * algorithm (faces sorted far-to-near by mean depth -- correct enough for
 * scenery previews, and it keeps this a JPanel with no GL dependency, which
 * is the toolkit's whole build story). Drag rotates; the wheel zooms. Both
 * fills of a two-sided face are considered and the drawn colour is whichever
 * side faces the camera, matching how the client decides front from back by
 * winding.
 *
 * In editable mode (the Models tab) the same projection runs backwards and
 * this becomes the model editor: vertices draw as handles, clicking selects
 * (shift adds; selection ORDER is kept, because it is the winding of any
 * face made from it), dragging a selected handle moves the whole selection
 * in the camera plane, and clicking a face selects it for paint/flip/
 * delete. Mutating operations (drag, and everything ModelsPanel's buttons
 * call) snapshot the model first; Ctrl+Z / undo() walks back. The
 * read-only preview in Scenery defs never sets editable and behaves as
 * before.
 */
final class ModelPreviewPanel extends JPanel {

   private Ob3Model model;
   private String caption = "(no model)";
   private double yaw = Math.PI / 4;
   private double pitch = -0.45;
   private double zoom = 1.0;
   private int lastX;
   private int lastY;

   private boolean editable;
   private Runnable onEdited;
   private Runnable onSelectionChanged;
   private TextureProvider textures;

   /** Lets the preview draw texture fills with the real pixels, not plain brown. */
   interface TextureProvider {
      /** Null when the id has no pixels; magenta is transparent. */
      java.awt.image.BufferedImage image(int id);

      String name(int id);

      int count();
   }
   /** Insertion-ordered: the order vertices were picked is the winding a new face gets. */
   private final LinkedHashSet<Integer> selectedVerts = new LinkedHashSet<Integer>();
   private int selectedFace = -1;
   private final Deque<Ob3Model> undoStack = new ArrayDeque<Ob3Model>();

   // Vertex-drag state: recomputed from the press point each event, no drift.
   private boolean draggingVerts;
   private boolean dragMoved;
   private int pressX, pressY;
   private int[] dragOrigX, dragOrigY, dragOrigZ;
   private int[] dragVertIds;

   // Last projection, kept for picking (repopulated by every paint).
   private double[] projX, projY, projDepth;
   private double projScale = 1;

   private static final int PICK_RADIUS = 7;
   private static final int MAX_UNDO = 64;

   ModelPreviewPanel() {
      setBackground(Color.BLACK);
      MouseAdapter mouse = new MouseAdapter() {
         public void mousePressed(MouseEvent e) {
            requestFocusInWindow();
            lastX = pressX = e.getX();
            lastY = pressY = e.getY();
            draggingVerts = false;
            dragMoved = false;
            if (!editable || model == null) {
               return;
            }
            int v = pickVertex(e.getX(), e.getY());
            if (v >= 0) {
               if (e.isShiftDown()) {
                  if (!selectedVerts.remove(Integer.valueOf(v))) {
                     selectedVerts.add(Integer.valueOf(v));
                  }
               } else if (!selectedVerts.contains(Integer.valueOf(v))) {
                  selectedVerts.clear();
                  selectedVerts.add(Integer.valueOf(v));
               }
               if (selectedVerts.contains(Integer.valueOf(v))) {
                  beginVertexDrag();
               }
               repaint();
               fireSelectionChanged();
               return;
            }
            int f = pickFace(e.getX(), e.getY());
            if (f != selectedFace) {
               selectedFace = f;
               repaint();
               fireSelectionChanged();
            } else if (f < 0 && !selectedVerts.isEmpty() && !e.isShiftDown()) {
               selectedVerts.clear();
               repaint();
               fireSelectionChanged();
            }
         }

         public void mouseDragged(MouseEvent e) {
            if (draggingVerts) {
               dragSelectionTo(e.getX(), e.getY());
               dragMoved = true;
               return;
            }
            yaw += (e.getX() - lastX) * 0.012;
            pitch += (e.getY() - lastY) * 0.012;
            pitch = Math.max(-1.4, Math.min(1.4, pitch));
            lastX = e.getX();
            lastY = e.getY();
            repaint();
         }

         public void mouseReleased(MouseEvent e) {
            if (draggingVerts && dragMoved) {
               fireEdited();
            } else if (draggingVerts) {
               undoStack.pollFirst(); // pushed on press but nothing moved
            }
            draggingVerts = false;
         }

         public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
            zoom *= e.getWheelRotation() < 0 ? 1.15 : 1 / 1.15;
            zoom = Math.max(0.1, Math.min(10, zoom));
            repaint();
         }
      };
      addMouseListener(mouse);
      addMouseMotionListener(mouse);
      addMouseWheelListener(mouse);

      setFocusable(true);
      getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
         .put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, java.awt.event.InputEvent.CTRL_DOWN_MASK), "undo");
      getActionMap().put("undo", new AbstractAction() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            undo();
         }
      });
   }

   private JagModels models;

   void setModels(JagModels models) {
      this.models = models;
   }

   void setEditable(boolean editable) {
      this.editable = editable;
   }

   void setOnEdited(Runnable onEdited) {
      this.onEdited = onEdited;
   }

   /** Fired whenever the selected face or vertex set changes (including to nothing). */
   void setOnSelectionChanged(Runnable onSelectionChanged) {
      this.onSelectionChanged = onSelectionChanged;
   }

   void setTextures(TextureProvider textures) {
      this.textures = textures;
      this.transparentCache.clear();
      repaint();
   }

   private final java.util.Map<Integer, java.awt.image.BufferedImage> transparentCache =
      new java.util.HashMap<Integer, java.awt.image.BufferedImage>();

   /**
    * The client treats palette slot 0 -- magenta 0xFF00FF -- as see-through
    * (fountain spray, web gaps, leaf holes). Convert it to real alpha for
    * the preview so textured faces read the way the game draws them.
    */
   private java.awt.image.BufferedImage transparent(int id, java.awt.image.BufferedImage src) {
      if (src == null) {
         return null;
      }
      java.awt.image.BufferedImage cached = transparentCache.get(id);
      if (cached != null) {
         return cached;
      }
      java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(
         src.getWidth(), src.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
      for (int y = 0; y < src.getHeight(); y++) {
         for (int x = 0; x < src.getWidth(); x++) {
            int rgb = src.getRGB(x, y);
            out.setRGB(x, y, (rgb & 0xFFFFFF) == 0xFF00FF ? 0 : rgb | 0xFF000000);
         }
      }
      transparentCache.put(id, out);
      return out;
   }

   private void fireSelectionChanged() {
      if (onSelectionChanged != null) {
         onSelectionChanged.run();
      }
   }

   void show(Ob3Model model, String caption) {
      this.model = model;
      this.caption = caption;
      selectedVerts.clear();
      selectedFace = -1;
      undoStack.clear();
      repaint();
      fireSelectionChanged();
   }

   /** Look a model up by bare name in the archive setModels() supplied. */
   void showByName(String bareName, String caption) {
      Ob3Model m = models != null ? models.model(bareName) : null;
      if (m == null && bareName != null && models != null && models.loadError() != null) {
         caption = "models36.jag: " + models.loadError();
      } else if (m == null && bareName != null) {
         caption = caption + "  [model not in models36.jag]";
      }
      show(m, caption);
   }

   /** The model currently on screen -- in editable mode, the edited working copy. */
   Ob3Model currentModel() {
      return model;
   }

   void setCaption(String caption) {
      this.caption = caption;
      repaint();
   }

   /** Selected vertex ids in the order they were picked. */
   List<Integer> selectedVertices() {
      return new ArrayList<Integer>(selectedVerts);
   }

   int selectedFace() {
      return selectedFace;
   }

   void clearSelection() {
      selectedVerts.clear();
      selectedFace = -1;
      repaint();
      fireSelectionChanged();
   }

   // ---- editing operations (ModelsPanel's buttons call these) ----

   /** Adds a point at the selection's centroid (or the model's), selects only it. */
   int addPoint() {
      if (model == null) {
         return -1;
      }
      pushUndo();
      long sx = 0, sy = 0, sz = 0;
      int n = 0;
      if (!selectedVerts.isEmpty()) {
         for (int v : selectedVerts) {
            sx += model.vx[v];
            sy += model.vy[v];
            sz += model.vz[v];
            n++;
         }
      } else {
         for (int i = 0; i < model.vertexCount; i++) {
            sx += model.vx[i];
            sy += model.vy[i];
            sz += model.vz[i];
            n++;
         }
      }
      int x = n == 0 ? 0 : (int) (sx / n);
      int y = n == 0 ? 0 : (int) (sy / n);
      int z = n == 0 ? 0 : (int) (sz / n);
      // Nudge off the centroid so a fresh point is visibly its own handle.
      int idx = model.addVertex(x + 8, y - 8, z);
      selectedVerts.clear();
      selectedVerts.add(Integer.valueOf(idx));
      repaint();
      fireEdited();
      fireSelectionChanged();
      return idx;
   }

   /** Makes a face from the selected vertices, in pick order. False if fewer than 2 picked. */
   boolean makeFace(int fillFront, int fillBack, int intensity) {
      if (model == null || selectedVerts.size() < 2) {
         return false;
      }
      pushUndo();
      int[] idx = new int[selectedVerts.size()];
      int i = 0;
      for (int v : selectedVerts) {
         idx[i++] = v;
      }
      selectedFace = model.addFace(idx, fillFront, fillBack, intensity);
      repaint();
      fireEdited();
      fireSelectionChanged();
      return true;
   }

   boolean paintSelectedFace(int fillFront, int fillBack) {
      if (model == null || selectedFace < 0) {
         return false;
      }
      pushUndo();
      model.fillFront[selectedFace] = fillFront;
      model.fillBack[selectedFace] = fillBack;
      repaint();
      fireEdited();
      fireSelectionChanged();
      return true;
   }

   boolean setSelectedFaceIntensity(int intensity) {
      if (model == null || selectedFace < 0) {
         return false;
      }
      pushUndo();
      model.intensity[selectedFace] = intensity;
      repaint();
      fireEdited();
      fireSelectionChanged();
      return true;
   }

   boolean flipSelectedFace() {
      if (model == null || selectedFace < 0) {
         return false;
      }
      pushUndo();
      model.flipFace(selectedFace);
      repaint();
      fireEdited();
      fireSelectionChanged();
      return true;
   }

   boolean deleteSelectedFace() {
      if (model == null || selectedFace < 0) {
         return false;
      }
      pushUndo();
      model.removeFace(selectedFace);
      selectedFace = -1;
      repaint();
      fireEdited();
      fireSelectionChanged();
      return true;
   }

   /** Culls vertices no face references; returns how many went. */
   int dropUnusedVertices() {
      if (model == null) {
         return 0;
      }
      pushUndo();
      int dropped = model.dropUnusedVertices();
      if (dropped == 0) {
         undoStack.pollFirst();
      } else {
         selectedVerts.clear();
         repaint();
         fireEdited();
         fireSelectionChanged();
      }
      return dropped;
   }

   boolean canUndo() {
      return !undoStack.isEmpty();
   }

   void undo() {
      Ob3Model prior = undoStack.pollFirst();
      if (prior == null) {
         return;
      }
      model = prior;
      selectedVerts.clear();
      selectedFace = -1;
      draggingVerts = false;
      repaint();
      if (onEdited != null) {
         onEdited.run();
      }
      fireSelectionChanged();
   }

   private void pushUndo() {
      undoStack.addFirst(model.copy());
      while (undoStack.size() > MAX_UNDO) {
         undoStack.pollLast();
      }
   }

   private void fireEdited() {
      if (onEdited != null) {
         onEdited.run();
      }
   }

   // ---- picking and dragging ----

   private int pickVertex(int mx, int my) {
      if (projX == null || model == null) {
         return -1;
      }
      int best = -1;
      double bestDist = PICK_RADIUS * PICK_RADIUS;
      for (int i = 0; i < model.vertexCount && i < projX.length; i++) {
         double dx = projX[i] - mx, dy = projY[i] - my;
         double d = dx * dx + dy * dy;
         if (d <= bestDist) {
            bestDist = d;
            best = i;
         }
      }
      return best;
   }

   private int pickFace(int mx, int my) {
      if (projX == null || model == null) {
         return -1;
      }
      // Nearest first, so the face visually on top wins.
      Integer[] order = new Integer[model.faceCount];
      final double[] depth = new double[model.faceCount];
      for (int f = 0; f < model.faceCount; f++) {
         order[f] = f;
         double d = 0;
         for (int v : model.faces[f]) {
            d += projDepth[v];
         }
         depth[f] = model.faces[f].length > 0 ? d / model.faces[f].length : 0;
      }
      Arrays.sort(order, new java.util.Comparator<Integer>() {
         public int compare(Integer a, Integer b) {
            return Double.compare(depth[a], depth[b]);
         }
      });
      for (Integer fi : order) {
         int[] face = model.faces[fi];
         if (face.length >= 3 && pointInFace(face, mx, my)) {
            return fi;
         }
      }
      return -1;
   }

   private boolean pointInFace(int[] face, double mx, double my) {
      boolean in = false;
      for (int i = 0, j = face.length - 1; i < face.length; j = i++) {
         double xi = projX[face[i]], yi = projY[face[i]];
         double xj = projX[face[j]], yj = projY[face[j]];
         if (yi > my != yj > my && mx < (xj - xi) * (my - yi) / (yj - yi) + xi) {
            in = !in;
         }
      }
      return in;
   }

   private void beginVertexDrag() {
      pushUndo();
      draggingVerts = true;
      dragMoved = false;
      dragVertIds = new int[selectedVerts.size()];
      dragOrigX = new int[dragVertIds.length];
      dragOrigY = new int[dragVertIds.length];
      dragOrigZ = new int[dragVertIds.length];
      int i = 0;
      for (int v : selectedVerts) {
         dragVertIds[i] = v;
         dragOrigX[i] = model.vx[v];
         dragOrigY[i] = model.vy[v];
         dragOrigZ[i] = model.vz[v];
         i++;
      }
   }

   /*
    * Screen delta -> model delta: undo the paint transform. The camera
    * plane maps to rz2 = 0, so pitch inverts as y = ry*cp, rz = -ry*sp,
    * then yaw as x = rx*cos - rz*sin, z = rx*sin + rz*cos.
    */
   private void dragSelectionTo(int mx, int my) {
      double rx = (mx - pressX) / projScale;
      double ry = (my - pressY) / projScale;
      double sy = Math.sin(yaw), cyw = Math.cos(yaw);
      double sp = Math.sin(pitch), cp = Math.cos(pitch);
      double y = ry * cp;
      double rz = -ry * sp;
      double x = rx * cyw - rz * sy;
      double z = rx * sy + rz * cyw;
      for (int i = 0; i < dragVertIds.length; i++) {
         model.moveVertex(dragVertIds[i],
            dragOrigX[i] + (int) Math.round(x),
            dragOrigY[i] + (int) Math.round(y),
            dragOrigZ[i] + (int) Math.round(z));
      }
      repaint();
   }

   // ---- painting ----

   protected void paintComponent(Graphics g0) {
      super.paintComponent(g0);
      Graphics2D g = (Graphics2D) g0;
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setColor(Color.LIGHT_GRAY);
      g.drawString(caption, 6, 16);
      Ob3Model m = model;
      if (m == null) {
         projX = null;
         return;
      }
      g.setColor(Color.DARK_GRAY);
      g.drawString(editable
         ? "drag empty = rotate, wheel = zoom | click vertex/face = select, shift = multi, drag handle = move, ctrl-z = undo"
         : "drag to rotate, wheel to zoom", 6, getHeight() - 6);
      if (m.vertexCount == 0) {
         projX = null;
         return;
      }

      // Centre and scale to fit.
      int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
      int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
      int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
      for (int i = 0; i < m.vertexCount; i++) {
         minX = Math.min(minX, m.vx[i]);
         maxX = Math.max(maxX, m.vx[i]);
         minY = Math.min(minY, m.vy[i]);
         maxY = Math.max(maxY, m.vy[i]);
         minZ = Math.min(minZ, m.vz[i]);
         maxZ = Math.max(maxZ, m.vz[i]);
      }
      double cx = (minX + maxX) / 2.0, cy = (minY + maxY) / 2.0, cz = (minZ + maxZ) / 2.0;
      double span = Math.max(1, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
      double scale = Math.min(getWidth(), getHeight()) * 0.7 / span * zoom;
      projScale = scale;

      double sy = Math.sin(yaw), cyw = Math.cos(yaw);
      double sp = Math.sin(pitch), cp = Math.cos(pitch);
      double[] px = new double[m.vertexCount];
      double[] py = new double[m.vertexCount];
      double[] pz = new double[m.vertexCount];
      for (int i = 0; i < m.vertexCount; i++) {
         double x = m.vx[i] - cx, y = m.vy[i] - cy, z = m.vz[i] - cz;
         double rx = x * cyw + z * sy;
         double rz = -x * sy + z * cyw;
         // Model-space Y grows downward; screen Y also grows downward, so no flip.
         double ry = y * cp - rz * sp;
         double rz2 = y * sp + rz * cp;
         px[i] = getWidth() / 2.0 + rx * scale;
         py[i] = getHeight() / 2.0 + ry * scale;
         pz[i] = rz2;
      }
      projX = px;
      projY = py;
      projDepth = pz;

      // Painter's algorithm: far to near by mean depth.
      Integer[] order = new Integer[m.faceCount];
      final double[] depth = new double[m.faceCount];
      for (int f = 0; f < m.faceCount; f++) {
         order[f] = f;
         double d = 0;
         for (int v : m.faces[f]) {
            d += pz[v];
         }
         depth[f] = m.faces[f].length > 0 ? d / m.faces[f].length : 0;
      }
      Arrays.sort(order, new java.util.Comparator<Integer>() {
         public int compare(Integer a, Integer b) {
            return Double.compare(depth[b], depth[a]);
         }
      });

      double dMin = depthMin(depth), dMax = depthMax(depth);
      for (Integer fi : order) {
         int[] face = m.faces[fi];
         if (face.length < 2) {
            continue;
         }
         // Signed screen area gives the winding: which side faces the camera.
         double area = 0;
         for (int j = 0; j < face.length; j++) {
            int a = face[j], b = face[(j + 1) % face.length];
            area += px[a] * py[b] - px[b] * py[a];
         }
         int fill = area < 0 ? m.fillFront[fi] : m.fillBack[fi];
         if (fill == Ob3Model.NO_FILL) {
            fill = area < 0 ? m.fillBack[fi] : m.fillFront[fi];
         }
         int rgb = Ob3Model.fillToRgb(fill);
         if (rgb < 0 && fi != selectedFace) {
            continue;
         }

         Polygon poly = new Polygon();
         for (int v : face) {
            poly.addPoint((int) Math.round(px[v]), (int) Math.round(py[v]));
         }
         java.awt.image.BufferedImage tex =
            fill >= 0 && textures != null ? transparent(fill, textures.image(fill)) : null;
         if (tex != null && face.length >= 3) {
            // The client's mapping (Camera.rasterizeFace): texture origin at
            // vertex 0, u axis to vertex 1, v axis to the LAST vertex,
            // perspective-corrected per scanline. This is the affine version
            // of the same basis -- right orientation and scale per face, just
            // without the perspective divide.
            int v0 = face[0], v1 = face[1], vl = face[face.length - 1];
            double w = tex.getWidth(), h = tex.getHeight();
            java.awt.geom.AffineTransform basis = new java.awt.geom.AffineTransform(
               (px[v1] - px[v0]) / w, (py[v1] - py[v0]) / w,
               (px[vl] - px[v0]) / h, (py[vl] - py[v0]) / h,
               px[v0], py[v0]);
            try {
               java.awt.Shape texSpacePoly = basis.createInverse().createTransformedShape(poly);
               java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
               g2.transform(basis);
               g2.setPaint(new java.awt.TexturePaint(tex,
                  new java.awt.geom.Rectangle2D.Double(0, 0, w, h)));
               g2.fill(texSpacePoly);
               g2.dispose();
            } catch (java.awt.geom.NoninvertibleTransformException degenerate) {
               // Edge-on face: the basis collapses; nothing visible to fill.
            }
         } else if (rgb >= 0) {
            // A touch of depth-based shading so the shape reads.
            double shade = 0.65 + 0.35 * (depth[fi] - dMin) / Math.max(1, dMax - dMin);
            int r = (int) Math.min(255, (rgb >> 16 & 0xFF) * shade);
            int gr = (int) Math.min(255, (rgb >> 8 & 0xFF) * shade);
            int b = (int) Math.min(255, (rgb & 0xFF) * shade);
            g.setColor(new Color(r, gr, b));
            if (face.length == 2) {
               g.drawLine((int) px[face[0]], (int) py[face[0]], (int) px[face[1]], (int) py[face[1]]);
            } else {
               g.fillPolygon(poly);
            }
         }
         if (fi == selectedFace) {
            g.setColor(Color.CYAN);
            if (face.length == 2) {
               g.drawLine((int) px[face[0]], (int) py[face[0]], (int) px[face[1]], (int) py[face[1]]);
            } else {
               g.drawPolygon(poly);
            }
         }
      }

      if (editable) {
         for (int i = 0; i < m.vertexCount; i++) {
            int x = (int) Math.round(px[i]), y = (int) Math.round(py[i]);
            if (selectedVerts.contains(Integer.valueOf(i))) {
               g.setColor(Color.YELLOW);
               g.fillRect(x - 3, y - 3, 7, 7);
            } else {
               g.setColor(new Color(160, 160, 160));
               g.fillRect(x - 2, y - 2, 5, 5);
            }
         }
         // Pick order matters (it becomes the winding), so number the picks.
         g.setColor(Color.YELLOW);
         int n = 1;
         for (int v : selectedVerts) {
            g.drawString(String.valueOf(n++),
               (int) Math.round(px[v]) + 5, (int) Math.round(py[v]) - 4);
         }
      }
   }

   private static double depthMin(double[] d) {
      double v = Double.MAX_VALUE;
      for (double x : d) {
         v = Math.min(v, x);
      }
      return v;
   }

   private static double depthMax(double[] d) {
      double v = -Double.MAX_VALUE;
      for (double x : d) {
         v = Math.max(v, x);
      }
      return v;
   }
}
