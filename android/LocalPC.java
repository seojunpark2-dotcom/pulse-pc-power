package kr.pulse.power;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

final class LocalPC {
    private static final Pattern COMPUTER = Pattern.compile(
        "<(?:[\\w.-]+:)?Types\\b[^>]*>[^<]{0,512}\\bComputer\\b");

    static String normalize(String input) {
        String mac = input.replace("-", "").replace(":", "").trim().toUpperCase(Locale.ROOT);
        if (!mac.matches("[0-9A-F]{12}") || mac.equals("000000000000")
                || (Integer.parseInt(mac.substring(0,2),16) & 1) != 0)
            throw new IllegalArgumentException("Invalid Ethernet address");
        return mac;
    }

    static byte[] packet(String address) {
        String mac = normalize(address);
        byte[] result = new byte[102];
        Arrays.fill(result, 0, 6, (byte)255);
        for (int i=0; i<6; i++) {
            byte value = (byte)Integer.parseInt(mac.substring(i*2, i*2+2), 16);
            for (int j=1; j<=16; j++) result[j*6+i] = value;
        }
        return result;
    }

    static String legacy(String encoded) {
        if (encoded == null) return "";
        try {
            byte[] raw = Base64.getDecoder().decode(encoded);
            if (raw.length != 102) return "";
            StringBuilder text = new StringBuilder();
            for (int i=6; i<12; i++) text.append(String.format(Locale.ROOT,"%02X",raw[i] & 255));
            return Arrays.equals(raw, packet(text.toString())) ? text.toString() : "";
        } catch (IllegalArgumentException e) { return ""; }
    }

    static void wake(String mac, InetAddress address) throws Exception {
        wake(mac, address, socket -> {});
    }

    static void wake(String mac, InetAddress address, NetworkBinding binding) throws Exception {
        byte[] bytes = packet(mac);
        try (DatagramSocket socket = new DatagramSocket()) {
            binding.bind(socket);
            socket.setBroadcast(true);
            for (int i=0; i<3; i++) socket.send(new DatagramPacket(bytes, bytes.length, address, 9));
        }
    }

    static boolean matches(String xml, String id) {
        return xml.contains(id) && xml.contains("ProbeMatch") && COMPUTER.matcher(xml).find();
    }

    // Standard Windows Function Discovery multicast. Never follow URLs in responses.
    static List<String> discover(NetworkBinding binding) throws Exception {
        String id = "urn:uuid:" + UUID.randomUUID();
        String ns = "http://schemas.xmlsoap.org/ws/2005/04/discovery";
        String xml = "<s:Envelope xmlns:s='http://www.w3.org/2003/05/soap-envelope' "
            + "xmlns:a='http://schemas.xmlsoap.org/ws/2004/08/addressing' xmlns:d='" + ns + "'>"
            + "<s:Header><a:Action>" + ns + "/Probe</a:Action><a:MessageID>" + id
            + "</a:MessageID><a:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</a:To></s:Header>"
            + "<s:Body><d:Probe/></s:Body></s:Envelope>";
        byte[] probe = xml.getBytes(StandardCharsets.UTF_8);
        Set<String> found = new LinkedHashSet<>();
        try (MulticastSocket socket = new MulticastSocket()) {
            binding.bind(socket);
            socket.setTimeToLive(1);
            socket.setSoTimeout(350);
            socket.send(new DatagramPacket(probe, probe.length, InetAddress.getByName("239.255.255.250"), 3702));
            long end = System.nanoTime() + 3500000000L;
            byte[] buffer = new byte[16384];
            while (System.nanoTime() < end && found.size() < 32) {
                DatagramPacket response = new DatagramPacket(buffer,buffer.length);
                try { socket.receive(response); }
                catch (SocketTimeoutException timeout) { continue; }
                if (matches(new String(buffer,0,response.getLength(),StandardCharsets.UTF_8),id))
                    found.add(response.getAddress().getHostAddress());
            }
        }
        return new ArrayList<>(found);
    }

    interface NetworkBinding { void bind(DatagramSocket socket) throws Exception; }
}
