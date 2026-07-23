package com.termux.terminal;

import java.util.List;
import java.util.Base64;

public class KittyGraphicsPlacementTest extends TerminalTestCase {

    public void testTransmitAndDisplayRecordsResolvedPlacement() {
        withTerminalSized(10, 10).placeCursorAndAssert(2, 3);

        enterString("\033_Ga=T,i=7,p=9,f=32,s=20,v=30,x=1,y=2,w=10,h=11,X=4,Y=5,c=2,r=3,z=-1,C=1;" + rgba(20, 30) + "\033\\");

        List<KittyGraphicsPlacement> placements = mTerminal.getKittyGraphicsPlacements();
        assertEquals(1, placements.size());
        KittyGraphicsPlacement placement = placements.get(0);
        assertEquals(7, placement.getImageId());
        assertEquals(9, placement.getId().intValue());
        assertEquals(3, placement.getColumn());
        assertEquals(2, placement.getRow());
        assertEquals(2, placement.getColumns());
        assertEquals(3, placement.getRows());
        assertEquals(26, placement.getWidthPixels());
        assertEquals(45, placement.getHeightPixels());
        assertEquals(1, placement.getCropX());
        assertEquals(2, placement.getCropY());
        assertEquals(10, placement.getCropWidth());
        assertEquals(11, placement.getCropHeight());
        assertEquals(4, placement.getOffsetX());
        assertEquals(5, placement.getOffsetY());
        assertEquals(-1, placement.getZIndex());
        assertFalse(placement.isVirtual());
        assertFalse(placement.usesUnicodePlaceholder());
        assertCursorAt(2, 3);
    }

    public void testDisplayMovesCursorUnlessCIsSet() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=t,i=7,f=32,s=20,v=30;" + rgba(20, 30) + "\033\\");
        mOutput.getOutputAndClear();
        placeCursorAndAssert(1, 2);

        enterString("\033_Ga=p,i=7,p=8,c=2,r=3,C=1\033\\");
        assertCursorAt(1, 2);
        KittyGraphicsPlacement first = mTerminal.getKittyGraphicsPlacements().get(0);
        assertEquals(26, first.getWidthPixels());
        assertEquals(45, first.getHeightPixels());

