package com.termux.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import com.termux.terminal.KittyGraphicsCommand;
import com.termux.terminal.KittyGraphicsImage;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalOutput;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class KittyImageRendererTest {

    @Test
    public void drawsRawRgbaCropScaledInCellPixelsAndClippedToViewport() {
        int cellWidth = 10;
        int cellHeight = 10;
        TerminalEmulator emulator = emulator(2, 1, cellWidth, cellHeight);
        // Red then green pixels. Crop selects green, placement extends past viewport.
        feed(emulator, "\033_Ga=T,f=32,s=2,v=1,i=1,x=1,w=1,c=2,r=1;/wAA/wD/AP8=\033\\");
        assertNotNull(emulator.getKittyGraphicsImage(1));
        assertEquals(1, emulator.getKittyGraphicsPlacements().get(0).getCropX());

        RecordingCanvas canvas = new RecordingCanvas();
        KittyImageRenderer imageRenderer = new KittyImageRenderer();
        Bitmap decoded = imageRenderer.decode(emulator.getKittyGraphicsImage(1));
        assertEquals(Color.GREEN, decoded.getPixel(1, 0));
        imageRenderer.draw(canvas, emulator, emulator.getKittyGraphicsPlacements(), 0, 2, 1,
                cellWidth, cellHeight, false);
        assertEquals(new Rect(1, 0, 2, 1), canvas.sources.get(0));
        assertEquals(new RectF(0, 0, 20, 10), canvas.destinations.get(0));
        assertEquals(new RectF(0, 0, 20, 10), canvas.clips.get(0));
    }

    @Test
    public void decodesRawRgbAsOpaque() {
        TerminalEmulator emulator = emulator(1, 1, 10, 10);
        feed(emulator, "\033_Ga=T,f=24,s=1,v=1,i=3,c=1,r=1;EjRW\033\\");

        Bitmap decoded = new KittyImageRenderer().decode(emulator.getKittyGraphicsImage(3));

        assertEquals(Color.rgb(0x12, 0x34, 0x56), decoded.getPixel(0, 0));
    }

    @Test
    public void decodesPngFromImmutableImageSnapshot() {
        TerminalEmulator emulator = emulator(1, 1, 10, 10);
        Bitmap source = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        source.setPixel(0, 0, Color.BLUE);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        source.compress(Bitmap.CompressFormat.PNG, 100, png);
        feed(emulator, "\033_Ga=T,f=100,i=2,c=1,r=1;" + Base64.getEncoder().encodeToString(png.toByteArray()) + "\033\\");

        Bitmap decoded = new KittyImageRenderer().decode(emulator.getKittyGraphicsImage(2));

        assertEquals(Color.BLUE, decoded.getPixel(0, 0));
    }

    @Test
    public void rendersNegativeImagesBeforeTextAndNonnegativeImagesAfterText() {
        TerminalEmulator emulator = emulator(1, 1, 10, 10);
        feed(emulator, "A\033[1;1H\033_Ga=T,f=32,s=1,v=1,i=4,c=1,r=1,z=-1;/wAA/w==\033\\");
        feed(emulator, "\033[1;1H\033_Ga=T,f=32,s=1,v=1,i=5,c=1,r=1,z=0;AP8A/w==\033\\");
        RecordingCanvas canvas = new RecordingCanvas();

        new TerminalRenderer(12, android.graphics.Typeface.MONOSPACE).render(emulator, canvas, 0, -1, -1, -1, -1);

        assertEquals("bitmap:" + Color.RED, canvas.operations.get(0));
        assertTrue(canvas.operations.contains("text"));
        assertEquals("bitmap:" + Color.GREEN, canvas.operations.get(canvas.operations.size() - 1));
    }

    @Test
    public void drawsOverlappingPlacementsByAscendingZIndexWithStableTies() {
        TerminalEmulator emulator = emulator(1, 1, 10, 10);
        feed(emulator, "\033_Ga=T,f=32,s=1,v=1,i=6,c=1,r=1,z=5;/wAA/w==\033\\");
        feed(emulator, "\033[1;1H\033_Ga=T,f=32,s=1,v=1,i=7,c=1,r=1,z=1;AP8A/w==\033\\");
        feed(emulator, "\033[1;1H\033_Ga=T,f=32,s=1,v=1,i=8,c=1,r=1,z=5;AAD//w==\033\\");
        RecordingCanvas canvas = new RecordingCanvas();

        new KittyImageRenderer().draw(canvas, emulator, emulator.getKittyGraphicsPlacements(), 0, 1, 1, 10, 10, false);

        assertEquals("bitmap:" + Color.GREEN, canvas.operations.get(0));
        assertEquals("bitmap:" + Color.RED, canvas.operations.get(1));
        assertEquals("bitmap:" + Color.BLUE, canvas.operations.get(2));
    }

    @Test
    public void evictsLeastRecentlyUsedBitmapAfterCacheEntryLimit() throws Exception {
        TerminalEmulator emulator = emulator(9, 1, 1, 1);
        for (int id = 10; id < 18; id++) {
            feed(emulator, "\033_Ga=T,f=32,s=1,v=1,i=" + id + ",c=1,r=1;/wAA/w==\033\\");
        }
        KittyImageRenderer renderer = new KittyImageRenderer();
        RecordingCanvas canvas = new RecordingCanvas();
        renderer.draw(canvas, emulator, emulator.getKittyGraphicsPlacements(), 0, 9, 1, 1, 1, false);
        Bitmap first = cachedBitmaps(renderer).get(0);
        feed(emulator, "\033_Ga=T,f=32,s=1,v=1,i=18,c=1,r=1;/wAA/w==\033\\");
        renderer.draw(canvas, emulator, emulator.getKittyGraphicsPlacements(), 0, 9, 1, 1, 1, false);

        assertEquals(8, cachedBitmaps(renderer).size());
        assertTrue(first.isRecycled());
    }

    @Test
    public void evictsAndRecyclesWhenDecodedBitmapsExceedByteLimit() throws Exception {
        KittyImageRenderer renderer = new KittyImageRenderer();
        for (int id = 20; id < 24; id++) cacheBitmap(renderer, rawImage(id));
        Bitmap first = cachedBitmaps(renderer).get(0);
        cacheBitmap(renderer, rawImage(24));
        List<Bitmap> cached = cachedBitmaps(renderer);

        assertEquals(4, cached.size());
        assertTrue(first.isRecycled());
        assertFalse(cached.get(cached.size() - 1).isRecycled());
    }

    @Test
    public void rendersSelectedAnimationFrameByComposingFramePatches() {
        TerminalEmulator emulator = emulator(1, 1, 10, 10);
        feed(emulator, "\033_Ga=t,i=30,f=32,s=2,v=1,c=1,r=1;/wAA/wAA//8=\033\\");
        feed(emulator, "\033_Ga=f,i=30,c=1,x=1,s=1,v=1,X=1;AP8A/w==\033\\");
        feed(emulator, "\033_Ga=a,i=30,c=2\033\\");
        feed(emulator, "\033_Ga=p,i=30,c=1,r=1\033\\");
        assertEquals(2, emulator.getKittyGraphicsImage(30).getAnimation().getCurrentFrameNumber());

        RecordingCanvas canvas = new RecordingCanvas();
        new KittyImageRenderer().draw(canvas, emulator, emulator.getKittyGraphicsPlacements(), 0, 1, 1, 10, 10, false);

        assertEquals("bitmap:" + Color.RED, canvas.operations.get(0));
        assertEquals(Color.GREEN, canvas.bitmaps.get(0).getPixel(1, 0));
    }

    private static TerminalEmulator emulator(int columns, int rows, int cellWidth, int cellHeight) {
        return new TerminalEmulator(new TerminalOutput() {
            @Override public void write(byte[] data, int offset, int count) { }
            @Override public void titleChanged(String oldTitle, String newTitle) { }
            @Override public void onCopyTextToClipboard(String text) { }
            @Override public void onPasteTextFromClipboard() { }
            @Override public void onBell() { }
            @Override public void onColorsChanged() { }
        }, columns, rows, cellWidth, cellHeight, 0, null);
    }

    private static void feed(TerminalEmulator emulator, String data) {
        byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
        emulator.append(bytes, bytes.length);
    }

    @SuppressWarnings("unchecked")
    private static List<Bitmap> cachedBitmaps(KittyImageRenderer renderer) throws Exception {
        Field cacheField = KittyImageRenderer.class.getDeclaredField("cache");
        cacheField.setAccessible(true);
        Map<Object, Object> cache = (Map<Object, Object>) cacheField.get(renderer);
        List<Bitmap> bitmaps = new ArrayList<>();
        Field bitmapField = Class.forName("com.termux.view.KittyImageRenderer$CachedBitmap").getDeclaredField("bitmap");
        bitmapField.setAccessible(true);
        for (Object value : cache.values()) bitmaps.add((Bitmap) bitmapField.get(value));
        return bitmaps;
    }

    private static KittyGraphicsImage rawImage(int id) throws Exception {
        Constructor<KittyGraphicsImage> constructor = KittyGraphicsImage.class.getDeclaredConstructor(Integer.class, Integer.class,
                KittyGraphicsCommand.Format.class, int.class, int.class, int.class, byte[].class, long.class);
        constructor.setAccessible(true);
        return constructor.newInstance(id, null, KittyGraphicsCommand.Format.RGBA, 1024, 1024, 1024 * 1024 * 4,
                new byte[1024 * 1024 * 4], (long) id);
    }

    private static void cacheBitmap(KittyImageRenderer renderer, KittyGraphicsImage image) throws Exception {
        Method bitmapFor = KittyImageRenderer.class.getDeclaredMethod("bitmapFor", KittyGraphicsImage.class);
        bitmapFor.setAccessible(true);
        bitmapFor.invoke(renderer, image);
    }

    private static final class RecordingCanvas extends Canvas {
        final List<String> operations = new ArrayList<>();
        final List<Rect> sources = new ArrayList<>();
        final List<RectF> destinations = new ArrayList<>();
        final List<RectF> clips = new ArrayList<>();
        final List<Bitmap> bitmaps = new ArrayList<>();

        @Override public int save() {
            return 1;
        }

        @Override public void restore() { }

        @Override public boolean clipRect(float left, float top, float right, float bottom) {
            clips.add(new RectF(left, top, right, bottom));
            return true;
        }

        @Override public void drawBitmap(Bitmap bitmap, Rect source, RectF destination, Paint paint) {
            bitmaps.add(bitmap);
            sources.add(new Rect(source));
            destinations.add(new RectF(destination));
            operations.add("bitmap:" + bitmap.getPixel(source.left, source.top));
        }

        @Override public void drawTextRun(char[] text, int index, int count, int contextIndex, int contextCount,
                                          float x, float y, boolean isRtl, Paint paint) {
            operations.add("text");
        }
    }
}
