package com.danielagapov.spawn.shared.util;

import java.util.regex.Pattern;

/**
 * Resolution notes are written for the team and often cite PR links. Anything shown to a user
 * (the "Your feedback" list, the push body) goes through {@link #sanitize(String)}.
 */
public final class FeedbackResolutionNote {
    private static final Pattern PARENTHESISED_URL = Pattern.compile("\\s*\\(\\s*https?://[^)]*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_URL = Pattern.compile("https?://[^\\s)]+", Pattern.CASE_INSENSITIVE);
    // "(see )" / "( )" left behind after a bare URL was removed from inside parentheses
    private static final Pattern EMPTIED_PARENS = Pattern.compile("\\(\\s*(?:see|via|at|in|pr|pull request)?\\s*[:,]?\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern DANGLING_TAIL = Pattern.compile("[\\s:;,(\\-\\u2013\\u2014]+$");
    private static final Pattern DANGLING_HEAD = Pattern.compile("^[\\s:;,)\\-\\u2013\\u2014]+");

    public static final int PUSH_BODY_MAX_LENGTH = 120;

    private FeedbackResolutionNote() {
    }

    /**
     * Removes URLs (parenthesised ones along with the parentheses), collapses whitespace and trims
     * punctuation left dangling.
     *
     * @return the user-facing note, or null when nothing is left
     */
    public static String sanitize(String note) {
        if (note == null) return null;
        String cleaned = PARENTHESISED_URL.matcher(note).replaceAll("");
        cleaned = BARE_URL.matcher(cleaned).replaceAll("");
        cleaned = EMPTIED_PARENS.matcher(cleaned).replaceAll("");
        cleaned = WHITESPACE.matcher(cleaned).replaceAll(" ").trim();
        cleaned = DANGLING_TAIL.matcher(cleaned).replaceAll("");
        cleaned = DANGLING_HEAD.matcher(cleaned).replaceAll("");
        cleaned = cleaned.trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    /** The sanitized note cut to at most {@code maxLength} characters (ending in an ellipsis when cut), or null. */
    public static String truncate(String sanitizedNote, int maxLength) {
        if (sanitizedNote == null || sanitizedNote.length() <= maxLength) return sanitizedNote;
        return sanitizedNote.substring(0, maxLength - 1).stripTrailing() + "\u2026";
    }

    /** "Test entry ..." notes mark feedback created while testing; those never get a push. */
    public static boolean isTestEntry(String note) {
        return note != null && note.stripLeading().toLowerCase().startsWith("test entry");
    }
}
