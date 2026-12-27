package com.dsh.novaproxy.ghaccel;

import java.io.Closeable;
import java.io.IOException;
import java.net.Socket;
import java.util.HashSet;
import java.util.Set;

/** Interrupting a worker alone cannot unblock a socket read. */
final class SessionSockets implements Closeable {
    private final Set<Closeable> open = new HashSet<>();
    private boolean closed;

    synchronized <T extends Closeable> T track(T socket) throws IOException {
        if (closed) {
            socket.close();
            throw new IOException("DNS session closed");
        }
        open.add(socket);
        return socket;
    }

    Socket connectSocket() throws IOException {
        return track(new Socket() {
            @Override public void close() throws IOException {
                try { super.close(); } finally { forget(this); }
            }
        });
    }

    synchronized void forget(Closeable socket) {
        open.remove(socket);
    }

    @Override public void close() {
        Closeable[] pending;
        synchronized (this) {
            closed = true;
            pending = open.toArray(new Closeable[0]);
            open.clear();
        }
        for (Closeable socket : pending) {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }
}
