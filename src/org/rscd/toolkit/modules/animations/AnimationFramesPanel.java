package org.rscd.toolkit.modules.animations;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.filechooser.FileNameExtensionFilter;
import org.rscd.toolkit.io.defs.AnimationDef;
import org.rscd.toolkit.modules.common.SpriteImportNormalizer;
import org.rscd.toolkit.modules.common.SpriteThumbnail;
import org.rscd.toolkit.sprite.RscSprite;
import org.rscd.toolkit.sprite.SpriteSheetLayout;

/*
 * View + replace-via-file for one AnimationDef's own frames in
 * Sprites.xml.data -- the sprite archive itself, not the AnimationDef fields
 * AnimationDetailPanel edits. Per-frame Export/Import writes/reads one PNG
 * per archive slot; the sheet toolbar (see exportSheet()/importSheet(),
 * layout math in SpriteSheetLayout) does the same for every frame of the
 * current def at once, as a single labeled grid image. Nothing here can add
 * or remove a frame, or change how many slots a def has: the 27-slot block
 * layout (EntityFrameLayout) is fixed by mudclient.loadEntity()'s own math,
 * so a frame count change would need a client change to match -- out of
 * scope for this panel. The sheet path CAN resize a frame: every cell is
 * the same fixed square (AnimationsData.globalFrameSquareSide(), the
 * largest single frame dimension across the WHOLE archive, +10%), each
 * frame is drawn centered in its square on export, and on import the tool
 * crops the full square back out and auto-trims to the tight bounding box
 * of non-transparent content inside it -- that trimmed box becomes the
 * frame's new width/height. See SpriteSheetLayout's own class comment.
 *
 * A resize also moves xOffset/yOffset (and grows fullWidth/fullHeight if
 * needed) by exactly how far the trimmed content's position within the
 * square shifted from where the OLD content was centered -- see the comment
 * in importSheet() itself. Skipping this would leave the sprite's on-canvas
 * anchor stale: real symptom seen once, on a dragon medium helmet resized to
 * add horns, was the whole helmet rendering lower on the player than before,
 * because the extra height was added above the old content but the offset
 * that places it on screen didn't shrink to compensate.
 */
class AnimationFramesPanel extends JPanel {

   private static final int SCALE = 3;

   private final JPanel grid = new JPanel(new GridLayout(0, 5, 6, 6));
   private final JLabel status = new JLabel(" ");

   private AnimationsData data;
   private AnimationDef currentDef;
   private Runnable onFramesChanged;
   private File lastDir;

   AnimationFramesPanel() {
      super(new BorderLayout());
      setBorder(BorderFactory.createTitledBorder("Frames (Sprites.xml.data)"));
      grid.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
      add(sheetToolbar(), BorderLayout.NORTH);
      add(new JScrollPane(grid), BorderLayout.CENTER);
      add(status, BorderLayout.SOUTH);
   }

