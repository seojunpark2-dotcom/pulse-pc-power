package kr.pulse.power;

import java.net.*;
import java.util.Arrays;

public class PacketCheck {
    static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        String mac="02:11:22:33:44:55";
        byte[] bytes=LocalPC.packet(mac);
        InetAddress loopback=InetAddress.getByName("127.0.0.1");
        try (DatagramSocket receiver=new DatagramSocket(9,loopback)) {
            receiver.setSoTimeout(1500);
            LocalPC.wake(mac,loopback);
            for (int i=0;i<3;i++) {
                DatagramPacket packet=new DatagramPacket(new byte[128],128);
                receiver.receive(packet);
                check(Arrays.equals(bytes,Arrays.copyOf(packet.getData(),packet.getLength())));
            }
        }
        System.out.println("PASS: received three matching UDP packets on loopback port 9");
    }
}
