import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;

// Run from the repository root with java scripts/GenerateIcons.java
public class GenerateIcons {
    static final Path RES = Path.of("app/src/main/res");
    static BufferedImage original;

    static BufferedImage scale(int side) {
        BufferedImage image = original;
        while (image.getWidth() != side) {
            int size = Math.max(side, image.getWidth() / 2);
            BufferedImage next = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(image, 0, 0, size, size, null);
            g.dispose();
            image = next;
        }
        return image;
    }

    static void save(String relative, BufferedImage image) throws Exception {
        Path file = RES.resolve(relative + ".png");
        Files.createDirectories(file.getParent());
        ImageIO.write(image, "png", file.toFile());
    }

    static BufferedImage inset(int size, int inner, boolean round) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(original.getRGB(0, 0)));
        g.fillRect(0, 0, size, size);
        int pad = (size - inner) / 2;
        g.drawImage(scale(inner), pad, pad, null);
        g.dispose();
        if (round) {
            for (int y=0; y<size; y++) for (int x=0; x<size; x++) {
                double edge = (size+1)/2.0 - Math.hypot(x+0.5-size/2.0, y+0.5-size/2.0);
                int alpha = (int)(255*Math.min(1,Math.max(0,edge)));
                image.setRGB(x,y,alpha<<24 | image.getRGB(x,y)&0xffffff);
            }
        }
        return image;
    }

    // Android uses the alpha channel for themed and notification icons.
    static BufferedImage mask(BufferedImage image) {
        int bg = original.getRGB(0, 0);
        for (int y=0; y<image.getHeight(); y++) for (int x=0; x<image.getWidth(); x++) {
            int rgb=image.getRGB(x,y), distance=0;
            for(int shift=0;shift<24;shift+=8)
                distance=Math.max(distance,Math.abs((rgb>>shift&255)-(bg>>shift&255)));
            int alpha=Math.max(0,Math.min(255,(distance-12)*6));
            image.setRGB(x,y,alpha<<24|0xffffff);
        }
        return image;
    }

    public static void main(String[] args) throws Exception {
        original = ImageIO.read(Path.of("branding/anddive.png").toFile());
        if (original.getWidth()!=original.getHeight()) throw new IllegalArgumentException("Square image required");
        String[] buckets={"ldpi","mdpi","hdpi","xhdpi","xxhdpi","xxxhdpi"};
        int[] densities={120,160,240,320,480,640};
        for (int i=0;i<buckets.length;i++) {
            int dpi=densities[i], icon=48*dpi/160, layer=108*dpi/160;
            String m="mipmap-"+buckets[i]+"/",d="drawable-"+buckets[i]+"/";
            save(m+"ic_launcher",scale(icon));
            save(m+"ic_launcher_round",inset(icon,icon*9/10,true));
            save(d+"ic_launcher_foreground",inset(layer,64*dpi/160,false));
            save(d+"ic_launcher_monochrome",mask(inset(layer,64*dpi/160,false)));
            save(d+"anddive_avatar",scale(80*dpi/160));
            save(d+"ic_anddive_notification",mask(scale(24*dpi/160)));
        }
    }
}
