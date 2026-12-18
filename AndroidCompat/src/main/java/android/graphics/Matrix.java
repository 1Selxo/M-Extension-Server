package android.graphics;

import java.awt.geom.AffineTransform;

public class Matrix {
    final AffineTransform transform = new AffineTransform();

    public boolean postScale(float sx, float sy, float px, float py) {
        AffineTransform change = AffineTransform.getTranslateInstance(px, py);
        change.scale(sx, sy);
        change.translate(-px, -py);
        transform.preConcatenate(change);
        return true;
    }

    public boolean postTranslate(float dx, float dy) {
        transform.preConcatenate(AffineTransform.getTranslateInstance(dx, dy));
        return true;
    }
}