        enterString("\033_Ga=p,i=7,p=10,c=2,r=3,C=0\033\\");
        assertCursorAt(4, 4);
        assertEquals(2, mTerminal.getKittyGraphicsPlacements().size());
    }

    public void testDuplicateImageAndPlacementIdReplacesPlacement() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1,C=1;AQIDBA==\033\\");
        placeCursorAndAssert(3, 4);

        enterString("\033_Ga=p,i=7,p=1,C=1\033\\");

        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertEquals(4, mTerminal.getKittyGraphicsPlacements().get(0).getColumn());
        assertEquals(3, mTerminal.getKittyGraphicsPlacements().get(0).getRow());
    }

    public void testUnicodePlaceholderPlacementIsVirtualAndDoesNotMoveCursor() {
        withTerminalSized(10, 10).placeCursorAndAssert(1, 2);

        enterString("\033_Ga=T,i=7,f=32,s=20,v=30,c=2,r=3,C=1,U=1;" + rgba(20, 30) + "\033\\");

        KittyGraphicsPlacement placement = mTerminal.getKittyGraphicsPlacements().get(0);
        assertTrue(placement.isVirtual());
        assertTrue(placement.usesUnicodePlaceholder());
        assertCursorAt(1, 2);
    }

    public void testDefaultPixelDimensionsAndSnapshotAreImmutable() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,f=32,s=20,v=30;" + rgba(20, 30) + "\033\\");

        List<KittyGraphicsPlacement> placements = mTerminal.getKittyGraphicsPlacements();
        KittyGraphicsPlacement placement = placements.get(0);
        assertEquals(20, placement.getWidthPixels());
        assertEquals(30, placement.getHeightPixels());
        assertEquals(2, placement.getColumns());
        assertEquals(2, placement.getRows());
        try {
            placements.clear();
            fail("Placement snapshot must be immutable");
        } catch (UnsupportedOperationException expected) {
        }
    }

    public void testDeleteSelectorsRemovePlacementAndImageData() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=9,f=32,s=1,v=1,c=2,r=2,C=1;AQIDBA==\033\\");
        placeCursorAndAssert(3, 3);
        enterString("\033_Ga=T,i=8,p=10,f=32,s=1,v=1,C=1;AQIDBA==\033\\");
        assertEquals(2, mTerminal.getKittyGraphicsPlacements().size());

        enterString("\033_Ga=d,d=p,x=1,y=1\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertEquals(8, mTerminal.getKittyGraphicsPlacements().get(0).getImageId());

        placeCursorAndAssert(0, 0);
        enterString("\033_Ga=p,i=7,p=11,c=2,r=2,C=1\033\\");
        assertEquals(2, mTerminal.getKittyGraphicsPlacements().size());
        enterString("\033_Ga=d,d=P,x=1,y=1\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        enterString("\033_Ga=p,i=7,p=12\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());

        enterString("\033_Ga=d,d=I,i=8\033\\");
        assertTrue(mTerminal.getKittyGraphicsPlacements().isEmpty());
        enterString("\033_Ga=p,i=8,p=11\033\\");
        assertTrue(mTerminal.getKittyGraphicsPlacements().isEmpty());
    }

    public void testDataDeletionRemovesEveryPlacementForDeletedImage() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1;AQIDBA==\033\\");
        enterString("\033_Ga=p,i=7,p=2\033\\");
        enterString("\033_Ga=T,i=8,p=3,f=32,s=1,v=1;AQIDBA==\033\\");

        enterString("\033_Ga=d,d=P,x=0,y=0\033\\");

        assertEquals(2, mTerminal.getKittyGraphicsPlacements().size());
        enterString("\033_Ga=d,d=P,x=1,y=1\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertEquals(8, mTerminal.getKittyGraphicsPlacements().get(0).getImageId());
    }

    public void testImageIdRangeSelectorsDeletePlacementsAndData() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1;AQIDBA==\033\\");
        enterString("\033_Ga=p,i=7,p=2\033\\");
        enterString("\033_Ga=T,i=8,p=3,f=32,s=1,v=1;AQIDBA==\033\\");
        enterString("\033_Ga=T,i=9,p=4,f=32,s=1,v=1;AQIDBA==\033\\");

        enterString("\033_Ga=d,d=r,x=7,y=8\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertEquals(9, mTerminal.getKittyGraphicsPlacements().get(0).getImageId());
        enterString("\033_Ga=p,i=7,p=5\033\\");
        assertEquals(2, mTerminal.getKittyGraphicsPlacements().size());

        enterString("\033_Ga=d,d=R,x=7,y=8\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertEquals(9, mTerminal.getKittyGraphicsPlacements().get(0).getImageId());
        enterString("\033_Ga=p,i=7,p=6\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
    }

    public void testFrameDeleteSelectorsDeleteSupportedAnimationFrames() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1;AQIDBA==\033\\");
        mOutput.getOutputAndClear();

        enterString("\033_Ga=f,i=7,c=1,s=1,v=1;AQIDBA==\033\\");
        assertEquals("\033_Gi=7;OK\033\\", mOutput.getOutputAndClear());
        assertEquals(2, mTerminal.getKittyGraphicsImage(7).getAnimation().getFrames().size());
        assertEnteringStringGivesResponse("\033_Ga=d,d=f,i=7\033\\", "");
        assertEquals(0, mTerminal.getKittyGraphicsImage(7).getAnimation().getFrames().size());

        enterString("\033_Ga=f,i=7,c=1,s=1,v=1;AQIDBA==\033\\");
        assertEquals("\033_Gi=7;OK\033\\", mOutput.getOutputAndClear());
        assertEquals(1, mTerminal.getKittyGraphicsImage(7).getAnimation().getFrames().size());
        assertEnteringStringGivesResponse("\033_Ga=d,d=F,i=7\033\\", "");
        assertEquals(0, mTerminal.getKittyGraphicsImage(7).getAnimation().getFrames().size());
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
    }

    public void testCursorAndZIndexSelectorsUsePlacementCellIntersection() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1,c=2,r=2,z=5,C=1;AQIDBA==\033\\");
        placeCursorAndAssert(1, 1);

        enterString("\033_Ga=d,d=c\033\\");
        assertTrue(mTerminal.getKittyGraphicsPlacements().isEmpty());

        placeCursorAndAssert(0, 0);
        enterString("\033_Ga=p,i=7,p=2,c=2,r=2,z=5,C=1\033\\");
        enterString("\033_Ga=d,d=q,x=1,y=1,z=5\033\\");
        assertTrue(mTerminal.getKittyGraphicsPlacements().isEmpty());
    }

    public void testImageSelectorsHonorPlacementIdAndAllSelectorsKeepVirtualPlacements() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1,C=1;AQIDBA==\033\\");
        enterString("\033_Ga=p,i=7,p=2,C=1\033\\");
        enterString("\033_Ga=d,d=i,i=7,p=1\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertEquals(2, mTerminal.getKittyGraphicsPlacements().get(0).getId().intValue());

        enterString("\033_Ga=T,i=8,I=77,p=3,f=32,s=1,v=1,C=1;AQIDBA==\033\\");
        enterString("\033_Ga=p,I=77,p=4,C=1\033\\");
        enterString("\033_Ga=d,d=n,I=77,p=3\033\\");
        assertEquals(2, mTerminal.getKittyGraphicsPlacements().size());
        assertEquals(7, mTerminal.getKittyGraphicsPlacements().get(0).getImageId());
        assertEquals(8, mTerminal.getKittyGraphicsPlacements().get(1).getImageId());

        enterString("\033_Ga=d,d=I,i=7,p=99\033\\");
        assertEquals(2, mTerminal.getKittyGraphicsPlacements().size());
        enterString("\033_Ga=d,d=I,i=7,p=2\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertEquals(8, mTerminal.getKittyGraphicsPlacements().get(0).getImageId());
        enterString("\033_Ga=d,d=N,I=77,p=99\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        enterString("\033_Ga=d,d=N,I=77,p=4\033\\");
        assertTrue(mTerminal.getKittyGraphicsPlacements().isEmpty());

        enterString("\033_Ga=T,i=9,p=5,f=32,s=1,v=1,U=1,C=1;AQIDBA==\033\\");
        enterString("\033_Ga=d,d=a\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertTrue(mTerminal.getKittyGraphicsPlacements().get(0).isVirtual());
        enterString("\033_Ga=d,d=A\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertTrue(mTerminal.getKittyGraphicsPlacements().get(0).isVirtual());
    }

    public void testUppercaseImageSelectorsWithPlacementIdKeepReferencedImageData() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1,C=1;AQIDBA==\033\\");
        enterString("\033_Ga=p,i=7,p=2,C=1\033\\");
        enterString("\033_Ga=d,d=I,i=7,p=1\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        enterString("\033_Ga=p,i=7,p=3,C=1\033\\");
        assertEquals(2, mTerminal.getKittyGraphicsPlacements().size());

        enterString("\033_Ga=T,i=8,I=77,p=1,f=32,s=1,v=1,C=1;AQIDBA==\033\\");
        enterString("\033_Ga=p,I=77,p=2,C=1\033\\");
        enterString("\033_Ga=d,d=N,I=77,p=1\033\\");
        assertEquals(3, mTerminal.getKittyGraphicsPlacements().size());
        enterString("\033_Ga=p,I=77,p=3,C=1\033\\");
        assertEquals(4, mTerminal.getKittyGraphicsPlacements().size());
    }

    public void testPhysicalLocationSelectorsIgnoreVirtualPlacementsAndUseRectangleIntersection() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1,c=2,r=2,z=5,C=1;AQIDBA==\033\\");
        enterString("\033_Ga=T,i=8,p=1,f=32,s=1,v=1,U=1,C=1;AQIDBA==\033\\");

        enterString("\033_Ga=d,d=x,x=1\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertTrue(mTerminal.getKittyGraphicsPlacements().get(0).isVirtual());

        enterString("\033_Ga=p,i=7,p=2,c=2,r=2,z=5,C=1\033\\");
        enterString("\033_Ga=d,d=y,y=1\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());

        enterString("\033_Ga=p,i=7,p=3,c=2,r=2,z=5,C=1\033\\");
        enterString("\033_Ga=d,d=z,z=5\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());

        enterString("\033_Ga=p,i=7,p=4,c=2,r=2,z=5,C=1\033\\");
        enterString("\033_Ga=d,d=p,x=1,y=1\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());

        enterString("\033_Ga=p,i=7,p=5,c=2,r=2,z=5,C=1\033\\");
        enterString("\033_Ga=d,d=q,x=1,y=1,z=5\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());

        enterString("\033_Ga=p,i=7,p=6,c=2,r=2,z=5,C=1\033\\");
        enterString("\033_Ga=d,d=c\033\\");
        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertTrue(mTerminal.getKittyGraphicsPlacements().get(0).isVirtual());
    }

    public void testUppercasePhysicalSelectorsPreserveSharedImageUntilLastPlacement() {
        String[] selectors = {"C", "P", "Q", "X", "Y", "Z"};
        String[] firstTargets = {"", ",x=0,y=0", ",x=0,y=0,z=5", ",x=0", ",y=0", ",z=5"};
        String[] secondTargets = {"", ",x=3,y=3", ",x=3,y=3,z=6", ",x=3", ",y=3", ",z=6"};

        for (int index = 0; index < selectors.length; index++) {
            withTerminalSized(10, 10);
            enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1,c=2,r=2,z=5,C=1;AQIDBA==\033\\");
            placeCursorAndAssert(3, 3);
            enterString("\033_Ga=p,i=7,p=2,c=2,r=2,z=6,C=1\033\\");
            placeCursorAndAssert(0, 0);

            enterString("\033_Ga=d,d=" + selectors[index] + firstTargets[index] + "\033\\");
            assertEquals(selectors[index], 1, mTerminal.getKittyGraphicsPlacements().size());
            placeCursorAndAssert(3, 3);
            enterString("\033_Ga=p,i=7,p=3,c=2,r=2,z=6,C=1\033\\");
            assertEquals(selectors[index], 2, mTerminal.getKittyGraphicsPlacements().size());

            enterString("\033_Ga=d,d=" + selectors[index] + secondTargets[index] + "\033\\");
            assertEquals(selectors[index], 0, mTerminal.getKittyGraphicsPlacements().size());
            enterString("\033_Ga=p,i=7,p=4,C=1\033\\");
            assertEquals(selectors[index], 0, mTerminal.getKittyGraphicsPlacements().size());
        }
    }

    public void testInvalidDuplicatePlacementReplacementPreservesExistingPlacement() {
        withTerminalSized(10, 10);
        enterString("\033_Ga=T,i=7,p=1,f=32,s=1,v=1,C=1;AQIDBA==\033\\");
        placeCursorAndAssert(2, 3);

        enterString("\033_Ga=p,i=7,p=1,x=1,C=1\033\\");

        assertEquals(1, mTerminal.getKittyGraphicsPlacements().size());
        assertEquals(0, mTerminal.getKittyGraphicsPlacements().get(0).getColumn());
        assertEquals(0, mTerminal.getKittyGraphicsPlacements().get(0).getRow());
    }

    private static String rgba(int width, int height) {
        return Base64.getEncoder().encodeToString(new byte[width * height * 4]);
    }
}
