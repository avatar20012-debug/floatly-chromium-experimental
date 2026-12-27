package com.pally.floatinginst;

import java.util.Locale;

/** Briefly blocks popups only after cancelling a suspicious "confirm to continue" prompt. */
public final class CancelConfirmPopupGuard {
    private static final long POPUP_WINDOW_MS = 2500L;
    private long blockUntilElapsedMs = -1L;

    public void noteCancelledConfirmation(String message, long elapsedRealtimeMs) {
        if (isContinuationPrompt(message)) {
            blockUntilElapsedMs = elapsedRealtimeMs + POPUP_WINDOW_MS;
        }
    }

    /** Blocks related popup attempts until the short cancellation window expires. */
    public boolean shouldBlockPopup(long elapsedRealtimeMs) {
        if (blockUntilElapsedMs < 0L) return false;
        if (elapsedRealtimeMs <= blockUntilElapsedMs) return true;
        blockUntilElapsedMs = -1L;
        return false;
    }

    public static boolean isContinuationPrompt(String message) {
        if (message == null) return false;
        String normalized = message.trim().toLowerCase(Locale.ROOT);
        boolean arabicPrompt = normalized.contains("التأكيد")
                && (normalized.contains("المتابعة") || normalized.contains("متابعة")
                || normalized.contains("الاستمرار"));
        boolean englishPrompt = normalized.contains("confirm")
                && (normalized.contains("continue") || normalized.contains("proceed"));
        return arabicPrompt || englishPrompt;
    }
}
