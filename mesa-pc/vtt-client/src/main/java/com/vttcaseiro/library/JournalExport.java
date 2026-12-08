package com.vttcaseiro.library;

import com.vttcaseiro.model.Handout;
import com.vttcaseiro.model.JournalLinks;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * O diario num arquivo HTML so (abre em qualquer navegador, sem o programa): indice, cada anotacao com a imagem
 * dentro do arquivo, os [[links]] funcionando, etiquetas e "Citada em". Pronto pra imprimir (cada pagina numa folha).
 */
public final class JournalExport {
    private JournalExport() {
    }

    /**
     * @param title   titulo do arquivo (ex.: nome da mesa)
     * @param pages   as anotacoes (sem repetir)
     * @param image   id da imagem -> "data:image/png;base64,..." (null = sem imagem)
     */
    public static String toHtml(String title, List<Handout> pages, Function<String, String> image) {
        return toHtml(title, pages, image, Function.identity(), "pt-BR");
    }

    /**
     * @param tr   tradutor dos textos fixos do arquivo (o que as pessoas escreveram fica como esta)
     * @param lang idioma do arquivo (atributo lang do HTML)
     */
    public static String toHtml(String title, List<Handout> pages, Function<String, String> image,
                                Function<String, String> tr, String lang) {
        List<Handout> list = new ArrayList<>(pages);
        list.removeIf(java.util.Objects::isNull);
        list.sort(Comparator.comparing((Handout h) -> JournalLinks.key(h.getTitle())));
        Map<Handout, String> anchors = new IdentityHashMap<>();
        for (int i = 0; i < list.size(); i++) anchors.put(list.get(i), "p" + (i + 1));

        StringBuilder sb = new StringBuilder(4096);
        String t = title == null || title.isBlank() ? tr.apply("Diário") : title.strip();
        sb.append("<!DOCTYPE html>\n<html lang=\"").append(esc(lang)).append("\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<title>").append(esc(t)).append(" - ").append(esc(tr.apply("Diário"))).append("</title>\n<style>\n")
                .append("body{font-family:Georgia,'Times New Roman',serif;max-width:780px;margin:24px auto;padding:0 16px;")
                .append("color:#222;background:#fbf8f1;line-height:1.5}\n")
                .append("h1{font-size:28px;margin-bottom:4px}h2{font-size:21px;margin:0 0 6px;border-bottom:1px solid #d8cfbd;padding-bottom:4px}\n")
                .append(".meta{color:#777;font-size:13px}.toc{columns:2;font-size:15px}.toc a{color:#7a4b12}\n")
                .append("section{background:#fff;border:1px solid #e3dccd;border-radius:8px;padding:14px 18px;margin:18px 0}\n")
                .append(".text{white-space:pre-wrap}a.link{color:#7a4b12}span.missing{color:#999;border-bottom:1px dotted #999}\n")
                .append(".tag{display:inline-block;font-size:12px;background:#eef3e6;color:#3d5a2a;border-radius:10px;padding:1px 8px;margin:0 4px 6px 0}\n")
                .append("img{max-width:100%;border-radius:6px;margin:6px 0}.cited{font-size:13px;color:#555;margin-top:10px}\n")
                .append("@media print{body{background:#fff;margin:0}section{break-inside:avoid-page;border:none;padding:0;margin:0 0 18px}")
                .append(".toc{columns:1}.noprint{display:none}}\n</style>\n</head>\n<body>\n")
                .append("<h1>").append(esc(t)).append("</h1>\n<div class=\"meta\">").append(esc(tr.apply("Diário exportado em ")))
                .append(LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")))
                .append(" · ").append(esc(tr.apply("Anotações: "))).append(list.size()).append("</div>\n");
        if (list.isEmpty()) {
            sb.append("<p>").append(esc(tr.apply("Nada no diário ainda."))).append("</p>\n");
        } else {
            sb.append("<h2 class=\"noprint\" style=\"margin-top:18px\">").append(esc(tr.apply("Índice"))).append("</h2>\n<div class=\"toc\">\n");
            for (Handout h : list) {
                sb.append("<div><a href=\"#").append(anchors.get(h)).append("\">").append(esc(h.getTitle())).append("</a>")
                        .append(h.getAuthor() != null ? " <span class=\"meta\">(" + esc(h.getAuthor()) + ")</span>" : "")
                        .append("</div>\n");
            }
            sb.append("</div>\n");
        }
        for (Handout h : list) {
            sb.append("<section id=\"").append(anchors.get(h)).append("\">\n<h2>").append(esc(h.getTitle())).append("</h2>\n");
            if (h.getAuthor() != null) sb.append("<div class=\"meta\">").append(esc(tr.apply("Escrita por: "))).append(esc(h.getAuthor())).append("</div>\n");
            if (!h.getTags().isEmpty()) {
                sb.append("<div>");
                for (String tag : h.getTags()) sb.append("<span class=\"tag\">#").append(esc(tag)).append("</span>");
                sb.append("</div>\n");
            }
            String img = h.getImageAssetId() == null || image == null ? null : image.apply(h.getImageAssetId());
            if (img != null && img.startsWith("data:image/")) sb.append("<img alt=\"\" src=\"").append(esc(img)).append("\">\n");
            sb.append("<div class=\"text\">");
            for (JournalLinks.Part p : JournalLinks.split(h.getText())) {
                if (!p.isLink()) {
                    sb.append(esc(p.text()));
                    continue;
                }
                Handout target = JournalLinks.find(p.target(), list);
                if (target != null) {
                    sb.append("<a class=\"link\" href=\"#").append(anchors.get(target)).append("\">").append(esc(p.text())).append("</a>");
                } else {
                    sb.append("<span class=\"missing\">").append(esc(p.text())).append("</span>");
                }
            }
            sb.append("</div>\n");
            List<Handout> cited = JournalLinks.citedBy(h, list);
            if (!cited.isEmpty()) {
                sb.append("<div class=\"cited\">").append(esc(tr.apply("Citada em: ")));
                for (int i = 0; i < cited.size(); i++) {
                    if (i > 0) sb.append(", ");
                    Handout c = cited.get(i);
                    sb.append("<a class=\"link\" href=\"#").append(anchors.get(c)).append("\">").append(esc(c.getTitle())).append("</a>");
                }
                sb.append("</div>\n");
            }
            sb.append("</section>\n");
        }
        sb.append("</body>\n</html>\n");
        return sb.toString();
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
