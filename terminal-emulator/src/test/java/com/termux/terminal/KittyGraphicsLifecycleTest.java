package com.termux.terminal;

import java.util.List;

public class KittyGraphicsLifecycleTest extends TerminalTestCase {

    public void testScrollAndReverseIndexMoveAnchoredPlacements() {
        withTerminalSized(6, 5);
        place(1, 1, 2);

        enterString("\033[2;5r\033[5;1H\n");
        assertPlacement(1, 1, 1);

        enterString("\033[2;1H\033M");
        assertPlacement(1, 1, 2);
    }

    public void testScrollDownAndHorizontalMarginsOnlyMoveIntersectingPlacements() {
        withTerminalSized(6, 5);
        place(1, 0, 2);
        place(2, 2, 2);
        place(3, 2, 4);
        place(4, 0, 2, 2, 1);

        enterString("\033[?69h\033[2;5s\033[2;5r\033[1T");

        assertPlacement(1, 0, 2);
        assertPlacement(2, 2, 3);
        assertNoPlacement(3);
        assertNoPlacement(4);
    }

    public void testScrollUpRemovesPlacementsPartiallyOutsideVerticalMargins() {
        withTerminalSized(6, 5);
        place(1, 2, 0, 1, 2);
        place(2, 2, 3, 1, 2);
        place(3, 2, 2);

        enterString("\033[2;4r\033[1S");

        assertNoPlacement(1);
        assertNoPlacement(2);
        assertPlacement(3, 2, 1);
    }

    public void testInsertAndDeleteLinesMoveAndRemoveAnchoredPlacements() {
        withTerminalSized(6, 5);
        place(1, 1, 2);
        place(2, 1, 4);

        enterString("\033[2;1H\033[L");
        assertPlacement(1, 1, 3);
        assertNoPlacement(2);

        enterString("\033[4;1H\033[M");
        assertNoPlacement(1);
    }

    public void testEraseAndResizeRemoveAnchoredPlacementsOutsideChangedCells() {
        withTerminalSized(6, 5);
        place(1, 1, 1);
        place(2, 1, 4);

        enterString("\033[2J");
        assertNoPlacement(1);
        assertNoPlacement(2);

        place(3, 1, 4);
        resize(6, 4);
        assertNoPlacement(3);

        place(4, 4, 1, 2, 1);
        resize(5, 4);
        assertPlacement(4, 4, 1);
    }

    public void testResizePrunesInactiveAlternatePlacements() {
        KittyGraphicsManager manager = new KittyGraphicsManager(mOutput);
        manager.handleApc("Ga=T,f=24,s=1,v=1,i=1,c=1,r=1;AQID", 1, 4, 1, 1, true);

        manager.onResize(6, 4);

        assertEquals(0, manager.getPlacementsSnapshot(true).size());
    }

    public void testEraseCharactersRemovesIntersectingAnchoredPlacement() {
        withTerminalSized(6, 5);
        place(1, 2, 1);

        enterString("\033[2;3H\033[X");

        assertNoPlacement(1);
    }

    public void testBackAndForwardIndexMoveOnlyPlacementsInHorizontalMargins() {
        withTerminalSized(6, 5);
        place(1, 2, 1);
        place(2, 4, 1);
        place(3, 0, 1);

        enterString("\033[?69h\033[2;5s\033[2;2H\0336");
        assertPlacement(1, 3, 1);
        assertNoPlacement(2);
        assertPlacement(3, 0, 1);

        place(4, 2, 2);
        place(5, 1, 2);
        enterString("\033[3;5H\0339");
        assertPlacement(4, 1, 2);
        assertNoPlacement(5);
    }

    public void testInsertAndDeleteCharactersMoveAndRemoveAnchoredPlacements() {
        withTerminalSized(6, 5);
        place(1, 2, 1);
        place(2, 5, 1);

        enterString("\033[2;3H\033[@");
        assertPlacement(1, 3, 1);
        assertNoPlacement(2);

        place(3, 2, 2);
        place(4, 3, 2);
        enterString("\033[3;3H\033[P");
        assertNoPlacement(3);
        assertPlacement(4, 2, 2);
    }

