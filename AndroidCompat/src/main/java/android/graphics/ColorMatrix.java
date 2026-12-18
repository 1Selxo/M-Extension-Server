package android.graphics;

import java.util.Arrays;

/** Four rows of RGBA coefficients followed by a per-channel offset. */
public class ColorMatrix {
    private final float[] elements;

    public ColorMatrix(float[] source) {
        if (source.length < 20) throw new ArrayIndexOutOfBoundsException();
        elements = Arrays.copyOf(source, 20);
    }

    public float[] getArray() {
        return elements;
    }
}
