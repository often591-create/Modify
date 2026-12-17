package com.often591.modify;

import java.net.*;

enum AdbFailure {
    KEY, AUTH, NETWORK, TIMEOUT, USB, PROTOCOL, CLOSED, OTHER;

    static AdbFailure classify(Exception error,boolean usb,boolean keyReady){
        if(!keyReady)return KEY;
        if(error instanceof AdbClient.Unauthorized)return AUTH;
        String message=error.getMessage();
        if(error instanceof SocketTimeoutException||"timeout".equals(message))return TIMEOUT;
        if("closed".equals(message))return CLOSED;
        if("bad adb packet".equals(message)||"adb packet too large".equals(message)
                ||"adb checksum mismatch".equals(message))return PROTOCOL;
        if(usb)return USB;
        if(error instanceof SocketException||error instanceof UnknownHostException)return NETWORK;
        return OTHER;
    }
}
