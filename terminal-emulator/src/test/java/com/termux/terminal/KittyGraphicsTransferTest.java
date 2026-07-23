package com.termux.terminal;

import junit.framework.TestCase;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

public class KittyGraphicsTransferTest extends TestCase {

    private TerminalTestCase.MockTerminalOutput output;
    private KittyGraphicsManager manager;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        output = new TerminalTestCase.MockTerminalOutput();
        manager = new KittyGraphicsManager(output);
    }

    public void testStoresRgbaImageAcrossBase64Chunks() {
        manager.handleApc("Ga=t,i=7,f=32,s=1,v=1,m=1;AQ");
        assertEquals("", output.getOutputAndClear());

        manager.handleApc("Gm=0;IDBA");

        KittyGraphicsImage image = manager.getImageForTest(7);
        assertNotNull(image);
        assertEquals(KittyGraphicsCommand.Format.RGBA, image.getFormat());
        assertEquals(1, image.getWidth());
        assertEquals(1, image.getHeight());
        assertTrue(Arrays.equals(new byte[] {1, 2, 3, 4}, image.getData()));
        byte[] returnedData = image.getData();
        returnedData[0] = 99;
        assertEquals(1, image.getData()[0]);
        assertEquals("\033_Gi=7;OK\033\\", output.getOutputAndClear());
    }

    public void testChafaImmediateDisplayUsesInitialCommandAfterChunks() {
        manager.handleApc("Ga=T,f=32,s=1,v=1,c=2,r=1,m=1,q=2", 3, 4, 10, 20, false);
        manager.handleApc("Gm=1;/wAA/w==", 3, 4, 10, 20, false);
        manager.handleApc("Gm=0", 3, 4, 10, 20, false);

        KittyGraphicsImage image = manager.getImageForTest(1);
        assertNotNull(image);
        assertEquals(1, manager.getPlacementsSnapshot(false).size());
        KittyGraphicsPlacement placement = manager.getPlacementsSnapshot(false).get(0);
        assertEquals(1, placement.getImageId());
        assertEquals(3, placement.getColumn());
        assertEquals(4, placement.getRow());
        assertEquals(2, placement.getColumns());
        assertEquals(1, placement.getRows());
        assertEquals("", output.getOutputAndClear());
    }

    public void testStoresCompressedRgbImage() throws IOException {
        byte[] rgb = new byte[] {10, 20, 30, 40, 50, 60};
        manager.handleApc("Ga=t,i=8,f=24,s=2,v=1,o=z;" + base64(deflate(rgb)));

        KittyGraphicsImage image = manager.getImageForTest(8);
        assertNotNull(image);
        assertEquals(KittyGraphicsCommand.Format.RGB, image.getFormat());
        assertTrue(Arrays.equals(rgb, image.getData()));
        assertEquals("\033_Gi=8;OK\033\\", output.getOutputAndClear());
    }

    public void testStoresPngWithMetadataReadFromIhdr() {
        byte[] png = png(2, 3, 8, 6);
        manager.handleApc("Ga=T,i=9,f=100;" + base64(png));

        KittyGraphicsImage image = manager.getImageForTest(9);
        assertNotNull(image);
        assertEquals(KittyGraphicsCommand.Format.PNG, image.getFormat());
        assertEquals(2, image.getWidth());
        assertEquals(3, image.getHeight());
        assertTrue(Arrays.equals(png, image.getData()));
        assertEquals("\033_Gi=9;OK\033\\", output.getOutputAndClear());
    }

    public void testRejectsInvalidPayloadFormatDepthAndSize() {
        assertError("Ga=t,i=10,f=32,s=1,v=1;!");
        assertError("Ga=t,i=11,f=24,s=1,v=1;AQI=");
        assertError("Ga=t,i=12,f=100;" + base64(png(1, 1, 3, 6)));
        assertError("Ga=t,i=13,f=32,s=4096,v=4096;");
        assertNull(manager.getImageForTest(10));
        assertNull(manager.getImageForTest(11));
        assertNull(manager.getImageForTest(12));
        assertNull(manager.getImageForTest(13));
    }

    public void testRejectsTruncatedPngChunkStream() {
        byte[] validPng = png(1, 1, 8, 6);
        byte[] truncatedPng = Arrays.copyOf(validPng, validPng.length - 1);

        assertError("Ga=t,i=18,f=100;" + base64(truncatedPng));

        assertNull(manager.getImageForTest(18));
    }

    public void testRejectsPngWithInvalidChunkCrc() {
        byte[] invalidCrcPng = png(1, 1, 8, 6);
        invalidCrcPng[29] ^= 1;

        assertError("Ga=t,i=19,f=100;" + base64(invalidCrcPng));

        assertNull(manager.getImageForTest(19));
    }

    public void testRejectsPngWithTruncatedIdatZlibStream() {
        byte[] truncatedIdatPng = pngWithIdat(1, 1, 8, 6, new byte[] {120, (byte) 156, 99});

        assertError("Ga=t,i=20,f=100;" + base64(truncatedIdatPng));

        assertNull(manager.getImageForTest(20));
    }

    public void testRejectsPngWithInvalidScanlineFilter() {
        byte[] invalidRasterPng = pngWithIdat(1, 1, 8, 6, deflateUnchecked(new byte[] {5, 0, 0, 0, 0}));

        assertError("Ga=t,i=21,f=100;" + base64(invalidRasterPng));

        assertNull(manager.getImageForTest(21));
    }

    public void testStoresAdam7Png() {
        byte[] adam7Png = pngWithIdat(5, 5, 8, 6, deflateUnchecked(adam7Raster(5, 5, 4)), 1);

        manager.handleApc("Ga=t,i=22,f=100;" + base64(adam7Png));

        KittyGraphicsImage image = manager.getImageForTest(22);
        assertNotNull(image);
        assertEquals(5, image.getWidth());
        assertEquals(5, image.getHeight());
        assertEquals("\033_Gi=22;OK\033\\", output.getOutputAndClear());
    }

    public void testReplacesImageAndAllocatesOmittedImageId() {
        manager.handleApc("Ga=t,i=14,f=32,s=1,v=1;AQIDBA==");
        output.getOutputAndClear();
        manager.handleApc("Ga=t,i=14,f=32,s=1,v=1;BQYHCA==");
        assertTrue(Arrays.equals(new byte[] {5, 6, 7, 8}, manager.getImageForTest(14).getData()));
        assertEquals("\033_Gi=14;OK\033\\", output.getOutputAndClear());

        manager.handleApc("Ga=t,f=32,s=1,v=1;CQoLDA==");
        assertNotNull(manager.getImageForTest(1));
        assertEquals("\033_Gi=1;OK\033\\", output.getOutputAndClear());
    }

    public void testQuietControlsRepliesAndQueryAllocatesImageId() {
        manager.handleApc("Ga=t,q=1,i=15,f=32,s=1,v=1;AQIDBA==");
        assertEquals("", output.getOutputAndClear());
        manager.handleApc("Ga=t,q=1,i=16,f=32,s=1,v=1;!");
        assertEquals("\033_Gi=16;EINVAL\033\\", output.getOutputAndClear());
        manager.handleApc("Ga=t,q=2,i=17,f=32,s=1,v=1;!");
        assertEquals("", output.getOutputAndClear());

        manager.handleApc("Ga=q;");
        assertEquals("\033_Gi=1;OK\033\\", output.getOutputAndClear());
    }

    public void testRejectsTransferWhenPendingAndStoredImagesReachQuota() {
        for (int imageId = 1; imageId <= KittyGraphicsCommand.MAX_IMAGES; imageId++) {
            manager.handleApc("Ga=t,i=" + imageId + ",f=32,s=1,v=1,m=1;");
        }

        manager.handleApc("Ga=t,i=257,f=32,s=1,v=1;AQIDBA==");

        assertEquals("\033_Gi=257;ENOSPC\033\\", output.getOutputAndClear());
        assertNull(manager.getImageForTest(257));
    }

    public void testRejectsCumulativeDecodedImagesWhenSessionBudgetIsFull() {
        manager = new KittyGraphicsManager(output, 6, 64);
        manager.handleApc("Ga=t,i=1,f=24,s=1,v=1;AQID");
        manager.handleApc("Ga=t,i=2,f=24,s=1,v=1;BAUG");
        output.getOutputAndClear();

        manager.handleApc("Ga=t,i=3,f=24,s=1,v=1;BwgJ");

        assertEquals("\033_Gi=3;ENOSPC\033\\", output.getOutputAndClear());
        assertNull(manager.getImageForTest(3));
    }

    public void testRejectsCumulativePendingTransfersWhenSessionBudgetIsFull() {
        manager = new KittyGraphicsManager(output, 64, 6);
        manager.handleApc("Ga=t,i=1,f=24,s=1,v=1,m=1;AQID");

        manager.handleApc("Ga=t,i=2,f=24,s=1,v=1,m=1;BAUG");

        assertEquals("\033_Gi=2;ENOSPC\033\\", output.getOutputAndClear());
        assertNull(manager.getImageForTest(2));
    }

    public void testAnimationFramesSelectComposeControlAndDelete() {
        manager.handleApc("Ga=t,i=30,f=32,s=2,v=1;/wAA/wAA//8=");
        output.getOutputAndClear();

        // Frame two starts from root frame, then replaces its second pixel.
        manager.handleApc("Ga=f,i=30,c=1,x=1,s=1,v=1,X=1;AP8A/w==");
        assertEquals("\033_Gi=30;OK\033\\", output.getOutputAndClear());
        manager.handleApc("Ga=a,i=30,c=2;");

        KittyGraphicsImage selected = manager.getImageForTest(30);
        assertEquals(2, selected.getAnimation().getCurrentFrameNumber());
        assertEquals(2, selected.getAnimation().getFrames().size());
        assertEquals(1, selected.getAnimation().getFrames().get(1).getBaseFrameNumber());
        assertEquals(1, selected.getAnimation().getFrames().get(1).getWidth());
        assertEquals(1, selected.getAnimation().getFrames().get(1).getX());

        manager.handleApc("Ga=a,i=30,s=3,v=2;");
        assertEquals(KittyGraphicsAnimation.State.PLAYING, manager.getImageForTest(30).getAnimation().getState());
        manager.handleApc("Ga=d,i=30,d=f;");
        assertEquals(0, manager.getImageForTest(30).getAnimation().getFrames().size());
    }

    private void assertError(String apc) {
        manager.handleApc(apc);
        int idStart = apc.indexOf("i=");
        int idEnd = apc.indexOf(',', idStart);
        if (idEnd == -1) idEnd = apc.indexOf(';', idStart);
        assertEquals("\033_G" + apc.substring(idStart, idEnd) + ";EINVAL\033\\",
                output.getOutputAndClear());
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static byte[] deflate(byte[] bytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        DeflaterOutputStream deflater = new DeflaterOutputStream(output);
        deflater.write(bytes);
        deflater.close();
        return output.toByteArray();
    }

    private static byte[] png(int width, int height, int bitDepth, int colorType) {
        return pngWithIdat(width, height, bitDepth, colorType, deflateUnchecked(pngRaster(width, height, bitDepth, colorType)));
    }

    private static byte[] pngWithIdat(int width, int height, int bitDepth, int colorType, byte[] idat) {
        return pngWithIdat(width, height, bitDepth, colorType, idat, 0);
    }

    private static byte[] pngWithIdat(int width, int height, int bitDepth, int colorType, byte[] idat, int interlace) {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        png.write(new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10}, 0, 8);
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        writeInt(header, width);
        writeInt(header, height);
        header.write(bitDepth);
        header.write(colorType);
        header.write(0);
        header.write(0);
        header.write(interlace);
        writeChunk(png, "IHDR", header.toByteArray());
        writeChunk(png, "IDAT", idat);
        writeChunk(png, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static void writeChunk(ByteArrayOutputStream png, String type, byte[] chunkData) {
        byte[] chunkType = type.getBytes();
        writeInt(png, chunkData.length);
        png.write(chunkType, 0, chunkType.length);
        png.write(chunkData, 0, chunkData.length);
        CRC32 crc = new CRC32();
        crc.update(chunkType);
        crc.update(chunkData);
        writeInt(png, (int) crc.getValue());
    }

    private static void writeInt(ByteArrayOutputStream output, int value) {
        output.write(value >>> 24);
        output.write(value >>> 16);
        output.write(value >>> 8);
        output.write(value);
    }

    private static byte[] deflateUnchecked(byte[] bytes) {
        try {
            return deflate(bytes);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] pngRaster(int width, int height, int bitDepth, int colorType) {
        int samplesPerPixel = colorType == 6 ? 4 : colorType == 4 ? 2 : colorType == 2 ? 3 : 1;
        int rowLength = (width * samplesPerPixel * bitDepth + 7) / 8;
        return new byte[height * (rowLength + 1)];
    }

    private static byte[] adam7Raster(int width, int height, int bytesPerPixel) {
        int[][] passes = {{0, 0, 8, 8}, {4, 0, 8, 8}, {0, 4, 4, 8}, {2, 0, 4, 4},
                {0, 2, 2, 4}, {1, 0, 2, 2}, {0, 1, 1, 2}};
        ByteArrayOutputStream raster = new ByteArrayOutputStream();
        for (int[] pass : passes) {
            int passWidth = adam7Dimension(width, pass[0], pass[2]);
            int passHeight = adam7Dimension(height, pass[1], pass[3]);
            for (int row = 0; row < passHeight; row++) {
                raster.write(0);
                raster.write(new byte[passWidth * bytesPerPixel], 0, passWidth * bytesPerPixel);
            }
        }
        return raster.toByteArray();
    }

    private static int adam7Dimension(int dimension, int start, int step) {
        return dimension <= start ? 0 : (dimension - start + step - 1) / step;
    }
}
