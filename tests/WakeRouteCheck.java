package kr.pulse.power;

public final class WakeRouteCheck {
    private static void expect(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) {
        WakeRoute.Local local = () -> "sent";
        WakeRoute.Local absent = () -> "noWifi";
        WakeRoute.Remote offline = () -> "unavailable";
        WakeRoute.Remote online = () -> "queued";
        WakeRoute.Local unexpectedLocal = () -> { throw new AssertionError("Unexpected local wake"); };
        WakeRoute.Remote unexpectedRemote = () -> { throw new AssertionError("Unexpected relay wake"); };
        expect("alreadyOnline", WakeRoute.send("online", true, true, unexpectedLocal, unexpectedRemote));
        expect("error", WakeRoute.send("unpaired", true, true, unexpectedLocal, unexpectedRemote));
        expect("sent", WakeRoute.send("unknown", true, true, local, unexpectedRemote));
        expect("sent", WakeRoute.send("unknown", false, true, local, offline));
        expect("sent", WakeRoute.send("unknown", false, false, local, offline));
        expect("queued", WakeRoute.send("unknown", true, false, unexpectedLocal, online));
        expect("sent", WakeRoute.send("unknown", true, false, local, offline));
        expect("relayOffline", WakeRoute.send("unknown", false, false, absent, offline));
        expect("queued", WakeRoute.send("unknown", true, true, absent, online));
        expect("localWakeFailed", WakeRoute.send("unknown", false, true, () -> {
            throw new java.io.IOException();
        }, offline));
        expect("wakeUnconfirmed", WakeRoute.send("unknown", true, false, local, () -> {
            throw new java.io.IOException();
        }));
        System.out.println("PASS: local and relay wake routing, failure and ambiguity");
    }
}
