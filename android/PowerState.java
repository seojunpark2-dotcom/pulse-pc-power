package kr.pulse.power;

final class PowerState {
    static final long SETTLE_MS = 45000;
    static final long WAKE_SETTLE_MS = 120000;
    static final long EVENT_CLOCK_TOLERANCE_MS = 5000;

    static boolean matchesWake(long wakeAt, long eventAt) {
        return wakeAt > 0 && eventAt >= wakeAt - EVENT_CLOCK_TOLERANCE_MS
            && eventAt <= wakeAt + WAKE_SETTLE_MS + EVENT_CLOCK_TOLERANCE_MS;
    }

    enum Mode {
        ONLINE("온라인", "PC 종료", 0xff72e5bc),
        SLEEP("절전", "절전 해제", 0xffffcb79),
        OFFLINE("오프라인", "전원 켜기", 0xffa9b8ca);

        final String label, action;
        final int color;

        Mode(String label, String action, int color) {
            this.label = label;
            this.action = action;
            this.color = color;
        }
    }

    private Mode observed;
    private Mode expected;
    private long deadline, retryAt;

    Mode visible() {
        return observed;
    }

    boolean transitioning() {
        return expected != null;
    }

    boolean canSend(String action, long now) {
        return expected == null || (expected == Mode.ONLINE && "wake".equals(action) && now >= retryAt);
    }

    void request(String action, long now) {
        retryAt = now + 8000;
        expected = "sleep".equals(action) ? Mode.SLEEP
            : "wake".equals(action) ? Mode.ONLINE : Mode.OFFLINE;
        deadline = now + ("wake".equals(action) ? WAKE_SETTLE_MS : SETTLE_MS);
    }

    void failed() {
        expected = null;
    }

    Mode requested() {
        return expected;
    }

    boolean expire(long now) {
        if (expected == null || now < deadline) return false;
        expected = null;
        return true;
    }

    boolean observe(String result, long now) {
        String state = result.split(":", 2)[0];
        switch (state) {
            case "online": observed = Mode.ONLINE; break;
            case "sleep": observed = Mode.SLEEP; break;
            case "shutdown":
            case "unknown": observed = Mode.OFFLINE; break;
            default: return false;
        }
        // An expired heartbeat alone cannot confirm a requested shutdown.
        boolean confirmed = observed == expected && !"unknown".equals(state);
        if (confirmed) expected = null;
        else expire(now);
        return true;
    }
}
