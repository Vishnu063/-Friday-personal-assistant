package com.friday.assistant;

import java.time.ZonedDateTime;
import java.time.Instant;
import java.util.Objects;

public final class FridayToolsChecks {
    private static int checks;
    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
        checks++;
    }
    private static void reject(String text, ZonedDateTime now) {
        try { FridayTools.reminder(text, now); }
        catch (IllegalArgumentException valid) { checks++; return; }
        throw new AssertionError(text);
    }
    public static void main(String[] args) {
        ZonedDateTime now = ZonedDateTime.parse("2026-12-31T17:20:30+05:30[Asia/Kolkata]");
        eq("my day", FridayTools.direct("Hey Friday, मेरा दिन बताओ।"));
        eq("remember My API is in Pune", FridayTools.direct("Yaad rakho My API is in Pune"));
        eq("note Review EKS", FridayTools.direct("फ्राइडे नोट करो Review EKS"));
        eq("Explain Friday", FridayTools.direct("Explain Friday"));
        eq("hello", FridayTools.direct("Hey Friday!"));
        eq("my routine", FridayTools.direct("Mera routine?"));
        eq("stop voice", FridayTools.direct("stop listening!"));
        eq(null, FridayTools.reminder("remind me in 10 minutes to run", now));
        for (int h = 0; h < 24; h++) for (int m = 0; m < 60; m++) {
            String clock = String.format(java.util.Locale.ROOT, "%02d:%02d", h, m);
            FridayTools.Reminder r = FridayTools.reminder("Remind me at " + clock + " to Call HR", now);
            ZonedDateTime actual = Instant.ofEpochMilli(r.due).atZone(now.getZone());
            eq(now.toLocalDate().plusDays(h * 60 + m <= 1040 ? 1 : 0).atTime(h, m), actual.toLocalDateTime());
            eq("Call HR", r.task);
        }
        eq(now.toLocalDate().plusDays(1).atStartOfDay(now.getZone()).toInstant().toEpochMilli(),
            FridayTools.reminder("Remind me tomorrow at 12 a.m. to check", now).due);
        eq(12, Instant.ofEpochMilli(FridayTools.reminder("Remind me at 12PM tomorrow to eat", now).due).atZone(now.getZone()).getHour());
        for (String t : new String[]{"24:00", "13 PM", "0 am", "19:60", "5 today", "six"})
            reject("Remind me at " + t + " to test", now);
        reject("remind me at 02:30 to run", ZonedDateTime.parse("2026-03-08T00:01:00-05:00[America/New_York]"));
        reject("remind me at 01:30 to run", ZonedDateTime.parse("2026-11-01T00:01:00-04:00[America/New_York]"));
        eq(true, FridayTools.feedback("Um, I I checked uh logs").startsWith("6 words • 2 possible fillers • 1 immediate repeats"));
        eq(true, FridayTools.feedback("मैं यहाँ हूँ").startsWith("3 words"));
        eq(true, FridayTools.feedback("...").startsWith("Speak"));
        eq("hi-IN", FridayTools.voiceLanguage("आज मेरा दिन कैसा है?", "en-IN", true));
        eq("en-IN", FridayTools.voiceLanguage("Today", "hi-IN", true));
        eq("hi-IN", FridayTools.voiceLanguage("Today", "hi-IN", false));
        eq("hi-IN", FridayTools.voiceLanguage("123", "hi-IN", true));
        eq(true, FridayTools.weekly(new int[]{0,1,2,3,0,8,8},8).contains("22 of 56 habits checked across 5 days. Full days in a row through today: 2."));
        System.out.println(checks + " FridayTools checks passed");
    }
}
