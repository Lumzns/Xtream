package br.xtream.app;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Aviso de atualizacao: consulta a release publica mais recente do
 * Xtream no GitHub (API publica, sem conta e sem token) e compara a
 * tag com a versao instalada. Sem dependencia de Android para poder
 * testar a logica de versao/JSON no host (tests/TestUpdateChecker).
 */
public final class UpdateChecker {
    public static final String LATEST_URL =
            "https://api.github.com/repos/Lumzns/Xtream/releases/latest";
    public static final String RELEASES_PREFIX =
            "https://github.com/Lumzns/Xtream/releases/";

    private UpdateChecker() {}

    public static final class Release {
        public final String tag;
        public final String name;
        public final String body;
        public final String htmlUrl;

        Release(String tag, String name, String body, String htmlUrl) {
            this.tag = tag;
            this.name = name;
            this.body = body;
            this.htmlUrl = htmlUrl;
        }
    }

    /** Busca a release mais recente. Lanca excecao em qualquer falha. */
    public static Release fetchLatest() throws Exception {
        HttpURLConnection conn =
                (HttpURLConnection) new URL(LATEST_URL).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "Xtream-Android");
        try {
            int code = conn.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            StringBuilder sb = new StringBuilder();
            InputStream in = conn.getInputStream();
            BufferedReader reader =
                    new BufferedReader(new InputStreamReader(in, "UTF-8"));
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) > 0) sb.append(buf, 0, n);
            reader.close();
            Release release = parseRelease(sb.toString());
            if (release == null) throw new Exception("Resposta invalida");
            return release;
        } finally {
            conn.disconnect();
        }
    }

    /** Extrai tag/nome/corpo/url do JSON da API. Null se invalido. */
    public static Release parseRelease(String json) {
        if (json == null) return null;
        if (jsonBoolean(json, "draft") || jsonBoolean(json, "prerelease")) {
            return null;
        }
        String tag = jsonString(json, "tag_name");
        String htmlUrl = jsonString(json, "html_url");
        if (tag == null || tag.length() == 0) return null;
        if (htmlUrl == null || !htmlUrl.startsWith(RELEASES_PREFIX)) return null;
        String name = jsonString(json, "name");
        String body = jsonString(json, "body");
        return new Release(tag, name != null ? name : tag,
                body != null ? body : "", htmlUrl);
    }

    public static boolean isNewer(String latestTag, String currentVersion) {
        return compareVersions(latestTag, currentVersion) > 0;
    }

    /**
     * Compara versoes tipo "v1.1.3" x "1.1.2": numeros separados por
     * ponto; sufixo apos '-' (ex.: -beta) conta como versao menor que
     * a mesma versao sem sufixo. Retorna >0, 0 ou <0.
     */
    public static int compareVersions(String a, String b) {
        int[] pa = parseVersion(a);
        int[] pb = parseVersion(b);
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? pa[i] : 0;
            int vb = i < pb.length ? pb[i] : 0;
            if (va != vb) return va > vb ? 1 : -1;
        }
        boolean aPre = hasSuffix(a);
        boolean bPre = hasSuffix(b);
        if (aPre == bPre) return 0;
        return aPre ? -1 : 1;
    }

    private static boolean hasSuffix(String v) {
        return v != null && v.indexOf('-') >= 0;
    }

    private static int[] parseVersion(String v) {
        if (v == null) return new int[0];
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        int plus = s.indexOf('+');
        if (plus >= 0) s = s.substring(0, plus);
        if (s.length() == 0) return new int[0];
        String[] parts = s.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String digits = "";
            for (int j = 0; j < parts[i].length(); j++) {
                char c = parts[i].charAt(j);
                if (c >= '0' && c <= '9') digits += c;
                else break;
            }
            try {
                out[i] = digits.length() == 0 ? 0 : Integer.parseInt(digits);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    /** Resumo do corpo da release: sem markdown basico, com limite. */
    public static String summarize(String body, int maxChars) {
        if (body == null) return "";
        String text = body.replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\n")) {
            String t = line.trim();
            while (t.startsWith("#")) t = t.substring(1).trim();
            if (t.startsWith("* ") || t.startsWith("- ")) {
                t = "\u2022 " + t.substring(2);
            }
            t = t.replace("**", "").replace("__", "").replace("`", "");
            if (t.length() == 0) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                    sb.append('\n');
                }
                continue;
            }
            if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
                sb.append('\n');
            }
            sb.append(t);
        }
        String out = sb.toString().trim();
        if (out.length() > maxChars) {
            out = out.substring(0, maxChars).trim() + "\u2026";
        }
        return out;
    }

    // ------------------------------------------------- JSON minimo

    private static boolean jsonBoolean(String json, String key) {
        int i = findKey(json, key);
        if (i < 0) return false;
        return json.startsWith("true", i);
    }

    private static String jsonString(String json, String key) {
        int i = findKey(json, key);
        if (i < 0 || i >= json.length() || json.charAt(i) != '"') return null;
        StringBuilder sb = new StringBuilder();
        for (int j = i + 1; j < json.length(); j++) {
            char c = json.charAt(j);
            if (c == '"') return sb.toString();
            if (c == '\\' && j + 1 < json.length()) {
                char e = json.charAt(++j);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u':
                        if (j + 4 < json.length()) {
                            try {
                                sb.append((char) Integer.parseInt(
                                        json.substring(j + 1, j + 5), 16));
                                j += 4;
                            } catch (NumberFormatException ex) {
                                sb.append('u');
                            }
                        }
                        break;
                    default: sb.append(e); break;
                }
            } else {
                sb.append(c);
            }
        }
        return null;
    }

    /** Posicao do valor de "key": no JSON, ou -1. */
    private static int findKey(String json, String key) {
        String needle = "\"" + key + "\"";
        int from = 0;
        while (true) {
            int i = json.indexOf(needle, from);
            if (i < 0) return -1;
            int j = i + needle.length();
            while (j < json.length()
                    && (json.charAt(j) == ' ' || json.charAt(j) == '\t')) j++;
            if (j < json.length() && json.charAt(j) == ':') {
                j++;
                while (j < json.length()
                        && (json.charAt(j) == ' ' || json.charAt(j) == '\t'
                        || json.charAt(j) == '\n' || json.charAt(j) == '\r')) j++;
                return j;
            }
            from = i + needle.length();
        }
    }
}
