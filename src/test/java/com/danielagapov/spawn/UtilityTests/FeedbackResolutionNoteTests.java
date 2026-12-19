package com.danielagapov.spawn.UtilityTests;

import com.danielagapov.spawn.shared.util.FeedbackResolutionNote;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FeedbackResolutionNoteTests {

    @Test
    void sanitize_RemovesParenthesisedPullRequestLink() {
        assertEquals("Fixed in iOS 2.10",
                FeedbackResolutionNote.sanitize("Fixed in iOS 2.10 (https://github.com/Daggerpov/Spawn-App-iOS-SwiftUI/pull/123)"));
    }

    @Test
    void sanitize_RemovesSeveralLinksAndKeepsTheRest() {
        assertEquals("Fixed in iOS 2.10 and Android 1.4",
                FeedbackResolutionNote.sanitize(
                        "Fixed in iOS 2.10 (https://github.com/Daggerpov/Spawn-App-iOS-SwiftUI/pull/123) and Android 1.4 (https://github.com/Daggerpov/Spawn-App-Android-Kotlin/pull/45)"));
    }

    @Test
    void sanitize_RemovesBareUrlsAndDanglingColon() {
        assertEquals("Fixed in the latest update",
                FeedbackResolutionNote.sanitize("Fixed in the latest update: https://github.com/Daggerpov/Spawn-App-Back-End/pull/9"));
        assertEquals("Fixed. Thanks!", FeedbackResolutionNote.sanitize("Fixed. https://example.com/x Thanks!"));
    }

    @Test
    void sanitize_RemovesParenthesesEmptiedByABareUrl() {
        assertEquals("Fixed in 2.10", FeedbackResolutionNote.sanitize("Fixed in 2.10 (see https://example.com/pull/1)"));
        assertEquals("Fixed in 2.10", FeedbackResolutionNote.sanitize("Fixed in 2.10 ( https://example.com/pull/1 )"));
    }

    @Test
    void sanitize_KeepsNormalPunctuationAndCollapsesWhitespace() {
        assertEquals("Fixed in iOS 2.10.", FeedbackResolutionNote.sanitize("  Fixed   in iOS\n2.10.  "));
        assertEquals("Added dark mode (thanks for the idea)", FeedbackResolutionNote.sanitize("Added dark mode (thanks for the idea)"));
    }

    @Test
    void sanitize_ReturnsNullWhenNothingIsLeft() {
        assertNull(FeedbackResolutionNote.sanitize(null));
        assertNull(FeedbackResolutionNote.sanitize(""));
        assertNull(FeedbackResolutionNote.sanitize("   "));
        assertNull(FeedbackResolutionNote.sanitize("(https://github.com/Daggerpov/Spawn-App-iOS-SwiftUI/pull/123)"));
        assertNull(FeedbackResolutionNote.sanitize("https://github.com/Daggerpov/Spawn-App-iOS-SwiftUI/pull/123"));
    }

    @Test
    void truncate_CutsLongNotesWithAnEllipsis() {
        String note = "a".repeat(200);
        String cut = FeedbackResolutionNote.truncate(note, 120);
        assertEquals(120, cut.length());
        assertTrue(cut.endsWith("\u2026"));
        assertEquals("short", FeedbackResolutionNote.truncate("short", 120));
        assertNull(FeedbackResolutionNote.truncate(null, 120));
    }

    @Test
    void isTestEntry_MatchesCaseInsensitivePrefix() {
        assertTrue(FeedbackResolutionNote.isTestEntry("test entry, ignore"));
        assertTrue(FeedbackResolutionNote.isTestEntry("  Test Entry"));
        assertFalse(FeedbackResolutionNote.isTestEntry("Fixed (not a test entry)"));
        assertFalse(FeedbackResolutionNote.isTestEntry(null));
    }
}
