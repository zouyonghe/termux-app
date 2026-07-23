package com.termux.view;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import com.termux.terminal.KittyGraphicsCommand;
import com.termux.terminal.KittyGraphicsAnimation;
import com.termux.terminal.KittyGraphicsImage;
import com.termux.terminal.KittyGraphicsPlacement;
import com.termux.terminal.TerminalEmulator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Draws immutable kitty graphics snapshots. Android bitmap ownership stays in terminal-view. */
final class KittyImageRenderer {

    private static final int MAX_DIMENSION = 4096;
    private static final int MAX_CACHE_ENTRIES = 8;
    private static final long MAX_CACHE_BYTES = 16L * 1024 * 1024;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final LinkedHashMap<ImageKey, CachedBitmap> cache = new LinkedHashMap<>(MAX_CACHE_ENTRIES, 0.75f, true);
    private long cacheBytes;

    void draw(Canvas canvas, TerminalEmulator emulator, List<KittyGraphicsPlacement> placements, int topRow,
              int columns, int rows, float cellWidth, int cellHeight, boolean negativeZ) {
        canvas.save();
        canvas.clipRect(0, 0, columns * cellWidth, rows * cellHeight);
        List<KittyGraphicsPlacement> passPlacements = new ArrayList<>();
        for (KittyGraphicsPlacement placement : placements) {
            if ((placement.getZIndex() < 0) == negativeZ) passPlacements.add(placement);
        }
        passPlacements.sort((first, second) -> Integer.compare(first.getZIndex(), second.getZIndex()));
        for (KittyGraphicsPlacement placement : passPlacements) {
            KittyGraphicsImage image = emulator.getKittyGraphicsImage(placement.getImageId());
            Bitmap bitmap = image == null ? null : bitmapFor(image);
            if (bitmap == null) continue;

            Rect source = new Rect(placement.getCropX(), placement.getCropY(),
                    placement.getCropX() + placement.getCropWidth(), placement.getCropY() + placement.getCropHeight());
            if (!new Rect(0, 0, bitmap.getWidth(), bitmap.getHeight()).contains(source)) continue;
            float left = placement.getColumn() * cellWidth + placement.getOffsetX();
            float top = (placement.getRow() - topRow) * cellHeight + placement.getOffsetY();
            RectF destination = new RectF(left, top, left + placement.getWidthPixels(), top + placement.getHeightPixels());
            canvas.drawBitmap(bitmap, source, destination, paint);
        }
        canvas.restore();
    }

    private Bitmap bitmapFor(KittyGraphicsImage image) {
        if (image.getWidth() > MAX_DIMENSION || image.getHeight() > MAX_DIMENSION) return null;
        ImageKey key = new ImageKey(image.getId(), image.getVersion());
        CachedBitmap cached = cache.get(key);
        if (cached != null && !cached.bitmap.isRecycled()) return cached.bitmap;

        Bitmap bitmap = decode(image);
        if (bitmap == null) return null;
        if (image.getAnimation() != null && image.getAnimation().getCurrentFrameNumber() != 0) {
            bitmap = compose(bitmap, image.getAnimation());
        }
        long bytes = bitmap.getAllocationByteCount();
        if (bytes > MAX_CACHE_BYTES) {
            bitmap.recycle();
            return null;
        }
        cache.put(key, new CachedBitmap(bitmap, bytes));
        cacheBytes += bytes;
        trimCache();
        return bitmap;
    }

    private Bitmap compose(Bitmap root, KittyGraphicsAnimation animation) {
        Bitmap composed = root.copy(Bitmap.Config.ARGB_8888, true);
        root.recycle();
        applyFrame(composed, animation, animation.getCurrentFrameNumber());
        return composed;
    }

