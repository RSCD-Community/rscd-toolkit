package org.rscd.toolkit.modules.common;

import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.swing.JComponent;
import org.rscd.toolkit.sprite.RscSprite;

/*
 * Nearest-neighbour scaled paint of one RscSprite -- pixel art blurs under
 * the default smooth scaling. Shared by every module that previews a real
 * frame/icon out of Sprites.xml.data (Animations' frame grid, Items' icon
 * preview) so the scaling behaviour can't drift between them.
 */
public class SpriteThumbnail extends JComponent {

   private final int scale;
   private BufferedImage image;

   public SpriteThumbnail(RscSprite sprite, int scale) {
      this.scale = scale;
      setSprite(sprite);
   }

   public void setSprite(RscSprite sprite) {
      image = sprite == null ? null : sprite.toImage();
      int w = image == null ? 40 : image.getWidth() * scale;
      int h = image == null ? 40 : image.getHeight() * scale;
      Dimension size = new Dimension(w, h);
      setPreferredSize(size);
      setMinimumSize(size);
      revalidate();
      repaint();
   }

   protected void paintComponent(Graphics g) {
      super.paintComponent(g);
      if (image == null) {
         g.drawString("missing", 4, 20);
         return;
      }
      Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
      g2.drawImage(image, 0, 0, image.getWidth() * scale, image.getHeight() * scale, null);
      g2.dispose();
   }
}
