package com.termux.terminal;

import java.util.Base64;

public class KittyGraphicsApcTest extends TerminalTestCase {

    public void testQueryReplyWhenTerminatorIsSplitAcrossFeeds() {
        withTerminalSized(2, 2).enterString("\033_Gi=31,a=q;ignored-payload");
        enterString("\033");
        assertEquals("", mOutput.getOutputAndClear());

        assertEnteringStringGivesResponse("\\", "\033_Gi=31;OK\033\\");
    }

    public void testInvalidControlDataRepliesWithError() {
        withTerminalSized(2, 2);

        assertEnteringStringGivesResponse("\033_Gi=31,a=x;\033\\", "\033_Gi=31;EINVAL\033\\");
    }

    public void testQuietTwoSuppressesParseErrorReply() {
        withTerminalSized(2, 2);

        assertEnteringStringGivesResponse("\033_Gi=31,q=2,a=x;\033\\", "");
    }

    public void testQuietTwoSuppressesQueryReply() {
        withTerminalSized(2, 2);

        assertEnteringStringGivesResponse("\033_Gi=31,q=2,a=q;\033\\", "");
    }

    public void testNonGraphicsApcIsIgnored() {
        withTerminalSized(2, 2);

        assertEnteringStringGivesResponse("\033_hello\033\\", "");
    }

    public void testMaximumLengthControlDataReachesManager() {
        StringBuilder controlData = new StringBuilder(KittyGraphicsCommand.MAX_CONTROL_DATA_LENGTH);
        for (int i = 0; i < KittyGraphicsCommand.MAX_CONTROL_DATA_LENGTH; i++) controlData.append('a');

        withTerminalSized(2, 2);
        assertEnteringStringGivesResponse("\033_G" + controlData + "\033\\", "\033_G;EINVAL\033\\");
    }

    public void testOneByteOverControlDataIsDiscardedAndTerminalRecovers() {
        StringBuilder controlData = new StringBuilder(KittyGraphicsCommand.MAX_CONTROL_DATA_LENGTH + 1);
        for (int i = 0; i <= KittyGraphicsCommand.MAX_CONTROL_DATA_LENGTH; i++) controlData.append('a');

        withTerminalSized(2, 2)
            .enterString("\033_G" + controlData + "\033\\X")
            .assertLinesAre("X ", "  ");
    }

    public void testMultiChunkDirectRgbaPayloadLargerThanControlDataLimitIsAccepted() {
        byte[] rgba = new byte[1025 * 4];
        String payload = Base64.getEncoder().encodeToString(rgba);
        int split = 4096;

        withTerminalSized(2, 2);
        enterString("\033_Ga=t,i=31,f=32,s=1025,v=1,m=1;" + payload.substring(0, split) + "\033\\");
        assertEnteringStringGivesResponse("\033_Gm=0;" + payload.substring(split) + "\033\\", "\033_Gi=31;OK\033\\");

        KittyGraphicsImage image = mTerminal.getKittyGraphicsImage(31);
        assertNotNull(image);
        assertEquals(1025 * 4, image.getData().length);
    }
}
