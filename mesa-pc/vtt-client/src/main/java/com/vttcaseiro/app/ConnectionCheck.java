package com.vttcaseiro.app;

import com.vttcaseiro.relay.RelayInvite;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * "Testar minha conexao": confere a internet, os nomes de site (DNS), o servidor online do programa e a mesa em que a
 * pessoa esta, e diz em portugues o que esta errado. Sem tela aqui (a janela fica no Main), pra dar pra testar.
 */
public final class ConnectionCheck {

    public enum Level { OK, AVISO, FALHOU, INFO }

    public record Item(String title, Level level, String detail) {
    }

    /** O jeito de alcancar a rede (nos testes, um falso). */
    public interface Probe {
        /** Abre e fecha uma conexao; devolve quanto demorou, em ms. */
        long connectMs(String host, int port, int timeoutMs) throws IOException;

        /** Acha o endereco de um nome de site (DNS). */
        void resolve(String host) throws IOException;
    }

    /** O de verdade. */
    public static final Probe NETWORK = new Probe() {
        @Override
        public long connectMs(String host, int port, int timeoutMs) throws IOException {
            long start = System.nanoTime();
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(host, port), timeoutMs);
            }
            return Math.max(1, (System.nanoTime() - start) / 1_000_000);
        }

        @Override
        public void resolve(String host) throws IOException {
            InetAddress.getByName(host);
        }
    };

    /** Como esta a mesa agora (o Main preenche). */
    public record Status(boolean connected, boolean hosting, String place, String directHost, int directPort,
                         long roundTripMs) {
        public static Status none() {
            return new Status(false, false, null, null, 0, -1);
        }
    }

    static final int TIMEOUT_MS = 4000;
    static final long SLOW_INTERNET_MS = 300;
    static final long GOOD_TABLE_MS = 150;
    static final long SLOW_TABLE_MS = 400;

    private ConnectionCheck() {
    }

    public static List<Item> run(Probe probe, Optional<RelayInvite.Address> cloud, Status status) {
        List<Item> out = new ArrayList<>();
        // 1. internet: dois enderecos bem conhecidos (um pode estar bloqueado na rede da pessoa)
        long internet = -1;
        for (String[] target : new String[][] {{"1.1.1.1", "443"}, {"8.8.8.8", "53"}}) {
            try {
                internet = probe.connectMs(target[0], Integer.parseInt(target[1]), TIMEOUT_MS);
                break;
            } catch (IOException ex) {
                // tenta o proximo
            }
        }
        boolean online = internet >= 0;
        if (!online) {
            out.add(new Item("Internet", Level.FALHOU, "O computador não está alcançando a internet. Confira o Wi-Fi ou o "
                    + "cabo e se outros sites abrem. Mesas só neste computador continuam funcionando."));
        } else if (internet > SLOW_INTERNET_MS) {
            out.add(new Item("Internet", Level.AVISO, "Funciona, mas está lenta (" + internet + " ms pra responder). "
                    + "Downloads e outros programas usando a internet atrapalham."));
        } else {
            out.add(new Item("Internet", Level.OK, "Funcionando (" + internet + " ms)."));
        }

        // 2. nomes de site
        if (online) {
            try {
                probe.resolve("github.com");
                out.add(new Item("Nomes de site (DNS)", Level.OK, "Funcionando."));
            } catch (IOException ex) {
                out.add(new Item("Nomes de site (DNS)", Level.FALHOU, "A internet chega, mas o computador não acha os sites "
                        + "pelo nome. Desligue e ligue o roteador; se continuar, troque o DNS do Windows pra 1.1.1.1."));
            }
        }

        // 3. servidor online do programa
        if (cloud.isEmpty()) {
            out.add(new Item("Servidor online", Level.INFO, "Este programa não tem servidor online configurado."));
        } else if (!online) {
            out.add(new Item("Servidor online", Level.INFO, "Não testado (sem internet)."));
        } else {
            RelayInvite.Address a = cloud.get();
            try {
                long ms = probe.connectMs(a.host(), a.port(), TIMEOUT_MS);
                out.add(new Item("Servidor online", ms > SLOW_TABLE_MS ? Level.AVISO : Level.OK,
                        ms > SLOW_TABLE_MS ? "Respondeu, mas demorou (" + ms + " ms)." : "Respondendo (" + ms + " ms)."));
            } catch (IOException ex) {
                out.add(new Item("Servidor online", Level.FALHOU, "O servidor online não respondeu. Ele pode estar fora "
                        + "do ar ou reiniciando: tente de novo em alguns minutos. Se só aqui não funciona, um antivírus "
                        + "ou a rede (de trabalho, faculdade) pode estar bloqueando."));
            }
        }

        // 4. a mesa em que estou
        if (!status.connected()) {
            out.add(new Item("Mesa", Level.INFO, status.hosting() ? "Você está hospedando, mas sem conexão com a própria mesa."
                    : "Você não está numa mesa online agora."));
        } else {
            String where = status.place() == null || status.place().isBlank() ? "" : " (" + status.place() + ")";
            if (status.hosting()) {
                out.add(new Item("Mesa", Level.OK, "Você está hospedando esta mesa" + where + "."));
            } else if (status.roundTripMs() < 0) {
                out.add(new Item("Mesa", Level.INFO, "Conectado" + where + "; a demora ainda não foi medida."));
            } else if (status.roundTripMs() <= GOOD_TABLE_MS) {
                out.add(new Item("Mesa", Level.OK, "Conectado" + where + ", demora boa (" + status.roundTripMs() + " ms)."));
            } else if (status.roundTripMs() <= SLOW_TABLE_MS) {
                out.add(new Item("Mesa", Level.AVISO, "Conectado" + where + ", um pouco lento (" + status.roundTripMs()
                        + " ms). Dá pra jogar; os movimentos podem chegar com atraso."));
            } else {
                out.add(new Item("Mesa", Level.AVISO, "Conectado" + where + ", mas lento (" + status.roundTripMs()
                        + " ms): tokens e dados vão chegar atrasados. Se puder, use cabo em vez de Wi-Fi."));
            }
            if (!status.hosting() && status.directHost() != null && !status.directHost().isBlank() && online) {
                try {
                    long ms = probe.connectMs(status.directHost(), status.directPort(), TIMEOUT_MS);
                    out.add(new Item("Computador do mestre", Level.OK, "Aceitando conexões (" + ms + " ms)."));
                } catch (IOException ex) {
                    out.add(new Item("Computador do mestre", Level.AVISO, "Não aceitou uma conexão nova agora. Se você "
                            + "cair, talvez não consiga voltar: peça pro mestre conferir a porta ou usar o servidor online."));
                }
            }
        }
        return out;
    }

    /** Uma frase pro topo da janela: o primeiro problema, ou que esta tudo bem. */
    public static String summary(List<Item> items) {
        for (Item i : items) if (i.level() == Level.FALHOU) return "Problema: " + i.title().toLowerCase(java.util.Locale.ROOT) + ".";
        for (Item i : items) if (i.level() == Level.AVISO) return "Funciona, com um aviso: " + i.title().toLowerCase(java.util.Locale.ROOT) + ".";
        return "Tudo certo com a conexão.";
    }

    /** Em texto, pra copiar (e pro relatorio de erro). */
    public static String asText(List<Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items) {
            String mark = switch (i.level()) {
                case OK -> "[ok]";
                case AVISO -> "[aviso]";
                case FALHOU -> "[falhou]";
                case INFO -> "[-]";
            };
            sb.append(mark).append(' ').append(i.title()).append(": ").append(i.detail()).append('\n');
        }
        return sb.toString();
    }
}
