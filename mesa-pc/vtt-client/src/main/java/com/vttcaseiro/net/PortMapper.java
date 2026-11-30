package com.vttcaseiro.net;

import com.vttcaseiro.app.Log;

import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Abre a porta da mesa no roteador (UPnP), pra jogar pela internet sem VPN nem configurar nada na mao. So quando o
 * mestre marca a opcao. A abertura vale por pouco tempo e e renovada enquanto a mesa esta aberta; ao fechar, sai.
 * Tambem descobre se da certo: em internet com CGNAT (o endereco do roteador nao e publico) ninguem de fora chega,
 * e ai o jeito e a ponte, o playit ou uma VPN.
 */
public final class PortMapper {
    private static final Log log = Log.of(PortMapper.class);

    /** Por quanto tempo o roteador deixa aberto sem renovar (segundos). */
    static final int LEASE_SECONDS = 3600;
    private static final int MAX_BODY = 256 * 1024;

    /** O servico do roteador que abre portas. */
    record Gateway(URL control, String service, String localIp) {
    }

    /** Porta aberta: publicIp pode ser null (o roteador nao disse); reachable = da pra entrar de fora. */
    public record Mapping(String publicIp, int port, boolean reachable, String message) {
    }

    private Gateway gateway;
    private int mapped;
    private Thread renew;

    /** Abre a porta (demora alguns segundos: chamar fora da tela). */
    public synchronized Mapping open(int port) throws IOException {
        close();
        Gateway gw = discover();
        if (gw == null) {
            throw new IOException("o roteador não respondeu. O UPnP pode estar desligado nas configurações dele: ligue o "
                    + "UPnP ou abra a porta " + port + " (TCP) na mão");
        }
        return open(gw, port);
    }

    synchronized Mapping open(Gateway gw, int port) throws IOException {
        String ip = null;
        try {
            ip = value(soap(gw, "GetExternalIPAddress", ""), "NewExternalIPAddress");
        } catch (IOException ex) {
            log.info("Roteador não informou o endereço da internet: " + ex.getMessage());
        }
        add(gw, port);
        gateway = gw;
        mapped = port;
        Thread t = new Thread(() -> {
            try {
                while (true) {
                    Thread.sleep(LEASE_SECONDS * 1000L / 2);
                    synchronized (PortMapper.this) {
                        if (gateway != gw || mapped != port) return;
                        add(gw, port);
                    }
                }
            } catch (InterruptedException done) {
                Thread.currentThread().interrupt();
            } catch (IOException ex) {
                log.warn("O roteador não renovou a porta " + port + ": " + ex.getMessage());
            }
        }, "roteador-porta");
        t.setDaemon(true);
        t.start();
        renew = t;
        boolean known = ip != null && !ip.isBlank();
        boolean reachable = known && isPublic(ip);
        String message = !known ? "Porta " + port + " aberta no roteador, mas ele não informou o endereço da internet."
                : reachable ? "Porta aberta no roteador. Endereço pra internet: " + ip + ":" + port
                : "O roteador abriu a porta, mas a sua internet usa CGNAT (um endereço dividido com outras casas) ou há "
                + "outro roteador antes deste: ninguém de fora consegue chegar. Use a ponte, o playit ou uma VPN, ou peça "
                + "um IP público ao provedor.";
        log.info("Roteador: " + (reachable ? "porta aberta" : known ? "endereço não é público (CGNAT?)" : "endereço desconhecido"));
        return new Mapping(known ? ip : null, port, reachable, message);
    }

    /** Fecha a porta que este programa abriu. */
    public synchronized void close() {
        if (renew != null) renew.interrupt();
        renew = null;
        Gateway gw = gateway;
        gateway = null;
        if (gw == null) return;
        try {
            soap(gw, "DeletePortMapping", "<NewRemoteHost></NewRemoteHost><NewExternalPort>" + mapped
                    + "</NewExternalPort><NewProtocol>TCP</NewProtocol>");
        } catch (IOException ex) {
            log.info("A porta fecha sozinha no roteador em até 1 hora: " + ex.getMessage());
        }
    }

    /** Fecha em segundo plano (o roteador pode demorar a responder). */
    public void closeLater() {
        Thread t = new Thread(this::close, "roteador-fecha");
        t.setDaemon(false); // ao sair do programa, espera um pouco pra nao deixar a porta aberta
        t.start();
    }

    private static void add(Gateway gw, int port) throws IOException {
        soap(gw, "AddPortMapping", "<NewRemoteHost></NewRemoteHost><NewExternalPort>" + port + "</NewExternalPort>"
                + "<NewProtocol>TCP</NewProtocol><NewInternalPort>" + port + "</NewInternalPort><NewInternalClient>"
                + gw.localIp + "</NewInternalClient><NewEnabled>1</NewEnabled><NewPortMappingDescription>Customizr"
                + "</NewPortMappingDescription><NewLeaseDuration>" + LEASE_SECONDS + "</NewLeaseDuration>");
    }

