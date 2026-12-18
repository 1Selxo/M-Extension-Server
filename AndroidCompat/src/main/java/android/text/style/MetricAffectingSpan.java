package android.text.style;

import android.text.TextPaint;

/** Extensions may attach rendering hints to the text of a preference. */
public abstract class MetricAffectingSpan {
    public abstract void updateDrawState(TextPaint text);
    public abstract void updateMeasureState(TextPaint text);
}
