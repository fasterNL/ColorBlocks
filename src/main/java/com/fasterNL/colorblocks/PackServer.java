package com.fasterNL.colorblocks;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

/** Minecraft takes a server resource pack only by a URL */
final class PackServer {

    static final String PATH = "/ColorPack.zip";
    private static final int THREADS = 2;

    /** Off, or the port above the one of the game server */
    record Address(int port) {

        static final Address OFF = new Address(0);

        boolean enabled() {
            return port > 0;
        }

        static Address of(boolean enabled, int serverPort) {
            return enabled ? new Address(serverPort + 1) : OFF;
        }
    }

    private final Logger logger;
    private HttpServer server;
    private ExecutorService executor;
    private Address address = Address.OFF;
    private volatile byte[] pack;
    private volatile byte[] hash;

    PackServer(Logger logger) {
        this.logger = logger;
    }

    /** Whether the server listens */
    boolean apply(Address next) {
        if (server != null && next.enabled() && next.port() == address.port()) {
            address = next;
            return true;
        }
        stop();
        address = next;
        if (!next.enabled()) {
            return false;
        }
        try {
            start(next.port());
            return true;
        } catch (IOException exception) {
            logger.severe("Could not start the pack server on port " + next.port() + ": " + exception.getMessage());
            return false;
        }
    }

    /** 0 takes any free port. Returns the port */
    int start(int port) throws IOException {
        stop();
        HttpServer created = HttpServer.create(new InetSocketAddress(port), 0);
        created.createContext("/", this::answer);
        executor = Executors.newFixedThreadPool(THREADS, runnable -> {
            Thread thread = new Thread(runnable, "ColorBlocks pack server");
            thread.setDaemon(true);
            return thread;
        });
        created.setExecutor(executor);
        created.start();
        server = created;
        return created.getAddress().getPort();
    }

    void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    /** Whether the pack differs from the one served before */
    boolean update(byte[] zip) {
        byte[] next = sha1(zip);
        boolean changed = !Arrays.equals(next, hash);
        pack = zip.clone();
        hash = next;
        return changed;
    }

    boolean serves() {
        return server != null && pack != null;
    }

    Address address() {
        return address;
    }

    byte[] hash() {
        return hash == null ? null : hash.clone();
    }

    /** host is the one the player reached the server by */
    String url(String host) {
        int port = server == null ? address.port() : server.getAddress().getPort();
        return "http://" + host + ":" + port + PATH;
    }

    static byte[] sha1(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(data);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-1 is not available", exception);
        }
    }

    static String hex(byte[] hash) {
        return HexFormat.of().formatHex(hash);
    }

    private void answer(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            byte[] body = pack;
            if (!method.equals("GET") && !method.equals("HEAD")) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            if (body == null || !exchange.getRequestURI().getPath().equals(PATH)) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            if (method.equals("HEAD")) {
                exchange.getResponseHeaders().set("Content-Length", Integer.toString(body.length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(body);
            }
        } finally {
            exchange.close();
        }
    }
}
