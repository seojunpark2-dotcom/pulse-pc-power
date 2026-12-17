package kr.pulse.power;

public final class PowerStateCheck {
    private static void visible(PowerState state, PowerState.Mode expected) {
        if (state.visible() != expected)
            throw new AssertionError("Expected " + expected + ", got " + state.visible());
    }

    public static void main(String[] args) {
        PowerState state = new PowerState();
        state.observe("online", 0);
        state.request("sleep", 1);
        visible(state, PowerState.Mode.ONLINE);
        state.observe("online", 2);
        visible(state, PowerState.Mode.ONLINE);
        if (!state.transitioning()) throw new AssertionError("Stale report unlocked actions");
        state.observe("sleep:1000", 3);
        visible(state, PowerState.Mode.SLEEP);
        if (state.transitioning()) throw new AssertionError("Confirmed state left actions locked");

        state.request("wake", 4);
        if (state.canSend("wake", 8003) || !state.canSend("wake", 8004))
            throw new AssertionError("Wake retry did not respect its cooldown");
        if (state.canSend("shutdown", 8004))
            throw new AssertionError("Opposing action allowed before wake confirmation");
        visible(state, PowerState.Mode.SLEEP);
        state.observe("sleep:1000", 6);
        visible(state, PowerState.Mode.SLEEP);
        state.failed();
        visible(state, PowerState.Mode.SLEEP);
        state.request("wake", 7);
        state.observe("online", 10);
        visible(state, PowerState.Mode.ONLINE);

        state.request("shutdown", 11);
        visible(state, PowerState.Mode.ONLINE);
        state.observe("online", 12);
        visible(state, PowerState.Mode.ONLINE);
        state.observe("online", 11 + PowerState.SETTLE_MS);
        visible(state, PowerState.Mode.ONLINE);
        if (state.transitioning()) throw new AssertionError("Timeout left actions locked");
        state.observe("shutdown:1000", 12 + PowerState.SETTLE_MS);
        visible(state, PowerState.Mode.OFFLINE);

        long wakeAt = 1800000000000L;
        if (!PowerState.matchesWake(wakeAt, wakeAt + 1000)
                || !PowerState.matchesWake(wakeAt, wakeAt - 1000)
                || PowerState.matchesWake(wakeAt, wakeAt - PowerState.EVENT_CLOCK_TOLERANCE_MS - 1)
                || PowerState.matchesWake(wakeAt, wakeAt + PowerState.WAKE_SETTLE_MS
                    + PowerState.EVENT_CLOCK_TOLERANCE_MS + 1)
                || PowerState.matchesWake(0, wakeAt))
            throw new AssertionError("Only a recent event can match an app wake request");
    }
}
