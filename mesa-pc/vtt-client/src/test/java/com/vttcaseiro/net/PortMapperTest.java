package com.vttcaseiro.net;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** Abrir a porta no roteador, com um roteador de mentira (nao mexe no de verdade). */
class PortMapperTest {

    private static final String DEVICE = "<root><serviceList><service><serviceType>urn:schemas-upnp-org:service:Layer3Forwarding:1"
            + "</serviceType><controlURL>/l3</controlURL></service><service>"
            + "<serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType><controlURL>/ctl</controlURL></service></serviceList></root>";

    /** Roteador de mentira: um pedido HTTP por conexao. */
    private static final class FakeRouter implements AutoCloseable {
        final ServerSocket server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"));
        final List<String> requests = new CopyOnWriteArrayList<>();
        volatile String ip = "200.100.50.25";
        volatile String error;

        FakeRouter() throws IOException {
            Thread t = new Thread(() -> {
                while (!server.isClosed()) {
                    try (Socket s = server.accept()) {
                        WebGateway.Request r = WebGateway.readRequest(s.getInputStream());
                        int len = Integer.parseInt(r.headers().getOrDefault("content-length", "0"));
                        String body = new String(s.getInputStream().readNBytes(len), StandardCharsets.UTF_8);
                        requests.add(r.headers().getOrDefault("soapaction", r.path()) + " " + body);
                        String out = r.path().equals("/dev.xml") ? DEVICE
                                : error != null && body.contains("AddPortMapping") ? "<errorCode>" + error + "</errorCode>"
                                : "<NewExternalIPAddress>" + ip + "</NewExternalIPAddress>";
                        int code = out.startsWith("<errorCode>") ? 500 : 200;
                        byte[] b = out.getBytes(StandardCharsets.UTF_8);
                        s.getOutputStream().write(("HTTP/1.1 " + code + " x\r\nContent-Length: " + b.length
                                + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                        s.getOutputStream().write(b);
                    } catch (IOException ignored) {
                        // fechou
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        PortMapper.Gateway found() throws IOException {
            return PortMapper.describe("HTTP/1.1 200 OK\r\nLocation: http://127.0.0.1:" + server.getLocalPort()
                    + "/dev.xml\r\n\r\n", InetAddress.getByName("127.0.0.1"), "192.168.0.10");
        }

        @Override
        public void close() throws IOException {
            server.close();
        }
    }

    @Test
    void opensWithAnEndDateAndClosesWhatItOpened() throws Exception {
        try (FakeRouter router = new FakeRouter()) {
            PortMapper mapper = new PortMapper();
            PortMapper.Mapping m = mapper.open(router.found(), 55055);
            assertTrue(m.reachable());
            assertTrue(m.message().contains("200.100.50.25:55055"), m.message());
            String add = router.requests.stream().filter(r -> r.contains("AddPortMapping")).findFirst().orElseThrow();
            assertTrue(add.contains("<NewInternalClient>192.168.0.10<") && add.contains("<NewExternalPort>55055<"), add);
            assertTrue(add.contains("<NewLeaseDuration>3600<"), "nunca aberta pra sempre");
            mapper.close();
            assertTrue(router.requests.stream().anyMatch(r -> r.contains("DeletePortMapping") && r.contains("55055")));
            int n = router.requests.size();
            mapper.close();
            assertEquals(n, router.requests.size(), "so fecha uma vez");
        }
    }

    @Test
    void explainsCgnatAndRefusals() throws Exception {
        try (FakeRouter router = new FakeRouter()) {
            router.ip = "100.72.1.2";
            PortMapper mapper = new PortMapper();
            PortMapper.Mapping m = mapper.open(router.found(), 55055);
            assertFalse(m.reachable());
            assertTrue(m.message().contains("CGNAT"), m.message());
            mapper.close();
            router.error = "718";
            IOException ex = assertThrows(IOException.class, () -> new PortMapper().open(router.found(), 55055));
            assertTrue(ex.getMessage().contains("já está em uso"), ex.getMessage());
        }
    }

    @Test
    void onlyTalksToWhoAnswered() throws Exception {
        assertNull(PortMapper.describe("LOCATION: http://127.0.0.1:1/x\r\n", InetAddress.getByName("192.168.0.1"), "192.168.0.10"));
        assertNull(PortMapper.describe("LOCATION: file:///c:/x\r\n", InetAddress.getByName("127.0.0.1"), "x"));
        assertNull(PortMapper.describe("nada", InetAddress.getByName("127.0.0.1"), "x"));
        assertNull(PortMapper.parse(DEVICE.replace("/ctl", "http://exemplo.com/ctl"), URI.create("http://192.168.0.1/d").toURL(), "x"));
    }

    @Test
    void knowsWhichAddressesCanBeReachedFromOutside() {
        for (String ip : new String[]{"10.0.0.1", "172.20.1.1", "192.168.1.1", "100.64.0.1", "100.127.9.9", "169.254.1.1",
                "127.0.0.1", "0.0.0.0", "300.1.1.1", "", "abc"}) {
            assertFalse(PortMapper.isPublic(ip), ip);
        }
        for (String ip : new String[]{"200.1.2.3", "100.63.1.1", "100.128.0.1", "172.32.0.1", "26.102.1.1"}) {
            assertTrue(PortMapper.isPublic(ip), ip);
        }
    }
}
