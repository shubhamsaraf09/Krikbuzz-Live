package com.krikbuzz.ws;

/**
 * Transport for one WebSocket client. The hub calls sendText and sendPing from
 * a single sender thread per client, so a slow client only blocks its own sender.
 */
public interface BallSink {

    void sendText(String json) throws Exception;

    void sendPing() throws Exception;

    /** Asynchronous close request. Must not block. */
    void close(int code, String reason);
}
