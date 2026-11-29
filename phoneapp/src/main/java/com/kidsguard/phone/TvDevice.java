package com.kidsguard.phone;

import java.net.InetAddress;

/** 发现到的电视设备。 */
public class TvDevice {
    public final InetAddress address;
    public final String model;
    public final String androidVersion;

    public TvDevice(InetAddress address, String model, String androidVersion) {
        this.address = address;
        this.model = model;
        this.androidVersion = androidVersion;
    }

    public String ip() {
        return address.getHostAddress();
    }

    @Override
    public String toString() {
        return model + "  (" + ip() + ")";
    }
}
