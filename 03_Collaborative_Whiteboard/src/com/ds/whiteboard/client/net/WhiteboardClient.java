package com.ds.whiteboard.client.net;

import com.ds.whiteboard.common.protocol.Message;
import com.ds.whiteboard.common.protocol.ProtocolFrame;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Full-duplex asynchronous TCP client for the Collaborative Whiteboard server.
 * A background reader thread reads length-prefixed JSON frames continuously and
 * delivers them to the registered MessageListener without blocking the Swing EDT.
 */
public final class WhiteboardClient implements Closeable {

    public interface Listener {
        void onMessage(Message msg);
        void onDisconnected(String reason);
    }

    private final String host;
    private final int port;
    private volatile Listener listener;

    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;
    private Thread readerThread;
    private final AtomicBoolean connected = new AtomicBoolean(false);

    public WhiteboardClient(String host, int port, Listener listener) {
        this.host = host;
        this.port = port;
        this.listener = listener;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public synchronized void connect() throws IOException {
        close();
        Socket s = new Socket();
        s.setTcpNoDelay(true);
        s.setKeepAlive(true);
        s.connect(new InetSocketAddress(host, port), 4000);
        this.socket = s;
        this.in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
        this.out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
        this.connected.set(true);

        readerThread = new Thread(this::readLoop, "wb-client-reader");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    public boolean isConnected() {
        return connected.get();
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public synchronized void send(Message msg) {
        if (!connected.get() || out == null) {
            return;
        }
        try {
            ProtocolFrame.writeFrame(out, msg.toJson());
        } catch (IOException e) {
            handleDrop("Connection lost while sending: " + e.getMessage());
        }
    }

    private void readLoop() {
        try {
            while (connected.get()) {
                String raw = ProtocolFrame.readFrame(in);
                Message msg = Message.fromJson(raw);
                Listener l = this.listener;
                if (l != null) {
                    l.onMessage(msg);
                }
            }
        } catch (IOException e) {
            if (connected.get()) {
                handleDrop("Disconnected from server.");
            }
        } catch (RuntimeException e) {
            if (connected.get()) {
                handleDrop("Protocol error: " + e.getMessage());
            }
        }
    }

    private void handleDrop(String reason) {
        if (connected.compareAndSet(true, false)) {
            closeSocketQuietly();
            Listener l = this.listener;
            if (l != null) {
                l.onDisconnected(reason);
            }
        }
    }

    private void closeSocketQuietly() {
        Socket s = this.socket;
        this.socket = null;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    @Override
    public synchronized void close() {
        connected.set(false);
        closeSocketQuietly();
    }
}
