import br.xtream.app.UpdateChecker;

/** Testes no host: comparacao de versao, parse do JSON e resumo. */
public class TestUpdateChecker {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "OK   " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        check("v1.1.3 > 1.1.2", UpdateChecker.isNewer("v1.1.3", "1.1.2"));
        check("v1.1.2 = 1.1.2", !UpdateChecker.isNewer("v1.1.2", "1.1.2"));
        check("v1.1.1 < 1.1.2", !UpdateChecker.isNewer("v1.1.1", "1.1.2"));
        check("v1.2 > 1.1.9", UpdateChecker.isNewer("v1.2", "1.1.9"));
        check("v2.0.0 > 1.9.9", UpdateChecker.isNewer("v2.0.0", "1.9.9"));
        check("v1.1.10 > 1.1.9", UpdateChecker.isNewer("v1.1.10", "1.1.9"));
        check("beta < release", !UpdateChecker.isNewer("v1.1.3-beta", "1.1.3"));
        check("release > beta", UpdateChecker.isNewer("v1.1.3", "1.1.3-beta"));
        check("lixo nao quebra", !UpdateChecker.isNewer("", "1.1.2")
                && !UpdateChecker.isNewer(null, "1.1.2"));

        String json = "{\"url\":\"https://api.github.com/x\","
                + "\"html_url\":\"https://github.com/Lumzns/Xtream/releases/tag/v1.1.3\","
                + "\"tag_name\":\"v1.1.3\",\"name\":\"Xtream v1.1.3\","
                + "\"draft\":false,\"prerelease\":false,"
                + "\"body\":\"## Novidades\\n\\n- Presets **novos**\\n- IP grande\","
                + "\"assets\":[{\"name\":\"Xtream-v1.1.3-publico.apk\"}]}";
        UpdateChecker.Release r = UpdateChecker.parseRelease(json);
        check("parse tag", r != null && "v1.1.3".equals(r.tag));
        check("parse name (nao asset)", r != null && "Xtream v1.1.3".equals(r.name));
        check("parse url", r != null && r.htmlUrl.endsWith("/tag/v1.1.3"));
        check("parse body", r != null && r.body.contains("Presets"));

        String draft = json.replace("\"draft\":false", "\"draft\":true");
        check("draft ignorado", UpdateChecker.parseRelease(draft) == null);
        String evil = json.replace("https://github.com/Lumzns/Xtream/releases/tag/v1.1.3",
                "https://exemplo.com/evil");
        check("url fora do repo ignorada", UpdateChecker.parseRelease(evil) == null);
        check("json invalido", UpdateChecker.parseRelease("nada") == null);

        String summary = UpdateChecker.summarize(r.body, 600);
        check("resumo sem markdown", summary.contains("\u2022 Presets novos")
                && !summary.contains("**") && !summary.contains("#"));
        String longBody = "";
        for (int i = 0; i < 200; i++) longBody += "linha " + i + "\n";
        check("resumo limitado",
                UpdateChecker.summarize(longBody, 600).length() <= 601);

        if (failures > 0) {
            System.out.println("FALHOU: " + failures);
            System.exit(1);
        }
        System.out.println("UNIT OK");
    }
}
