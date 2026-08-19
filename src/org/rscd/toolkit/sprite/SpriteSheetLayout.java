package org.rscd.toolkit.sprite;

/*
 * The layout math behind Animation Frames' "Export Sheet"/"Import Sheet" --
 * one PNG holding every frame of a single AnimationDef, arranged in a fixed
 * grid so the file can be handed to an image editor and brought back in one
 * shot. COLUMNS matches AnimationFramesPanel's own on-screen frame grid
 * (GridLayout(0, 5, ...)) on purpose: row/column order in the exported sheet
 * is the same order the Frames tab already shows.
 *
 * Every cell is the SAME fixed square, regardless of which def is being
 * exported -- see AnimationsData.globalFrameSquareSide(): the largest single
 * frame dimension across the WHOLE archive, +10%, not just the current def's
 * own frames. A per-def max would clip an outlier animation whose frames
 * happen to be lopsided on one axis (a dragon's fire breath, say) the moment
 * its own frames are small compared to some other def; a global square makes
 * every sheet's geometry identical no matter which def is open. Each frame
 * is drawn CENTERED in its square, not anchored to a corner, so a
 * grown/shrunk frame reads as "content changed size around its own middle",
 * not as a shift.
 *
 * Import no longer trusts a frame's previously-recorded width/height -- it
 * crops the FULL square back out, then finds the tight bounding box of
 * non-transparent content inside it and uses THAT as the frame's new
 * width/height. This is a genuine resize path: draw a bigger or smaller
 * frame anywhere inside its square and the tool picks up the new size, as
 * long as it still fits inside the square. See
 * AnimationFramesPanel.importSheet()'s trim step.
 *
 * There is no separate metadata file. Everything outside a frame's own
 * square (the label strip, the gutter, the border) is cosmetic and never
 * read back, and because both directions recompute this same layout from
 * the CURRENT global square + def's frame count, import can simply reject a
 * file whose pixel dimensions don't match what today's layout would
 * produce. One consequence of the square being global rather than per-def:
 * if some OTHER animation's frames grew since this sheet was exported, the
 * global square (and so the expected sheet size) can shift too -- re-export
 * a fresh sheet rather than reusing an old file after editing elsewhere.
 */
public final class SpriteSheetLayout {

   public static final int COLUMNS = 5;
   public static final int GUTTER = 4;
   public static final int LABEL_HEIGHT = 14;

   private final int columns;
   private final int rows;
   private final int cellSide;

   public SpriteSheetLayout(int squareSide, int frameCount) {
      this.columns = Math.min(COLUMNS, Math.max(1, frameCount));
      this.rows = (frameCount + columns - 1) / columns;
      this.cellSide = Math.max(1, squareSide);
   }

   private int colPitch() {
      return cellSide + GUTTER;
   }

   private int rowPitch() {
      return LABEL_HEIGHT + cellSide + GUTTER;
   }

   public int sheetWidth() {
      return GUTTER + columns * colPitch();
   }

   public int sheetHeight() {
      return GUTTER + rows * rowPitch();
   }

   /** Every cell -- label strip aside -- is this same square on each side. */
   public int cellSide() {
      return cellSide;
   }

   /** Left edge of frame index i's label strip and cell -- same x for both. */
   public int cellX(int i) {
      return GUTTER + (i % columns) * colPitch();
   }

   /** Top of frame index i's label strip. */
   public int labelY(int i) {
      return GUTTER + (i / columns) * rowPitch();
   }

   /** Top-left of frame index i's square, below its label strip. */
   public int cellY(int i) {
      return labelY(i) + LABEL_HEIGHT;
   }
}
