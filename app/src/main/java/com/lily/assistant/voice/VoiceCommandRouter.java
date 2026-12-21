package com.lily.assistant.voice;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses spoken commands requesting to send a voice message to someone.
 * Examples:
 * - "রিয়াজকে ভয়েস পাঠাও আমি এখন দোকানে আছি"
 * - "Send voice to Sagor I am on the way"
 * - "হোয়াটসঅ্যাপে ভয়েস রেকর্ড করে পাঠাও"
 */
public class VoiceCommandRouter {

    public static class VoiceDispatchCommand {
        public final String recipient;
        public final String channel;
        public final String spokenPayload;
        public final boolean directMicRecord;

        public VoiceDispatchCommand(String recipient, String channel, String spokenPayload, boolean directMicRecord) {
            this.recipient = recipient;
            this.channel = channel;
            this.spokenPayload = spokenPayload;
            this.directMicRecord = directMicRecord;
        }
    }

    private static final Pattern BN_SEND_VOICE_PATTERN = Pattern.compile(
            "(.+?)(?:কে|রে)?\\s*(?:ভয়েস|ভয়েস|অডিও)\\s*(?:পাঠাও|পাঠিয়ে\\s*দাও|পাঠাইয়া\\s*দাও|সেন্ড\\s*করো|সেন্ড\\s*কর)(?:\\s*[:\\-]?\\s*(.*))?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private static final Pattern EN_SEND_VOICE_PATTERN = Pattern.compile(
            "(?:send|record)\\s+(?:a\\s+)?voice(?:\\s+(?:note|message))?\\s+(?:to\\s+)?([a-zA-Z0-9_\\s.+]+?)(?:\\s+(?:saying|that|message)\\s+(.+))?$",
            Pattern.CASE_INSENSITIVE
    );

    public VoiceDispatchCommand parse(String rawCommand) {
        if (rawCommand == null || rawCommand.trim().isEmpty()) {
            return null;
        }
        String text = rawCommand.trim();
        String lower = text.toLowerCase(Locale.ROOT);

        String channel = "auto";
        if (lower.contains("whatsapp") || text.contains("হোয়াটসঅ্যাপ") || text.contains("হোয়াটসঅ্যাপ")) {
            channel = "whatsapp";
        } else if (lower.contains("messenger") || text.contains("মেসেঞ্জার")) {
            channel = "messenger";
        }

        Matcher bnMatcher = BN_SEND_VOICE_PATTERN.matcher(text);
        if (bnMatcher.find()) {
            String recipient = cleanRecipient(bnMatcher.group(1), channel);
            String payload = bnMatcher.group(2) != null ? bnMatcher.group(2).trim() : "";
            boolean directMic = payload.isEmpty();
            return new VoiceDispatchCommand(recipient, channel, payload, directMic);
        }

        Matcher enMatcher = EN_SEND_VOICE_PATTERN.matcher(text);
        if (enMatcher.find()) {
            String recipient = cleanRecipient(enMatcher.group(1), channel);
            String payload = enMatcher.group(2) != null ? enMatcher.group(2).trim() : "";
            boolean directMic = payload.isEmpty();
            return new VoiceDispatchCommand(recipient, channel, payload, directMic);
        }

        if (text.contains("ভয়েস পাঠাও") || text.contains("ভয়েস পাঠাও") || lower.contains("send voice")) {
            return new VoiceDispatchCommand("", channel, "", true);
        }

        return null;
    }

    private String cleanRecipient(String raw, String channel) {
        if (raw == null) return "";
        String cleaned = raw
                .replace("হোয়াটসঅ্যাপে", "")
                .replace("হোয়াটসঅ্যাপে", "")
                .replace("হোয়াটসঅ্যাপ", "")
                .replace("হোয়াটসঅ্যাপ", "")
                .replace("মেসেঞ্জারে", "")
                .replace("মেসেঞ্জার", "")
                .replaceAll("(?i)\\b(on\\s+whatsapp|on\\s+messenger|via\\s+whatsapp|via\\s+messenger)\\b", "")
                .trim();
        return cleaned;
    }
}
