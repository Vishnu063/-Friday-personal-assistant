package com.friday.assistant;

import java.time.*;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Offline helpers. Only direct submissions enter the command router. */
public final class FridayTools {
    private FridayTools() {}
    private static final Pattern ADDRESS = Pattern.compile(
        "(?iu)^(?:(?:hey|हे)\\s+)?(?:friday|फ्राइडे|फ्राइडेय)(?:[,!:।]?\\s+|[.!?।]*$)");
    private static final Pattern CLOCK = Pattern.compile(
        "(?iu)^remind me (tomorrow |today )?at (\\d{1,2})(?::(\\d{2}))?\\s*([ap]\\.?m\\.?)?(?: (today|tomorrow))? to (.+)$");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}’']*");
    private static final Pattern FILLER = Pattern.compile("u+h+|u+m+|erm+|hmm+|अं+|उम्म");

    public static String direct(String raw) {
        String text = ADDRESS.matcher(raw.trim()).replaceFirst("").trim();
        if (text.isEmpty()) return "hello";
        String q = text.toLowerCase(Locale.ROOT).replaceFirst("[.!?।]+$", "").trim();
        switch (q) {
            case "मेरा दिन": case "मेरा दिन बताओ": case "mera din": case "plan my day":
            case "good morning": case "आज का प्लान": return "my day";
            case "समय बताओ": case "कितने बजे हैं": case "time kya hai": return "time";
            case "मेरे नोट्स": case "mere notes": return "my notes";
            case "मेरा रूटीन": case "mera routine": return "my routine";
            case "अब क्या करूं": case "ab kya karu": return "what's next";
            case "मेरी प्रगति": case "weekly report": case "evening review": return "weekly review";
            case "नमस्ते": case "हेलो": case "सुन रहे हो": return "नमस्ते";
            case "चुप हो जाओ": case "stop listening": case "stop talking": return "stop voice";
            default: break;
        }
        String[][] aliases = {{"याद रखो ", "remember "}, {"yaad rakho ", "remember "},
            {"नोट करो ", "note "}, {"note karo ", "note "}, {"टास्क जोड़ो ", "add task "},
            {"खोलो ", "open "}, {"सर्च करो ", "search "}};
        for (String[] pair : aliases)
            if (q.startsWith(pair[0])) return pair[1] + text.substring(pair[0].length()).trim();
        return text;
    }

    public static final class Reminder {
        public final long due;
        public final String task;
        private Reminder(long due, String task) { this.due = due; this.task = task; }
    }

    // Null means the input is not a clock reminder. Invalid times must never be scheduled.
    public static Reminder reminder(String text, ZonedDateTime now) {
        if (!text.toLowerCase(Locale.ROOT).startsWith("remind me ") ||
            !text.matches("(?iu)^remind me (?:(?:today|tomorrow) )?at\\b.*")) return null;
        Matcher m = CLOCK.matcher(text);
        if (!m.matches() || (m.group(1) != null && m.group(5) != null))
            throw new IllegalArgumentException("Try “Remind me tomorrow at 6 PM to study”.");
        int hour = Integer.parseInt(m.group(2));
        int minute = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
        String suffix = m.group(4);
        if (minute > 59 || hour > 23 || (suffix != null && (hour < 1 || hour > 12)))
            throw new IllegalArgumentException("Check the hour and minutes.");
        if (suffix != null) hour = hour % 12 + (suffix.toLowerCase(Locale.ROOT).startsWith("p") ? 12 : 0);
        String day = m.group(1) == null ? m.group(5) : m.group(1).trim();
        LocalDate date = now.toLocalDate();
        LocalTime time = LocalTime.of(hour, minute);
        if ("tomorrow".equalsIgnoreCase(day) || (day == null && !time.isAfter(now.toLocalTime())))
            date = date.plusDays(1);
        LocalDateTime target = date.atTime(time);
        if (now.getZone().getRules().getValidOffsets(target).size() != 1)
            throw new IllegalArgumentException("A clock change affects this time. Choose another time.");
        ZonedDateTime due = target.atZone(now.getZone());
        if (!due.isAfter(now)) throw new IllegalArgumentException("That time has passed today. Try tomorrow.");
        return new Reminder(due.toInstant().toEpochMilli(), m.group(6).trim());
    }

    public static String feedback(String answer) {
        Matcher tokens = WORD.matcher(answer.toLowerCase(Locale.ROOT));
        String previous = "";
        int words = 0, fillers = 0, repeats = 0;
        while (tokens.find()) {
            String word = tokens.group();
            words++;
            if (FILLER.matcher(word).matches()) fillers++;
            if (word.equals(previous)) repeats++;
            previous = word;
        }
        if (words == 0) return "Speak or type a short answer first.";
        String tip = fillers > 0 ? "Pause silently before your next sentence. Try again with one fewer filler."
            : repeats > 0 ? "Try the repeated phrase again, slowly and in one breath."
            : words < 20 ? "Add one specific example and the result."
            : "Repeat your answer in three sentences: situation, action, result.";
        return words + " words • " + fillers + " possible fillers • " + repeats + " immediate repeats\n" + tip;
    }

    public static String weekly(int[] counts, int habits) {
        int total = 0, days = 0, streak = 0;
        for (int value : counts) {
            total += value;
            if (value > 0) days++;
            streak = value == habits ? streak + 1 : 0;
        }
        return "Last 7 days including today: " + total + " of " + (7 * habits)
            + " habits checked across " + days + " days. Full days in a row through today: " + streak + ".";
    }

    public static String voiceLanguage(String text, String selected, boolean automatic) {
        if (!automatic) return selected;
        int hindi = 0, latin = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u0900' && c <= '\u097f') hindi++;
            else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) latin++;
        }
        return hindi + latin == 0 ? selected : hindi > latin ? "hi-IN" : "en-IN";
    }
}
