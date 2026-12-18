package android.graphics;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.IOException;
import javax.imageio.ImageIO;

public class BitmapFactory {
    public static class Options {
        public boolean inMutable;
        public Bitmap.Config inPreferredConfig = Bitmap.Config.ARGB_8888;
    }

    public static Bitmap decodeStream(InputStream inputStream) {
        return decodeStream(inputStream, null, null);
    }

    public static Bitmap decodeStream(InputStream stream, Rect padding, Options options) {
        if (stream == null) return null;
        try {
            BufferedImage image = ImageIO.read(stream);
            if (image == null) return null;
            if (padding != null) padding.set(-1, -1, -1, -1);
            Bitmap result = new Bitmap(image);
            if (options != null && options.inPreferredConfig == Bitmap.Config.RGB_565) {
                return result.copy(Bitmap.Config.RGB_565, options.inMutable);
            }
            return result;
        } catch (IOException ex) {
            return null;
        }
    }

    public static Bitmap decodeByteArray(byte[] data, int offset, int length) {
        return decodeByteArray(data, offset, length, null);
    }

    public static Bitmap decodeByteArray(byte[] data, int offset, int length, Options options) {
        java.util.Objects.checkFromIndexSize(offset, length, data.length);
        return decodeStream(new ByteArrayInputStream(data, offset, length), null, options);
    }
}
