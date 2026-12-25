package be.circuitrgie;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Mise à jour via GitHub Releases (dépôt projet-in/circuit-rgie, v1.0.0
 * publiée). Aucun serveur propre, aucun compte : simple lecture de
 * releases/latest (les brouillons et pré-versions sont exclus par l'API).
 * C'est aussi le seul canal d'évolution des règles RGIE codées : une
 * nouvelle règle = nouvelle version de l'app relue par un humain,
 * jamais d'auto-modification des règles (voir RgieSource).
 * VERSION doit rester alignée avec VERSION_NAME/VERSION_CODE de
 * scripts/build-apk.sh à chaque publication.
 */
public final class UpdateChecker {
    public static final String REPO = "projet-in/circuit-rgie";
    public static final String VERSION = "1.1.0";
    private UpdateChecker() {}

    public static final class Update {
        public String tag;
        public String apkUrl;
        public boolean newer;
    }

    public static Update checkLatest() throws Exception {
        URL url = new URL("https://api.github.com/repos/" + REPO + "/releases/latest");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "CircuitRGIE/" + VERSION);
        if (c.getResponseCode() != 200)
            throw new Exception("GitHub HTTP " + c.getResponseCode()
                + " (dépôt/release pas encore publié ?)");
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        return parseRelease(sb.toString());
    }

    /** Analyse pure (testable) de la réponse JSON releases/latest. */
    static Update parseRelease(String json) { return parseRelease(json, VERSION); }

    static Update parseRelease(String json, String currentVersion) {
        Update u = new Update();
        Matcher tag = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        u.tag = tag.find() ? tag.group(1) : "";
        Matcher apk = Pattern.compile(
            "\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.apk)\"").matcher(json);
        u.apkUrl = apk.find() ? apk.group(1) : null;
        u.newer = compareVersions(u.tag.replaceFirst("^v", ""), currentVersion) > 0;
        return u;
    }

    static int compareVersions(String a, String b) {
        String[] pa = a.split("[^0-9]+"), pb = b.split("[^0-9]+");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int va = i < pa.length && !pa[i].isEmpty() ? Integer.parseInt(pa[i]) : 0;
            int vb = i < pb.length && !pb[i].isEmpty() ? Integer.parseInt(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }
}