   private JComponent sheetToolbar() {
      JPanel bar = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));
      JButton exportSheet = new JButton("Export Sheet...");
      exportSheet.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            exportSheet();
         }
      });
      JButton importSheet = new JButton("Import Sheet...");
      importSheet.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            importSheet();
         }
      });
      bar.add(exportSheet);
      bar.add(importSheet);
      bar.add(new JLabel("  (every frame of this animation, one PNG, edit and bring back in one shot)"));
      return bar;
   }

   void setOnFramesChanged(Runnable onFramesChanged) {
      this.onFramesChanged = onFramesChanged;
   }

   void show(AnimationDef def, AnimationsData data) {
      this.data = data;
      this.currentDef = def;
      grid.removeAll();
      status.setText(" ");

      try {
         data.loadFrames();
      } catch (IOException e) {
         status.setText("Could not load Sprites.xml.data: " + e.getMessage());
         grid.revalidate();
         grid.repaint();
         return;
      }

      int base = data.frameBase(def);
      int count = data.frameCount(def);
      for (int i = 0; i < count; i++) {
         grid.add(frameCell(base + i));
      }
      grid.revalidate();
      grid.repaint();
   }

   private JComponent frameCell(final int archiveId) {
      JPanel cell = new JPanel(new BorderLayout(2, 2));
      cell.setBorder(BorderFactory.createLineBorder(Color.GRAY));

      RscSprite sprite = data.frame(archiveId);
      final SpriteThumbnail thumb = new SpriteThumbnail(sprite, SCALE);
      cell.add(thumb, BorderLayout.CENTER);

      String caption = sprite == null
            ? archiveId + " (missing)"
            : archiveId + "  " + sprite.width + "x" + sprite.height;
      cell.add(new JLabel(caption, SwingConstants.CENTER), BorderLayout.NORTH);

      if (sprite == null) {
         // No archive entry exists at this id at all yet (a fresh "New
         // animation" slot) -- Export/Import both need frame(archiveId) to
         // return non-null first, which is exactly what New creates: a
         // minimal transparent placeholder, not a guess at real content.
         JButton newBtn = new JButton("New");
         newBtn.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
               data.createBlankFrame(archiveId);
               status.setText("Created a blank frame at " + archiveId + " -- Import to fill it in.");
               show(currentDef, data);
               if (onFramesChanged != null) {
                  onFramesChanged.run();
               }
            }
         });
         cell.add(newBtn, BorderLayout.SOUTH);
         return cell;
      }

      JPanel buttons = new JPanel(new GridLayout(1, 2, 2, 0));
      JButton export = new JButton("Export...");
      export.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            exportFrame(archiveId);
         }
      });
      JButton importBtn = new JButton("Import...");
      importBtn.addActionListener(new java.awt.event.ActionListener() {
         public void actionPerformed(java.awt.event.ActionEvent e) {
            importFrame(archiveId, thumb);
         }
      });
      buttons.add(export);
      buttons.add(importBtn);
      cell.add(buttons, BorderLayout.SOUTH);

      return cell;
   }

   private void exportFrame(int archiveId) {
      RscSprite sprite = data.frame(archiveId);
      if (sprite == null) {
         return;
      }
      JFileChooser chooser = fileChooser();
      chooser.setSelectedFile(new File(lastDir, archiveId + ".png"));
      if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
         return;
      }
      File target = chooser.getSelectedFile();
      lastDir = target.getParentFile();
      try {
         ImageIO.write(sprite.toImage(), "png", target);
         status.setText("Exported frame " + archiveId + " to " + target.getName());
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Export failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   private void importFrame(int archiveId, SpriteThumbnail thumb) {
      JFileChooser chooser = fileChooser();
      if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
         return;
      }
      File source = chooser.getSelectedFile();
      lastDir = source.getParentFile();
      BufferedImage img;
      try {
         img = ImageIO.read(source);
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Could not read " + source.getName() + ": " + e,
               "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }
      if (img == null) {
         JOptionPane.showMessageDialog(this, source.getName() + " is not a readable image.",
               "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }

      // Mutate the ALREADY-DECODED frame in place rather than build a fresh
      // RscSprite via fromImage() -- see AnimationsData.replaceFrame()'s doc
      // comment for why: xOffset/yOffset/fullWidth/fullHeight and the
      // private requiresShift byte would silently be lost otherwise, the
      // same trap KiteShieldBuild's own class comment documents (a kite
      // shield that rendered torso-sized because a fresh RscSprite silently
      // defaulted requiresShift to 0).
      RscSprite original = data.frame(archiveId);
      int rawW = img.getWidth(), rawH = img.getHeight();
      int[] rgba = new int[rawW * rawH];
      img.getRGB(0, 0, rawW, rawH, rgba, 0, rawW);

      // exportFrame() writes sprite.toImage() with no padding at all -- the
      // old content's bounding box was always exactly (0,0)..(width-1,
      // height-1), the whole image, unlike exportSheet()'s centered-in-a-
      // square layout. So a size change here can only be told apart from a
      // same-size edit by finding where the NEW content's non-transparent
      // bounding box sits versus that fixed (0,0) old anchor -- same trim
      // rule importSheet() uses (alpha >= 128 == content), just without a
      // centering term since there was never any padding to center within.
      //
      // DIRECTIONAL LIMITATION: unlike the sheet's centered square, (0,0)
      // here is a CORNER, not a center, so this can only detect growth
      // added at the bottom/right (new transparent rows/columns appended
      // after the existing content -- minX/minY stay 0, only the far edge
      // moves). Growth added at the top/left (e.g. horns extending a
      // helmet upward) pushes the old content's pixels away from (0,0) in
      // the file with no way to tell that apart from "the whole sprite
      // moved" -- it gets the direction backwards (grows xOffset/yOffset
      // instead of shrinking them). Use Export/Import Sheet for that case;
      // its square has a real fixed reference in every direction. A file
      // with no transparent margin around the new content at all (edge-to-
      // edge opaque, same as before) is invisible to this check the same
      // way -- trim finds minX=minY=0 and nothing moves.
      int minX = rawW, minY = rawH, maxX = -1, maxY = -1;
      for (int y = 0; y < rawH; y++) {
         int row = y * rawW;
         for (int x = 0; x < rawW; x++) {
            if ((rgba[row + x] >>> 24) >= 128) {
               if (x < minX) minX = x;
               if (y < minY) minY = y;
               if (x > maxX) maxX = x;
               if (y > maxY) maxY = y;
            }
         }
      }
      if (maxX < 0) {
         JOptionPane.showMessageDialog(this, source.getName() + " is fully transparent -- nothing to import.",
               "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }
      int w = maxX - minX + 1;
      int h = maxY - minY + 1;
      int[] cropped = new int[w * h];
      for (int y = 0; y < h; y++) {
         System.arraycopy(rgba, (minY + y) * rawW + minX, cropped, y * w, w);
      }

      int newXOffset = original.xOffset + minX;
      int newYOffset = original.yOffset + minY;
      int newFullWidth = original.fullWidth;
      int newFullHeight = original.fullHeight;
      if (newXOffset < 0) { newFullWidth -= newXOffset; newXOffset = 0; }
      if (newYOffset < 0) { newFullHeight -= newYOffset; newYOffset = 0; }
      if (newXOffset + w > newFullWidth) { newFullWidth = newXOffset + w; }
      if (newYOffset + h > newFullHeight) { newFullHeight = newYOffset + h; }

      original.width = w;
      original.height = h;
      original.xOffset = newXOffset;
      original.yOffset = newYOffset;
      original.fullWidth = newFullWidth;
      original.fullHeight = newFullHeight;
      original.pixels = SpriteImportNormalizer.normalize(cropped);

      data.replaceFrame(archiveId, original);
      thumb.setSprite(original);
      status.setText("Replaced frame " + archiveId + " from " + source.getName()
            + ((w == original.fullWidth && h == original.fullHeight) ? ""
                  : " -- note: this frame's cell is " + original.fullWidth + "x" + original.fullHeight));
      if (onFramesChanged != null) {
         onFramesChanged.run();
      }
   }

   /*
    * Base_1..Base_15 / A_1..A_3 / F_1..F_9 -- named for which of the three
    * blocks EntityFrameLayout actually confirms a slot came from (the always
    * -present 15, the hasA 3, the hasF 9), not for what the frame depicts.
    * No source anywhere -- this codebase, the decompiled client (the real
    * per-slot frame-selection logic lives in the compiled game engine, not
    * in Java source here), or public RSC reverse-engineering material --
    * documents which slot is idle/walk/attack/etc, so this labels only what
    * is actually known rather than guessing at "Atk_Frame_1"-style purpose
    * names that would misrepresent a guess as fact.
    */
   private static String blockLabel(int indexInDef) {
      if (indexInDef < 15) {
         return "Base_" + (indexInDef + 1);
      }
      if (indexInDef < 18) {
         return "A_" + (indexInDef - 15 + 1);
      }
      return "F_" + (indexInDef - 18 + 1);
   }

   private void exportSheet() {
      if (currentDef == null) {
         status.setText("Select an animation first.");
         return;
      }
      try {
         data.loadFrames();
      } catch (IOException e) {
         status.setText("Could not load Sprites.xml.data: " + e.getMessage());
         return;
      }

      int base = data.frameBase(currentDef);
      int count = data.frameCount(currentDef);
      List<RscSprite> frames = new ArrayList<RscSprite>();
      for (int i = 0; i < count; i++) {
         frames.add(data.frame(base + i));
      }
      int squareSide = data.globalFrameSquareSide();
      SpriteSheetLayout layout = new SpriteSheetLayout(squareSide, count);

      // Deliberately no full-canvas background fill: a fresh TYPE_INT_ARGB
      // image starts fully transparent (alpha 0) everywhere, and
      // importSheet()'s content trim depends on that -- it treats any pixel
      // with alpha >= 128 inside a frame's square as real content. An opaque
      // backdrop under the squares would make the whole square "content"
      // every time, defeating the trim entirely. Only the label strip (which
      // sits outside the square importSheet() samples) gets a solid fill.
      BufferedImage sheet = new BufferedImage(layout.sheetWidth(), layout.sheetHeight(), BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = sheet.createGraphics();
      g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
      for (int i = 0; i < count; i++) {
         RscSprite s = frames.get(i);
         g.setColor(new Color(255, 255, 255, 200));
         g.fillRect(layout.cellX(i), layout.labelY(i), layout.cellSide(), SpriteSheetLayout.LABEL_HEIGHT);
         g.setColor(Color.BLACK);
         g.drawString(blockLabel(i) + " (" + (base + i) + ")", layout.cellX(i) + 2, layout.labelY(i) + 11);
         g.setColor(new Color(51, 102, 204, 255));
         g.drawRect(layout.cellX(i) - 1, layout.cellY(i) - 1, layout.cellSide() + 1, layout.cellSide() + 1);
         if (s != null) {
            int dx = layout.cellX(i) + (layout.cellSide() - s.width) / 2;
            int dy = layout.cellY(i) + (layout.cellSide() - s.height) / 2;
            g.drawImage(s.toImage(), dx, dy, null);
         }
      }
      g.dispose();

      JFileChooser chooser = fileChooser();
      String safeName = currentDef.name.replaceAll("[^A-Za-z0-9._-]", "_");
      chooser.setSelectedFile(new File(lastDir, safeName + "_sheet.png"));
      if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
         return;
      }
      File target = chooser.getSelectedFile();
      lastDir = target.getParentFile();
      try {
         ImageIO.write(sheet, "png", target);
         status.setText("Exported " + count + " frames of " + currentDef.name + " to " + target.getName());
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Export failed: " + e, "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
      }
   }

   private void importSheet() {
      if (currentDef == null) {
         status.setText("Select an animation first.");
         return;
      }
      try {
         data.loadFrames();
      } catch (IOException e) {
         status.setText("Could not load Sprites.xml.data: " + e.getMessage());
         return;
      }

      int base = data.frameBase(currentDef);
      int count = data.frameCount(currentDef);
      int squareSide = data.globalFrameSquareSide();
      SpriteSheetLayout layout = new SpriteSheetLayout(squareSide, count);

      JFileChooser chooser = fileChooser();
      if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
         return;
      }
      File source = chooser.getSelectedFile();
      lastDir = source.getParentFile();
      BufferedImage img;
      try {
         img = ImageIO.read(source);
      } catch (IOException e) {
         JOptionPane.showMessageDialog(this, "Could not read " + source.getName() + ": " + e,
               "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }
      if (img == null) {
         JOptionPane.showMessageDialog(this, source.getName() + " is not a readable image.",
               "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }
      if (img.getWidth() != layout.sheetWidth() || img.getHeight() != layout.sheetHeight()) {
         JOptionPane.showMessageDialog(this,
               "This file doesn't match " + currentDef.name + "'s current sheet layout.\n"
                     + "Expected " + layout.sheetWidth() + "x" + layout.sheetHeight()
                     + ", found " + img.getWidth() + "x" + img.getHeight() + ".\n"
                     + "Export a fresh sheet from this panel and edit that one -- don't resize the canvas.\n"
                     + "(the per-cell square is shared across every animation in the archive; if some other\n"
                     + "animation's frames grew since this sheet was exported, the square size may have shifted too.)",
               "rscd-toolkit", JOptionPane.ERROR_MESSAGE);
         return;
      }

      int replaced = 0, empty = 0, resized = 0;
      int side = layout.cellSide();
      int[] block = new int[side * side];
      for (int i = 0; i < count; i++) {
         int archiveId = base + i;
         RscSprite original = data.frame(archiveId);
         if (original == null) {
            continue;
         }

         // Crop the whole square, not the frame's old width/height, then
         // find the tight bounding box of non-transparent content inside
         // it -- that box, not whatever dimensions the frame had before,
         // becomes the new width/height. This is the resize path: an
         // artist can draw a bigger or smaller frame anywhere in the
         // square and have it stick, as long as it fits inside the square.
         img.getRGB(layout.cellX(i), layout.cellY(i), side, side, block, 0, side);
         int minX = side, minY = side, maxX = -1, maxY = -1;
         for (int y = 0; y < side; y++) {
            int row = y * side;
            for (int x = 0; x < side; x++) {
               if ((block[row + x] >>> 24) >= 128) {
                  if (x < minX) minX = x;
                  if (y < minY) minY = y;
                  if (x > maxX) maxX = x;
                  if (y > maxY) maxY = y;
               }
            }
         }
         if (maxX < 0) {
            empty++;
            continue;
         }
         int w = maxX - minX + 1;
         int h = maxY - minY + 1;
         int[] cropped = new int[w * h];
         for (int y = 0; y < h; y++) {
            System.arraycopy(block, (minY + y) * side + minX, cropped, y * w, w);
         }

         // xOffset/yOffset place the trimmed sprite within its fixed
         // fullWidth x fullHeight canvas at draw time (GameImage's
         // spriteClip* methods: "x += xOffset; y += yOffset" when
         // requiresShift). exportSheet() draws the OLD content CENTERED in
         // this same square, at a position we can still compute here
         // (oldCenteredX/Y, from original.width/height before we overwrite
         // them) -- so the delta between where the old content WAS in the
         // square and where the new trimmed content IS now is exactly how
         // much xOffset/yOffset must move to keep the same canvas position.
         // Without this, growing a frame (e.g. adding horns that extend the
         // content upward) leaves the old, now-stale offset in place and the
         // whole sprite renders too far down/right by the amount it grew.
         //
         // minX/minY are BLOCK-LOCAL (0..side-1, relative to cellX(i)/cellY(i)
         // -- see the img.getRGB(...) call above that filled `block`), so the
         // centered position they're compared against has to be block-local
         // too: no cellX(i)/cellY(i) term here, unlike the sheet-space cellX/
         // cellY calls exportSheet() itself uses to draw into the full sheet.
         int oldCenteredX = (layout.cellSide() - original.width) / 2;
         int oldCenteredY = (layout.cellSide() - original.height) / 2;
         int newXOffset = original.xOffset + (minX - oldCenteredX);
         int newYOffset = original.yOffset + (minY - oldCenteredY);
         int newFullWidth = original.fullWidth;
         int newFullHeight = original.fullHeight;
         // A shift that would land outside the declared canvas (offset
         // negative, or offset+size past fullWidth/fullHeight) means the new
         // content genuinely needs more canvas than before -- grow the
         // canvas to fit rather than clip or silently mis-place it.
         if (newXOffset < 0) { newFullWidth -= newXOffset; newXOffset = 0; }
         if (newYOffset < 0) { newFullHeight -= newYOffset; newYOffset = 0; }
         if (newXOffset + w > newFullWidth) { newFullWidth = newXOffset + w; }
         if (newYOffset + h > newFullHeight) { newFullHeight = newYOffset + h; }

         if (w != original.width || h != original.height) {
            resized++;
         }
         original.width = w;
         original.height = h;
         original.xOffset = newXOffset;
         original.yOffset = newYOffset;
         original.fullWidth = newFullWidth;
         original.fullHeight = newFullHeight;
         original.pixels = SpriteImportNormalizer.normalize(cropped);
         data.replaceFrame(archiveId, original);
         replaced++;
      }

      status.setText("Replaced " + replaced + " frame" + (replaced == 1 ? "" : "s")
            + " of " + currentDef.name + " from " + source.getName()
            + (resized == 0 ? "" : " (" + resized + " resized by trim)")
            + (empty == 0 ? "" : " (" + empty + " left unchanged -- square was empty)"));
      show(currentDef, data);
      if (onFramesChanged != null) {
         onFramesChanged.run();
      }
   }

   private JFileChooser fileChooser() {
      JFileChooser chooser = new JFileChooser(lastDir);
      chooser.setFileFilter(new FileNameExtensionFilter("PNG image", "png"));
      return chooser;
   }
}
