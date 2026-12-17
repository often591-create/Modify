package com.often591.modify;

import java.io.IOException;
import java.net.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.often591.modify.AdbFailure.*;

public class AdbFailureTest {
    @Test public void differentiatesTransportAndAuthorization(){
        assertEquals(KEY,classify(new IOException(),true,false));
        assertEquals(AUTH,classify(new AdbClient.Unauthorized("denied"),false,true));
        assertEquals(TIMEOUT,classify(new SocketTimeoutException(),false,true));
        assertEquals(TIMEOUT,classify(new IOException("timeout"),true,true));
        assertEquals(NETWORK,classify(new ConnectException(),false,true));
        assertEquals(USB,classify(new IOException("cannot claim adb interface"),true,true));
    }
    @Test public void unknownErrorsDoNotImplyAuthorizationFailure(){
        assertEquals(PROTOCOL,classify(new IOException("bad adb packet"),true,true));
        assertEquals(CLOSED,classify(new IOException("closed"),false,true));
        assertEquals(OTHER,classify(new IOException(),false,true));
    }
}
