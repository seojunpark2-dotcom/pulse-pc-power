package kr.pulse.power;

import java.net.URI;

public class RemoteDesktopAddressCheck {
    public static void main(String[] args) {
        URI gateway = RemoteDesktopAddress.parse("https://remote.example.com/guacamole/");
        check(gateway != null, "HTTPS gateway");
        check(RemoteDesktopAddress.sameOrigin(gateway, "https://REMOTE.example.com:443/guacamole/#/client/1"),
            "same origin including explicit HTTPS port");
        check(!RemoteDesktopAddress.sameOrigin(gateway, "https://remote.example.com:8443/"), "other port");
        check(!RemoteDesktopAddress.sameOrigin(gateway, "https://remote.example.com.evil.test/"), "other host");
        for (String invalid : new String[] {
            "http://remote.example.com/", "file:///android_asset/index.html",
            "https://user:pass@remote.example.com/", "https://remote.example.com:0/",
            "https://remote.example.com:65536/", "https://remote.example.com/?token=example",
            "https://remote.example.com/#/client/1", "https://remote.example.com\\@evil.test/"
        }) {
            check(RemoteDesktopAddress.parse(invalid) == null, invalid);
        }
    }

    private static void check(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
    }
}
