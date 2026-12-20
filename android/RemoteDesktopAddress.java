package kr.pulse.power;

import java.net.URI;
import java.net.URISyntaxException;

final class RemoteDesktopAddress {
    static URI parse(String value) {
        URI address = https(value);
        if (address == null || address.getRawQuery() != null || address.getRawFragment() != null) {
            return null;
        }
        return address;
    }

    static boolean sameOrigin(URI gateway, String value) {
        URI address = https(value);
        return address != null && gateway.getHost().equalsIgnoreCase(address.getHost())
            && port(gateway) == port(address);
    }

    private static URI https(String value) {
        try {
            URI address = new URI(value);
            if ("https".equalsIgnoreCase(address.getScheme()) && address.getHost() != null
                    && address.getRawUserInfo() == null
                    && port(address) > 0 && port(address) <= 65535) {
                return address;
            }
        } catch (URISyntaxException ignored) {
            // Invalid URLs are handled by the settings dialog or navigation policy.
        }
        return null;
    }

    private static int port(URI address) {
        return address.getPort() == -1 ? 443 : address.getPort();
    }
}
