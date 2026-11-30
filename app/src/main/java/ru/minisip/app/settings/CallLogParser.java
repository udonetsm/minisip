package ru.minisip.app.settings;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stateless parser of the call history log.
 */
public final class CallLogParser {

    public static final int EVENT_OTHER = 0;
    public static final int EVENT_DIAL = 1;
    public static final int EVENT_RINGING = 2;
    public static final int EVENT_IN_PROGRESS = 3;
    public static final int EVENT_TRANSFER = 4;
    public static final int EVENT_ENDED = 5;

    /*
     * A call record, optionally prefixed with the LogBuffer timestamp. The whole line
     * must match, so the text of a number or address cannot be taken for an event.
     * Groups: 1 method, 2 target, 3 code, 4 "sent", 5 code of a received request.
     */
    private static final Pattern RECORD = Pattern.compile(
            "(?:\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3} )?"
                    + "(INVITE|BYE|CANCEL|REFER|NOTIFY) "
                    + "(?:to=(.*)|code=(\\d{3})|(sent)|received code=(\\d{3}))");

    private CallLogParser() {
    }

    /**
     * Groups call records into sessions, oldest first. Every outgoing INVITE record
     * ("INVITE to=") starts a new session; all following records belong to it.
     *
     * @return one array of trimmed lines per session; empty if there are none
     */
    public static String[][] sessions(String logText) {
        List<String[]> sessions = new ArrayList<>();
        if (logText == null) return new String[0][];
        List<String> current = null;
        for (String raw : logText.split("\n")) {
            String line = raw.trim();
            Matcher record = RECORD.matcher(line);
            if (!record.matches()) continue;

            if (isDial(record)) {
                if (current != null) sessions.add(current.toArray(new String[0]));
                current = new ArrayList<>();
            }
            if (current == null) continue;
            current.add(line);
        }
        if (current != null) {
            sessions.add(current.toArray(new String[0]));
        }
        return sessions.toArray(new String[0][]);
    }

    /** Target of the first outgoing INVITE in the session, or "Call" if there is none. */
    public static String phoneNumber(String[] session) {
        for (String line : session) {
            Matcher record = RECORD.matcher(line);
            if (record.matches() && isDial(record)) {
                String number = record.group(2).trim();
                return number.isEmpty() ? "Call" : number;
            }
        }
        return "Call";
    }

    /** Classifies a line as one of the {@code EVENT_*} constants. */
    public static int eventType(String line) {
        Matcher record = RECORD.matcher(line);
        if (!record.matches()) return EVENT_OTHER;
        if (isDial(record)) return EVENT_DIAL;
        // "BYE sent", "CANCEL sent" and a received BYE end the call
        if (record.group(4) != null || record.group(5) != null) return EVENT_ENDED;

        String method = record.group(1);
        if (method.equals("REFER")) return EVENT_TRANSFER;
        String code = record.group(3);
        if (code == null) return EVENT_OTHER;
        int status = Integer.parseInt(code);
        if (method.equals("INVITE")) return inviteType(status);
        if (method.equals("NOTIFY")) return status >= 200 ? EVENT_ENDED : EVENT_TRANSFER;
        return EVENT_OTHER;     // responses to our BYE and CANCEL
    }

    private static int inviteType(int status) {
        if (status >= 300) return EVENT_ENDED;
        if (status >= 200) return EVENT_IN_PROGRESS;
        if (status == 180 || status == 183) return EVENT_RINGING;
        return EVENT_OTHER;
    }

    private static boolean isDial(Matcher record) {
        return record.group(1).equals("INVITE") && record.group(2) != null;
    }
}
