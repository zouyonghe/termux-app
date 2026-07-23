package com.termux.terminal;

import junit.framework.TestCase;

public class KittyGraphicsCommandTest extends TestCase {

    public void testDefaultsDescribeDirectRgbaTransmission() {
        KittyGraphicsCommand command = KittyGraphicsCommand.parse("");

        assertEquals(KittyGraphicsCommand.Action.TRANSMIT, command.getAction());
        assertEquals(KittyGraphicsCommand.Format.RGBA, command.getImage().getFormat());
        assertEquals(KittyGraphicsCommand.TransmissionMedium.DIRECT, command.getTransmissionMedium());
        assertEquals(0, command.getQuiet());
        assertFalse(command.hasMoreChunks());
        assertNull(command.getImage().getId());
        assertNull(command.getPlacement().getId());
    }

    public void testParsesImagePlacementAndUnicodePlaceholderControls() {
        KittyGraphicsCommand command = KittyGraphicsCommand.parse(
                "a=T,f=24,t=d,o=z,q=2,m=1,i=7,I=9,s=640,v=480,S=1024,p=3,x=4,y=5,w=6,h=7,X=8,Y=9,c=10,r=11,z=-12,C=1,U=1");

        assertEquals(KittyGraphicsCommand.Action.TRANSMIT_AND_DISPLAY, command.getAction());
        assertEquals(KittyGraphicsCommand.Format.RGB, command.getImage().getFormat());
        assertEquals(KittyGraphicsCommand.TransmissionMedium.DIRECT, command.getTransmissionMedium());
        assertTrue(command.isCompressed());
        assertEquals(2, command.getQuiet());
        assertTrue(command.hasMoreChunks());

        KittyGraphicsImage image = command.getImage();
        assertEquals(Integer.valueOf(7), image.getId());
        assertEquals(Integer.valueOf(9), image.getNumber());
        assertEquals(640, image.getWidth());
        assertEquals(480, image.getHeight());
        assertEquals(1024, image.getDataSize());

        KittyGraphicsPlacement placement = command.getPlacement();
        assertEquals(Integer.valueOf(3), placement.getId());
        assertEquals(4, placement.getCropX());
        assertEquals(5, placement.getCropY());
        assertEquals(6, placement.getCropWidth());
        assertEquals(7, placement.getCropHeight());
        assertEquals(8, placement.getOffsetX());
        assertEquals(9, placement.getOffsetY());
        assertEquals(10, placement.getColumns());
        assertEquals(11, placement.getRows());
        assertEquals(-12, placement.getZIndex());
        assertFalse(placement.shouldMoveCursor());
        assertTrue(placement.usesUnicodePlaceholder());
    }

    public void testParsesDeleteSelector() {
        KittyGraphicsCommand command = KittyGraphicsCommand.parse("a=d,d=a");

        assertEquals(KittyGraphicsCommand.Action.DELETE, command.getAction());
        assertEquals(KittyGraphicsCommand.DeleteSelector.ALL_VISIBLE, command.getDeleteSelector());
        assertFalse(command.shouldDeleteData());

        command = KittyGraphicsCommand.parse("a=d,d=A");
        assertEquals(KittyGraphicsCommand.DeleteSelector.ALL_IMAGES, command.getDeleteSelector());
        assertTrue(command.shouldDeleteData());

        command = KittyGraphicsCommand.parse("a=d,d=Z,z=-1");
        assertEquals(KittyGraphicsCommand.DeleteSelector.Z_INDEX_AND_DATA, command.getDeleteSelector());
        assertTrue(command.shouldDeleteData());
        assertInvalid("a=d,d=invalid");
    }

    public void testRejectsInvalidControlData() {
        assertInvalid("a=invalid");
        assertInvalid("f=99");
        assertInvalid("q=3");
        assertInvalid("m=2");
        assertInvalid("i=0");
        assertInvalid("w=-1");
        assertInvalid("C=2");
        assertInvalid("unknown=value");
        assertInvalid("i=1,i=2");
        assertInvalid("i=not-a-number");
    }

    public void testResourceLimitsAreConservative() {
        assertTrue(KittyGraphicsCommand.MAX_CONTROL_DATA_LENGTH >= 1024);
        assertTrue(KittyGraphicsCommand.MAX_IMAGE_DIMENSION >= 1024);
        assertTrue(KittyGraphicsCommand.MAX_IMAGE_BYTES >= 1024 * 1024);
        assertTrue(KittyGraphicsCommand.MAX_IMAGES >= 64);
        assertTrue(KittyGraphicsCommand.MAX_PLACEMENTS >= 64);
    }

    private void assertInvalid(String controlData) {
        try {
            KittyGraphicsCommand.parse(controlData);
            fail("Expected invalid control data: " + controlData);
        } catch (IllegalArgumentException expected) {
        }
    }
}
