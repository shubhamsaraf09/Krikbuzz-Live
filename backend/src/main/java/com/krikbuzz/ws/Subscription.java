package com.krikbuzz.ws;

/** Handle to one hub subscription. Close it to stop delivery and unregister. */
public interface Subscription {

    void close();
}
