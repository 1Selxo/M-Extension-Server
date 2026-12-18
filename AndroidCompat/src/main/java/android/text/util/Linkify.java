package android.text.util;

import android.text.Spannable;

public final class Linkify {
    private Linkify() {}

    public static boolean addLinks(Spannable text, int mask) {
        // Preference descriptions are transported as text with no clickable spans.
        return false;
    }
}
