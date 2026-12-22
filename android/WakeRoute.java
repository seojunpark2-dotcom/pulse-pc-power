package kr.pulse.power;

final class WakeRoute {
    interface Local { String send() throws Exception; }
    interface Remote { String send() throws Exception; }

    static String send(String status, boolean relayOnline, boolean preferLocal, Local local, Remote remote) {
        if ("online".equals(status)) return "alreadyOnline";
        if ("unpaired".equals(status)) return "error";

        String localResult = "noWifi";
        if (preferLocal) {
            localResult = tryLocal(local);
            if ("sent".equals(localResult)) return localResult;
        }
        if (relayOnline) {
            try {
                String result = remote.send();
                if (!"unavailable".equals(result)) return result;
            } catch (Exception error) {
                // The server may have accepted the command before the connection dropped.
                return "wakeUnconfirmed";
            }
        }
        if (!preferLocal) localResult = tryLocal(local);
        return "noWifi".equals(localResult) ? "relayOffline" : localResult;
    }

    private static String tryLocal(Local local) {
        try {
            return local.send();
        } catch (Exception error) {
            return "localWakeFailed";
        }
    }
}
