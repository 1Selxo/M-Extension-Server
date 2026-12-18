package android.text;


import android.graphics.drawable.Drawable;
import org.jsoup.Jsoup;
import org.xml.sax.XMLReader;

/**
 * Project: TachiServer
 * Author: nulldev
 * Creation Date: 16/08/16
 *
 * Android compat class for processing HTML
 */

public class Html {

    public static Spanned fromHtml(String source) {
        return fromHtml(source, 0);
    }

    public static Spanned fromHtml(String source, int flags) {
        // The headless bridge exposes plain text, including decoded entities.
        return new SpannableString(Jsoup.parseBodyFragment(source).body().text());
    }

    public static Spanned fromHtml(String source, ImageGetter imageGetter, TagHandler tagHandler) {
        throw new RuntimeException("Stub!");
    }

    public static String toHtml(Spanned text) {
        return text.toString();
    }

    /** From: http://stackoverflow.com/a/25228492/5054192 **/
    public static String escapeHtml(CharSequence s) {
        StringBuilder out = new StringBuilder(Math.max(16, s.length()));
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c > 127 || c == '"' || c == '<' || c == '>' || c == '&') {
                out.append("&#");
                out.append((int) c);
                out.append(';');
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    public interface TagHandler {
        void handleTag(boolean var1, String var2, Editable var3, XMLReader var4);
    }

    public interface ImageGetter {
        Drawable getDrawable(String var1);
    }
}
