package com.danielagapov.spawn.analytics.internal.services;

import org.springframework.web.util.HtmlUtils;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Builds the new-feedback alert email. The design is shared with Car Advisor and Quote Droplet (table layout,
 * inline styles only, so it renders in Gmail, Apple Mail and Outlook); only the app name and accent differ.
 */
public final class FeedbackAlertEmail {

    public static final String APP_NAME = "Spawn";
    public static final String ACCENT = "#5E6BEB"; // spawn-purple #8693FF darkened so white text stays readable
    public static final String ADMIN_PORTAL_URL = "https://getspawn.com/admin";

    private static final String FONT =
            "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif";
    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.ENGLISH);

    private FeedbackAlertEmail() {}

    /** One detail row; empty values are left out of the email. */
    public record Detail(String label, String value) {}

    /** "Bug", "Feature request" or "Feedback" for the badge and subject. */
    public static String typeLabel(String type) {
        if (type == null) return "Feedback";
        return switch (type) {
            case "BUG" -> "Bug";
            case "FEATURE_REQUEST" -> "Feature request";
            default -> "Feedback";
        };
    }

    private static String badgeColor(String label) {
        return switch (label) {
            case "Bug" -> "#dc2626";
            case "Feature request" -> "#2563eb";
            default -> "#71717a";
        };
    }

    private static String preview(String message, int max) {
        String flat = message == null ? "" : message.trim().replaceAll("\\s+", " ");
        return flat.length() > max ? flat.substring(0, max) + "…" : flat;
    }

    public static String subject(String type, String message) {
        return APP_NAME + " · " + typeLabel(type) + ": " + preview(message, 60);
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s);
    }

    private static boolean isHttps(String url) {
        return url != null && url.startsWith("https://");
    }

    public static String html(String type, String name, String handle, String message, List<String> imageUrls,
                              List<Detail> details, String feedbackId, OffsetDateTime submittedAt) {
        String label = typeLabel(type);
        String when = submittedAt.atZoneSameInstant(ZoneId.of("America/Vancouver")).format(WHEN);
        StringBuilder h = new StringBuilder(4096);
        h.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" ")
                .append("content=\"width=device-width,initial-scale=1\"></head>")
                .append("<body style=\"margin:0;padding:0;background:#f4f4f5\">")
                .append("<div style=\"display:none;max-height:0;overflow:hidden;opacity:0\">")
                .append(esc(preview(message, 90))).append("</div>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" ")
                .append("style=\"background:#f4f4f5\"><tr><td align=\"center\" style=\"padding:24px 12px\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" ")
                .append("style=\"max-width:560px;background:#ffffff;border:1px solid #e4e4e7;border-radius:14px;")
                .append("border-collapse:separate;overflow:hidden;font-family:").append(FONT)
                .append(";font-size:15px;line-height:1.5;color:#18181b\">");
        // 1. Header strip
        h.append("<tr><td style=\"background:").append(ACCENT).append(";padding:16px;color:#ffffff\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>")
                .append("<td style=\"font-size:16px;font-weight:700;color:#ffffff\">").append(esc(APP_NAME)).append("</td>")
                .append("<td align=\"right\" style=\"font-size:12px;color:#ffffff\">").append(esc(when)).append("</td>")
                .append("</tr></table></td></tr>");
        // 2. Title row
        h.append("<tr><td style=\"padding:20px 20px 4px 20px\"><table role=\"presentation\" cellpadding=\"0\" ")
                .append("cellspacing=\"0\" border=\"0\"><tr><td style=\"background:").append(badgeColor(label))
                .append(";color:#ffffff;font-size:12px;font-weight:700;border-radius:999px;padding:3px 10px\">")
                .append(esc(label)).append("</td><td style=\"padding-left:10px;font-size:18px;font-weight:700;")
                .append("color:#18181b\">New feedback</td></tr></table></td></tr>");
        // 3. Who
        h.append("<tr><td style=\"padding:8px 20px 0 20px\"><span style=\"font-weight:700;color:#18181b\">")
                .append(esc(name == null || name.isBlank() ? "Anonymous" : name)).append("</span>");
        if (handle != null && !handle.isBlank()) {
            h.append(" <span style=\"font-size:13px;color:#71717a\">").append(esc(handle)).append("</span>");
        }
        h.append("</td></tr>");
        // 4. Message
        h.append("<tr><td style=\"padding:14px 20px 0 20px\"><div style=\"background:#fafafa;border-left:3px solid ")
                .append(ACCENT).append(";border-radius:8px;padding:12px 14px;white-space:pre-wrap;")
                .append("font-size:15px;line-height:1.5;color:#18181b\">").append(esc(message)).append("</div></td></tr>");
        // 5. Screenshots
        if (imageUrls != null) {
            for (String url : imageUrls) {
                if (!isHttps(url)) continue;
                String src = esc(url);
                h.append("<tr><td style=\"padding:12px 20px 0 20px\"><a href=\"").append(src).append("\">")
                        .append("<img src=\"").append(src).append("\" alt=\"Screenshot\" width=\"100%\" ")
                        .append("style=\"max-width:520px;border-radius:10px;border:1px solid #e4e4e7;display:block\">")
                        .append("</a></td></tr>");
            }
        }
        // 6. Details
        StringBuilder rows = new StringBuilder();
        if (details != null) {
            for (Detail d : details) {
                if (d.value() == null || d.value().isBlank()) continue;
                rows.append("<tr><td style=\"padding:2px 12px 2px 0;font-size:13px;color:#71717a\">")
                        .append(esc(d.label())).append("</td><td style=\"padding:2px 0;font-size:13px;color:#18181b\">")
                        .append(esc(d.value())).append("</td></tr>");
            }
        }
        if (rows.length() > 0) {
            h.append("<tr><td style=\"padding:16px 20px 0 20px\"><table role=\"presentation\" cellpadding=\"0\" ")
                    .append("cellspacing=\"0\" border=\"0\">").append(rows).append("</table></td></tr>");
        }
        // 7. Button
        h.append("<tr><td style=\"padding:20px\"><table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("border=\"0\"><tr><td bgcolor=\"").append(ACCENT).append("\" style=\"background:")
                .append(ACCENT).append(";border-radius:10px\"><a href=\"").append(ADMIN_PORTAL_URL)
                .append("\" style=\"display:inline-block;padding:12px 20px;color:#ffffff;font-size:14px;")
                .append("font-weight:700;text-decoration:none;border-radius:10px\">Open admin portal</a>")
                .append("</td></tr></table></td></tr>");
        // 8. Footer
        h.append("<tr><td align=\"center\" style=\"padding:16px;font-size:12px;color:#71717a\">Feedback ID ")
                .append(esc(feedbackId)).append("</td></tr>")
                .append("</table></td></tr></table></body></html>");
        return h.toString();
    }
}
