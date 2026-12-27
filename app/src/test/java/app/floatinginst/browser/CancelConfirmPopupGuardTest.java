package com.pally.floatinginst;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CancelConfirmPopupGuardTest {
    @Test public void cancelledContinuationConfirmationBlocksRelatedPopupsThenExpires() {
        CancelConfirmPopupGuard guard = new CancelConfirmPopupGuard();
        guard.noteCancelledConfirmation("يرجى التأكيد للمتابعة", 1_000L);

        assertTrue(guard.shouldBlockPopup(1_100L));
        assertTrue(guard.shouldBlockPopup(2_000L));
        assertFalse(guard.shouldBlockPopup(3_501L));
    }

    @Test public void guardExpiresInsteadOfBlockingLaterIntentionalPopups() {
        CancelConfirmPopupGuard guard = new CancelConfirmPopupGuard();
        guard.noteCancelledConfirmation("Please confirm to continue", 1_000L);

        assertFalse(guard.shouldBlockPopup(3_501L));
        assertFalse(guard.shouldBlockPopup(3_502L));
    }

    @Test public void unrelatedConfirmationDoesNotArmGuard() {
        CancelConfirmPopupGuard guard = new CancelConfirmPopupGuard();
        guard.noteCancelledConfirmation("Do you want to leave this page?", 1_000L);

        assertFalse(guard.shouldBlockPopup(1_100L));
    }

    @Test public void recognizesEnglishAndArabicContinuePromptsOnly() {
        assertTrue(CancelConfirmPopupGuard.isContinuationPrompt("يرجى التأكيد للمتابعة"));
        assertTrue(CancelConfirmPopupGuard.isContinuationPrompt("Please confirm to proceed"));
        assertFalse(CancelConfirmPopupGuard.isContinuationPrompt("Are you sure?"));
    }
}
