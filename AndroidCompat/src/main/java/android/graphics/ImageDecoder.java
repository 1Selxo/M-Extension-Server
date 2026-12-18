package android.graphics;

import java.io.IOException;
import java.util.Objects;

public final class ImageDecoder {
    public static final class Source {
        private final byte[] bytes;
        private Source(byte[] bytes) { this.bytes = bytes; }
    }

    public static final class ImageInfo {
        private final Bitmap bitmap;
        private ImageInfo(Bitmap bitmap) { this.bitmap = bitmap; }
        public android.util.Size getSize() { return new android.util.Size(bitmap.getWidth(), bitmap.getHeight()); }
    }

    public interface OnHeaderDecodedListener {
        void onHeaderDecoded(ImageDecoder decoder, ImageInfo info, Source source);
    }

    public static Source createSource(byte[] bytes) {
        return new Source(Objects.requireNonNull(bytes));
    }

    public static Bitmap decodeBitmap(Source source, OnHeaderDecodedListener listener) throws IOException {
        Bitmap result = BitmapFactory.decodeByteArray(source.bytes, 0, source.bytes.length);
        if (result == null) throw new IOException("Unsupported image format");
        if (listener != null) listener.onHeaderDecoded(new ImageDecoder(), new ImageInfo(result), source);
        return result;
    }

    public void setAllocator(int allocator) {
        // AndroidCompat always decodes into software bitmaps.
        if (allocator < 0 || allocator > 3) throw new IllegalArgumentException("Invalid allocator");
    }
}
