package com.kidsguard.tv;

import android.content.Context;
import android.util.Log;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;

/**
 * UDP 发现应答：手机广播 "KG_DISCOVER" 到端口 9527，电视回复设备信息。
 * 这样手机端不需要手动输入 IP。
 */
public class DiscoveryResponder extends Thread {

    public static final int PORT = 9527;
    private static final String TAG = "KGDiscovery";
    private static final String MAGIC_REQUEST = "KG_DISCOVER";
    private static final String MAGIC_REPLY = "KG_TV|";

    private final Context context;
    private volatile boolean running = true;
    private DatagramSocket socket;

    public DiscoveryResponder(Context context) {
        this.context = context.getApplicationContext();
        setName("kidsguard-discovery");
    }

    @Override
    public void run() {
        try {
            socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new java.net.InetSocketAddress(PORT));
            byte[] buf = new byte[256];
            while (running) {
                try {
                    DatagramPacket packet = new DatagramPacket(buf, buf.length);
                    socket.receive(packet);
                    String msg = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8).trim();
                    if (!MAGIC_REQUEST.equals(msg)) continue;

                    String device = android.os.Build.MODEL;
                    String reply = MAGIC_REPLY + device + "|" + android.os.Build.VERSION.RELEASE;
                    byte[] data = reply.getBytes(StandardCharsets.UTF_8);
                    DatagramPacket out = new DatagramPacket(data, data.length, packet.getAddress(), packet.getPort());
                    socket.send(out);
                } catch (IOException e) {
                    if (running) Log.w(TAG, "discover loop", e);
                }
            }
        } catch (SocketException e) {
            Log.e(TAG, "cannot bind UDP " + PORT, e);
        }
    }

    public void shutdown() {
        running = false;
        if (socket != null) socket.close();
    }
}
