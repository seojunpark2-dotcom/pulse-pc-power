package kr.pulse.power;

import java.io.*;
import java.net.*;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

public class DirectCheck {
    private static final List<String> paths = new ArrayList<>();
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    static class Fixture extends HttpsURLConnection {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Fixture(URL url) { super(url); }
        public void connect() {}
        public void disconnect() {}
        public boolean usingProxy() {return false;}
        public Certificate[] getServerCertificates() {return null;}
        public Certificate[] getLocalCertificates() {return null;}
        public String getCipherSuite() {return "test";}
        public OutputStream getOutputStream() {return output;}
        public int getResponseCode() {
            check(!getInstanceFollowRedirects());
            if (!"Bearer fixture".equals(getRequestProperty("Authorization"))) return 401;
            paths.add(getRequestMethod()+" "+url.getPath());
            return 200;
        }
        public InputStream getInputStream() throws IOException {
            String data;
            if (url.getPath().equals("/api/states")) {
                data="[{\"entity_id\":\"switch.pc\",\"attributes\":{\"friendly_name\":\"Desktop\"}},{\"entity_id\":\"light.office\"}]";
            } else if (url.getPath().equals("/api/states/switch.pc")) data="{\"state\":\"on\"}";
            else {
                check(output.toString("UTF-8").equals("{\"entity_id\":\"switch.pc\"}"));
                data="[]";
            }
            return new ByteArrayInputStream(data.getBytes("UTF-8"));
        }
    }

    public static void main(String[] args) throws Exception {
        String mac="02:11:22:33:44:55";
        byte[] bytes=LocalPC.packet(mac);
        check(bytes.length==102);
        for (int i=0;i<6;i++) check(bytes[i]==-1);
        for (int i=6;i<102;i++) check(bytes[i]==new byte[]{2,17,34,51,68,85}[i%6]);
        check(LocalPC.legacy(Base64.getEncoder().encodeToString(bytes)).equals("021122334455"));
        check(LocalPC.legacy("bad").isEmpty());
        String xml="<d:ProbeMatches>test-id<d:Types>wsdp:Device pub:Computer</d:Types></d:ProbeMatches>";
        check(LocalPC.matches(xml,"test-id"));
        check(!LocalPC.matches(xml,"wrong-id"));
        check(!LocalPC.matches(xml.replace("Computer","Printer"),"test-id"));
        URL.setURLStreamHandlerFactory(protocol -> !"https".equals(protocol) ? null :
            new URLStreamHandler() {
                protected URLConnection openConnection(URL url) { return new Fixture(url); }
            });
        Home h=new Home("https://home.invalid","fixture");
        check(h.switches().equals(Collections.singletonMap("switch.pc","Desktop")));
        check(h.control("switch.pc","status").equals("on"));
        h.control("switch.pc","turn_on");
        h.control("switch.pc","turn_off");
        check(paths.equals(Arrays.asList("GET /api/states","GET /api/states/switch.pc",
            "POST /api/services/switch/turn_on","POST /api/services/switch/turn_off")));
        try { new Home("https://home.invalid","wrong").switches(); throw new AssertionError(); }
        catch (IOException expected) { check(paths.size()==4); }
        try { new Home("http://home.invalid","fixture"); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { check(paths.size()==4); }
        System.out.println("PASS: discovery filter, magic packet, legacy import, switch selection, auth, HTTPS, status, on/off");
    }
}