    private void applyFrame(Bitmap target, KittyGraphicsAnimation animation, int frameNumber) {
        KittyGraphicsAnimation.Frame frame = null;
        for (KittyGraphicsAnimation.Frame candidate : animation.getFrames()) {
            if (candidate.getNumber() == frameNumber) {
                frame = candidate;
                break;
            }
        }
        if (frame == null) return;
        if (frame.getBaseFrameNumber() != 0) applyFrame(target, animation, frame.getBaseFrameNumber());
        Bitmap patch = decode(frame.getImage());
        if (patch == null) return;
        for (int y = 0; y < patch.getHeight(); y++) {
            int targetY = frame.getY() + y;
            if (targetY < 0 || targetY >= target.getHeight()) continue;
            for (int x = 0; x < patch.getWidth(); x++) {
                int targetX = frame.getX() + x;
                if (targetX < 0 || targetX >= target.getWidth()) continue;
                int source = patch.getPixel(x, y);
                int alpha = source >>> 24;
                if (alpha == 255) {
                    target.setPixel(targetX, targetY, source);
                } else if (alpha != 0) {
                    int destination = target.getPixel(targetX, targetY);
                    int inverse = 255 - alpha;
                    int red = (((source >> 16) & 0xff) * alpha + ((destination >> 16) & 0xff) * inverse) / 255;
                    int green = (((source >> 8) & 0xff) * alpha + ((destination >> 8) & 0xff) * inverse) / 255;
                    int blue = ((source & 0xff) * alpha + (destination & 0xff) * inverse) / 255;
                    target.setPixel(targetX, targetY, 0xff000000 | red << 16 | green << 8 | blue);
                }
            }
        }
        patch.recycle();
    }

    Bitmap decode(KittyGraphicsImage image) {
        byte[] data = image.getData();
        if (data == null) return null;
        try {
            if (image.getFormat() == KittyGraphicsCommand.Format.PNG) {
                Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
                if (bitmap == null || bitmap.getWidth() != image.getWidth() || bitmap.getHeight() != image.getHeight()
                        || bitmap.getWidth() > MAX_DIMENSION || bitmap.getHeight() > MAX_DIMENSION) {
                    if (bitmap != null) bitmap.recycle();
                    return null;
                }
                return bitmap;
            }
            if (image.getFormat() != KittyGraphicsCommand.Format.RGB && image.getFormat() != KittyGraphicsCommand.Format.RGBA) return null;
            int bytesPerPixel = image.getFormat() == KittyGraphicsCommand.Format.RGB ? 3 : 4;
            long expected = (long) image.getWidth() * image.getHeight() * bytesPerPixel;
            if (expected != data.length || expected > Integer.MAX_VALUE) return null;
            int[] pixels = new int[image.getWidth() * image.getHeight()];
            for (int pixel = 0, offset = 0; pixel < pixels.length; pixel++) {
                int red = data[offset++] & 0xff;
                int green = data[offset++] & 0xff;
                int blue = data[offset++] & 0xff;
                int alpha = bytesPerPixel == 4 ? data[offset++] & 0xff : 0xff;
                pixels[pixel] = alpha << 24 | red << 16 | green << 8 | blue;
            }
            return Bitmap.createBitmap(pixels, image.getWidth(), image.getHeight(), Bitmap.Config.ARGB_8888);
        } catch (IllegalArgumentException | OutOfMemoryError ignored) {
            return null;
        }
    }

    private void trimCache() {
        while (cache.size() > MAX_CACHE_ENTRIES || cacheBytes > MAX_CACHE_BYTES) {
            Map.Entry<ImageKey, CachedBitmap> eldest = cache.entrySet().iterator().next();
            cache.remove(eldest.getKey());
            cacheBytes -= eldest.getValue().bytes;
            eldest.getValue().bitmap.recycle();
        }
    }

    private static final class ImageKey {
        final Integer id;
        final long version;

        ImageKey(Integer id, long version) {
            this.id = id;
            this.version = version;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof ImageKey)) return false;
            ImageKey key = (ImageKey) other;
            return version == key.version && (id == null ? key.id == null : id.equals(key.id));
        }

        @Override public int hashCode() {
            return 31 * (id == null ? 0 : id.hashCode()) + (int) (version ^ (version >>> 32));
        }
    }

    private static final class CachedBitmap {
        final Bitmap bitmap;
        final long bytes;

        CachedBitmap(Bitmap bitmap, long bytes) {
            this.bitmap = bitmap;
            this.bytes = bytes;
        }
    }
}