    public void testInsertAndDeleteColumnsMoveAndRemoveAnchoredPlacements() {
        withTerminalSized(6, 5);
        place(1, 2, 1);
        place(2, 5, 1);

        enterString("\033[2;3H\033[1'}");
        assertPlacement(1, 3, 1);
        assertNoPlacement(2);

        place(3, 2, 2);
        place(4, 3, 2);
        enterString("\033[3;3H\033[1'~");
        assertNoPlacement(3);
        assertPlacement(4, 2, 2);
    }

    public void testInsertModeMovesAndRemovesAnchoredPlacements() {
        withTerminalSized(6, 5);
        place(1, 2, 1);
        place(2, 5, 1);

        enterString("\033[2;3H\033[4hX");

        assertPlacement(1, 3, 1);
        assertNoPlacement(2);
    }

    public void testAlternateScreenKeepsPlacementsIsolatedAndRisClearsBothScreens() {
        withTerminalSized(6, 5);
        place(1, 1, 1);

        enterString("\033[?1049h");
        assertEquals(0, placements().size());
        place(2, 1, 1);

        enterString("\033[?1049l");
        assertPlacement(1, 1, 1);
        assertNoPlacement(2);

        enterString("\033c");
        assertEquals(0, placements().size());
        enterString("\033[?1049h");
        assertEquals(0, placements().size());
    }

    public void testDeleteAllImagesRemovesPlacementsFromBothScreens() {
        withTerminalSized(6, 5);
        enterString("\033_Ga=T,i=7,f=32,s=1,v=1,C=1;AQIDBA==\033\\");

        enterString("\033[?1049h");
        enterString("\033_Ga=p,i=7,C=1\033\\");
        enterString("\033_Ga=d,d=A\033\\");
        assertTrue(placements().isEmpty());

        enterString("\033[?1049l");
        assertTrue(placements().isEmpty());
        assertNull(mTerminal.getKittyGraphicsImage(7));
    }

    public void testImageDataDeletesRemovePlacementsFromBothScreens() {
        withTerminalSized(6, 5);
        place(7, 1, 1);
        place(8, 2, 1);
        place(9, 3, 1);

        enterString("\033[?1049h");
        enterString("\033_Ga=p,i=7,C=1\033\\");
        enterString("\033_Ga=p,i=8,C=1\033\\");
        enterString("\033_Ga=p,i=9,C=1\033\\");

        enterString("\033_Ga=d,d=I,i=7\033\\");
        enterString("\033_Ga=d,d=R,x=8,y=9\033\\");
        assertTrue(placements().isEmpty());
        assertNull(mTerminal.getKittyGraphicsImage(7));
        assertNull(mTerminal.getKittyGraphicsImage(8));
        assertNull(mTerminal.getKittyGraphicsImage(9));

        enterString("\033[?1049l");
        assertTrue(placements().isEmpty());
    }

    private void place(int imageId, int column, int row) {
        place(imageId, column, row, 1, 1);
    }

    private void place(int imageId, int column, int row, int columns, int rows) {
        enterString("\033[" + (row + 1) + ";" + (column + 1) + "H");
        enterString("\033_Ga=T,f=24,s=1,v=1,i=" + imageId + ",c=" + columns + ",r=" + rows + ";AQID\033\\");
    }

    private List<KittyGraphicsPlacement> placements() {
        return mTerminal.getKittyGraphicsPlacements();
    }

    private void assertPlacement(int imageId, int column, int row) {
        for (KittyGraphicsPlacement placement : placements()) {
            if (placement.getImageId() == imageId) {
                assertEquals(column, placement.getColumn());
                assertEquals(row, placement.getRow());
                return;
            }
        }
        fail("Missing placement for image " + imageId);
    }

    private void assertNoPlacement(int imageId) {
        for (KittyGraphicsPlacement placement : placements()) {
            assertFalse("Unexpected placement for image " + imageId, placement.getImageId() == imageId);
        }
    }
}
