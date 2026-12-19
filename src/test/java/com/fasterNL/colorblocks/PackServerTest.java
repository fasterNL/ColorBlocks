package com.fasterNL.colorblocks;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackServerTest {

    private static final byte[] PACK = "zip bytes".getBytes(StandardCharsets.UTF_8);

    private final PackServer server = new PackServer(Logger.getLogger("PackServerTest"));

    @AfterEach
    void stop() {
        server.stop();
    }

    private static HttpURLConnection open(int port, String path, String method) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
        connection.setRequestMethod(method);
        return connection;
    }

    // So a player reaches both by one host
    @Test
    void addressIsOffOrThePortAboveTheServer() {
        assertEquals(PackServer.Address.OFF, PackServer.Address.of(false, 25565));
        assertEquals(new PackServer.Address(25566), PackServer.Address.of(true, 25565));
        assertTrue(PackServer.Address.of(true, 25565).enabled());
    }

    @Test
    void servesThePackAndNothingElse() throws Exception {
        int port = server.start(0);
        server.update(PACK);

        HttpURLConnection pack = open(port, PackServer.PATH, "GET");
        assertEquals(200, pack.getResponseCode());
        assertEquals("application/zip", pack.getContentType());
        try (InputStream input = pack.getInputStream()) {
            assertArrayEquals(PACK, input.readAllBytes());
        }
        assertEquals(404, open(port, "/../config.yml", "GET").getResponseCode());
        assertEquals(405, open(port, PackServer.PATH, "POST").getResponseCode());
    }

    @Test
    void nothingIsServedBeforeThePackIsBuilt() throws Exception {
        int port = server.start(0);

        assertFalse(server.serves());
        assertEquals(404, open(port, PackServer.PATH, "GET").getResponseCode());
    }

    @Test
    void updateTellsWhetherThePackChanged() {
        assertTrue(server.update(PACK));
        assertFalse(server.update(PACK.clone()));
        assertTrue(server.update("other".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void hashIsSha1() {
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d",
                PackServer.hex(PackServer.sha1("abc".getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void urlTakesTheFallbackHostWithoutAHost() {
        server.apply(PackServer.Address.OFF);

        assertEquals("http://localhost:0/ColorPack.zip", server.url("localhost"));
    }
}
