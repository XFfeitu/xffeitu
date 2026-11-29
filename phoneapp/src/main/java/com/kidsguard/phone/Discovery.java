package com.kidsguard.phone;

import android.util.Log;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** UDP 广播发现电视端。 */
public class Discovery {

    private static final String TAG = "KGDiscovery";
    private static final int PORT = 9527;
    private static final String REQUEST = "KG_DISCOVER";
    private static final String REPLY_PREFIX = "KG_TV|";

    public static List<TvDevice> discover(int timeoutMs) {
        List<TvDevice> devices = new ArrayList<>();
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(1000);

            byte[] req = REQUEST.getBytes(StandardCharsets.UTF_8);
            DatagramPacket out = new DatagramPacket(req, req.length, InetAddress.getByName("255.255.255.255"), PORT);
            socket.send(out);

            long deadline = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[512];
            Map<String, TvDevice> unique = new LinkedHashMap<>();
            while (System.currentTimeMillis() < deadline) {
                try {
                    DatagramPacket packet = new DatagramPacket(buf, buf.length);
                    socket.receive(packet);
                    String msg = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8).trim();
                    if (!msg.startsWith(REPLY_PREFIX)) continue;
                    String[] parts = msg.split("\\|");
                    String model = parts.length > 1 ? parts[1] : "小米电视";
                    String version = parts.length > 2 ? parts[2] : "";
                    TvDevice device = new TvDevice(packet.getAddress(), model, version);
                    unique.putIfAbsent(device.ip(), device);
                } catch (java.net.SocketTimeoutException ignored) {
                    // 继续等待应答
                }
            }
            devices.addAll(unique.values());
        } catch (Exception e) {
            Log.w(TAG, "discover failed", e);
        } finally {
            if (socket != null) socket.close();
        }
        return devices;
    }
}
