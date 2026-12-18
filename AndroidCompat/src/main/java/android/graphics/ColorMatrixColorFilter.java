package android.graphics;

import java.awt.image.BufferedImage;

public class ColorMatrixColorFilter extends ColorFilter {
    private final float[] matrix;

    public ColorMatrixColorFilter(ColorMatrix source) {
        matrix = source.getArray().clone();
    }

    private int channel(int i, int r, int g, int b, int a) {
        float value = r * matrix[i] + g * matrix[i + 1] + b * matrix[i + 2]
                + a * matrix[i + 3] + matrix[i + 4];
        return Math.max(0, Math.min(255, Math.round(value)));
    }

    @Override
    BufferedImage apply(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        BufferedImage output = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x++) {
                int pixel = row[x];
                int a = pixel >>> 24;
                int r = (pixel >>> 16) & 255;
                int g = (pixel >>> 8) & 255;
                int b = pixel & 255;
                row[x] = (channel(15, r, g, b, a) << 24) | (channel(0, r, g, b, a) << 16)
                        | (channel(5, r, g, b, a) << 8) | channel(10, r, g, b, a);
            }
            output.setRGB(0, y, width, 1, row, 0, width);
        }
        return output;
    }
}