    /** Endereco alcancavel pela internet? (nao e de rede local, CGNAT nem reservado) */
    static boolean isPublic(String ip) {
        if (ip == null || !ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return false;
        int[] p = new int[4];
        String[] parts = ip.split("\\.");
        for (int i = 0; i < 4; i++) {
            p[i] = Integer.parseInt(parts[i]);
            if (p[i] > 255) return false;
        }
        if (p[0] == 0 || p[0] == 10 || p[0] == 127 || p[0] >= 224) return false;
        if (p[0] == 100 && p[1] >= 64 && p[1] < 128) return false; // CGNAT
        if (p[0] == 169 && p[1] == 254) return false;
        if (p[0] == 172 && p[1] >= 16 && p[1] < 32) return false;
        return !(p[0] == 192 && p[1] == 168);
    }

    private static Gateway discover() throws IOException {
        String ask = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\n"
                + "ST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n";
        byte[] data = ask.getBytes(StandardCharsets.US_ASCII);
        // pergunta por cada placa de rede: com uma VPN ligada, a padrao pode nao ser a do roteador
        for (InetAddress local : localAddresses()) {
            try (DatagramSocket s = new DatagramSocket(new InetSocketAddress(local, 0))) {
                s.setSoTimeout(2500);
                s.send(new DatagramPacket(data, data.length, InetAddress.getByName("239.255.255.250"), 1900));
                long end = System.currentTimeMillis() + 2500;
                while (System.currentTimeMillis() < end) {
                    DatagramPacket answer = new DatagramPacket(new byte[2048], 2048);
                    s.receive(answer);
                    Gateway gw = describe(new String(answer.getData(), 0, answer.getLength(), StandardCharsets.ISO_8859_1),
                            answer.getAddress(), local.getHostAddress());
                    if (gw != null) return gw;
                }
            } catch (SocketTimeoutException none) {
                // ninguem nesta rede
            } catch (IOException ex) {
                log.info("Procurando o roteador por " + local.getHostAddress() + ": " + ex.getMessage());
            }
        }
        return null;
    }

    private static List<InetAddress> localAddresses() throws IOException {
        List<InetAddress> out = new ArrayList<>();
        var all = java.net.NetworkInterface.getNetworkInterfaces();
        while (all != null && all.hasMoreElements()) {
            var ni = all.nextElement();
            if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
            var addresses = ni.getInetAddresses();
            while (addresses.hasMoreElements()) {
                InetAddress a = addresses.nextElement();
                if (a instanceof Inet4Address && a.isSiteLocalAddress()) out.add(a);
            }
        }
        return out;
    }

    private static final Pattern LOCATION = Pattern.compile("(?im)^LOCATION:\\s*(\\S+)\\s*$");

    /** Le a descricao do aparelho que respondeu; null se nao for um roteador que abre portas. */
    static Gateway describe(String answer, InetAddress from, String localIp) {
        try {
            Matcher m = LOCATION.matcher(answer);
            if (!m.find()) return null;
            URL where = URI.create(m.group(1)).toURL();
            // so fala com quem respondeu: a resposta nao pode mandar o programa pra outro endereco
            if (!"http".equals(where.getProtocol()) || !InetAddress.getByName(where.getHost()).equals(from)) return null;
            HttpURLConnection con = (HttpURLConnection) where.openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(3000);
            con.setReadTimeout(4000);
            String xml;
            try (InputStream in = con.getInputStream()) {
                xml = new String(in.readNBytes(MAX_BODY), StandardCharsets.UTF_8);
            } finally {
                con.disconnect();
            }
            return parse(xml, where, localIp);
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    private static final Pattern SERVICE = Pattern.compile("<service>(.*?)</service>", Pattern.DOTALL);

    static Gateway parse(String xml, URL where, String localIp) throws IOException {
        Matcher m = SERVICE.matcher(xml);
        while (m.find()) {
            String type = value(m.group(1), "serviceType");
            String control = value(m.group(1), "controlURL");
            if (type == null || control == null
                    || !type.matches("urn:schemas-upnp-org:service:WAN(IP|PPP)Connection:\\d")) continue;
            try {
                URL url = where.toURI().resolve(control).toURL();
                if (!"http".equals(url.getProtocol()) || !url.getHost().equals(where.getHost())) continue;
                return new Gateway(url, type, localIp);
            } catch (java.net.URISyntaxException | IllegalArgumentException ex) {
                // endereco estranho: tenta o proximo servico
            }
        }
        return null;
    }

    private static String soap(Gateway gw, String action, String args) throws IOException {
        byte[] body = ("<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" + action + " xmlns:u=\""
                + gw.service + "\">" + args + "</u:" + action + "></s:Body></s:Envelope>").getBytes(StandardCharsets.UTF_8);
        HttpURLConnection con = (HttpURLConnection) gw.control.openConnection();
        try {
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(4000);
            con.setReadTimeout(6000);
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"");
            con.setRequestProperty("SOAPAction", "\"" + gw.service + "#" + action + "\"");
            con.getOutputStream().write(body);
            int code = con.getResponseCode();
            String answer = "";
            try (InputStream in = code == 200 ? con.getInputStream() : con.getErrorStream()) {
                if (in != null) answer = new String(in.readNBytes(MAX_BODY), StandardCharsets.UTF_8);
            }
            if (code == 200) return answer;
            String error = value(answer, "errorCode");
            throw new IOException("718".equals(error) ? "essa porta já está em uso no roteador por outro aparelho; troque a porta da mesa"
                    : "725".equals(error) ? "este roteador só aceita abertura permanente; abra a porta na mão"
                    : "606".equals(error) ? "o roteador não deixou abrir a porta (UPnP sem permissão)"
                    : "o roteador recusou (erro " + (error != null ? error : String.valueOf(code)) + ")");
        } finally {
            con.disconnect();
        }
    }

    private static String value(String xml, String tag) {
        Matcher m = Pattern.compile("<" + tag + "(?:\\s[^>]*)?>\\s*([^<]*?)\\s*</" + tag + ">").matcher(xml);
        return m.find() ? m.group(1) : null;
    }
}
