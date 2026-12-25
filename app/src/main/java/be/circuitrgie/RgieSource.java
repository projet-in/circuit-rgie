package be.circuitrgie;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Surveillance de la source officielle du RGIE (SPF Économie).
 *
 * Mécanisme HONNÊTE, sans fausse auto-magie :
 *  - l'app lit automatiquement (au lancement, max 1 fois/24 h, et sur
 *    demande via le bouton « RGIE officiel ») la page officielle du SPF
 *    Économie qui publie les Livres 1, 2 et 3 du RGIE ;
 *  - elle détecte un changement de cette page (requête conditionnelle
 *    ETag / Last-Modified, sinon empreinte SHA-256 du texte normalisé) ;
 *  - si la page a changé, elle ALERTE : les règles codées dans l'app ne
 *    sont PAS modifiées automatiquement. Une nouvelle règle du RGIE ne
 *    peut entrer dans l'app que par une mise à jour de l'app, relue et
 *    validée par un humain (voir UpdateChecker / GitHub Releases) ;
 *  - si la lecture est impossible (pas de réseau, protection anti-robot
 *    du site, page inattendue), elle le dit : « non vérifiable », jamais
 *    « à jour ». Le bouton permet d'ouvrir la page officielle dans le
 *    navigateur pour vérifier à l'œil.
 *
 * Référence versionnée des règles codées dans cette version de l'app :
 * voir les constantes RGIE_* ci-dessous. À mettre à jour à chaque
 * relecture humaine du texte officiel, en même temps que Engine.
 */
public final class RgieSource {
    private RgieSource() {}

    /** Page officielle SPF Économie (Livres 1, 2 et 3 du RGIE). */
    public static final String OFFICIAL_PAGE_URL =
        "https://economie.fgov.be/fr/publications/reglement-general-sur-les";

    // --- Référence RGIE connue / relue pour les règles codées (Engine) ---
    // Source : page officielle ci-dessus, consultée le 25/12/2026.
    // Livre 1 version 07 du 15/09/2026 (AR du 13/08/2026, applicable
    // 01/11/2026 : fin de l'obligation de sceller le différentiel général).
    // Version 06 (AR du 06/10/2025, applicable 01/04/2026 : courant
    // continu / batteries / PV, terminologie). D'après les résumés
    // officiels, ni la v06 ni la v07 ne modifient les règles simplifiées
    // codées dans Engine (8 points, calibres, 30/300 mA) ; ce n'est pas
    // une relecture article par article du Livre 1 complet.
    public static final String RGIE_BOOK = "Livre 1 (basse et très basse tension)";
    public static final String RGIE_VERSION = "07";
    public static final String RGIE_VERSION_DATE = "15/09/2026";
    public static final String RGIE_AR = "arrêté royal du 13/08/2026";
    public static final String RGIE_APPLICABLE_FROM = "01/11/2026";
    public static final String RULES_REVIEWED_ON = "25/12/2026";

    public static String rulesReferenceLabel() {
        return "Règles simplifiées codées — référence RGIE connue : " + RGIE_BOOK
            + ", version " + RGIE_VERSION + " du " + RGIE_VERSION_DATE
            + " (" + RGIE_AR + ", applicable dès le " + RGIE_APPLICABLE_FROM + ").";
    }

    public enum State {
        /** Première lecture réussie : empreinte de référence enregistrée. */
        BASELINE,
        /** Page inchangée depuis la référence (304 ou même empreinte). */
        UNCHANGED,
        /** Page modifiée depuis la référence : alerte, règles non mises à jour. */
        CHANGED,
        /** Lecture impossible ou page inattendue : on ne sait pas. */
        UNVERIFIABLE
    }

    public static final class Result {
        public State state;
        public String detail = "";        // explication lisible
        public String etag;               // à conserver pour la prochaine requête
        public String lastModified;       // idem
        public String sha256;             // empreinte du texte normalisé
        public String latestArMention;    // 1er « arrêté royal du … » vu sur la page
        public List<String> downloadLinks = new ArrayList<>(); // PDF officiels liés
    }

    private static final int MAX_BYTES = 4 * 1024 * 1024;

    /**
     * Lit la page officielle et compare à la référence précédente.
     * previousSha256 / previousEtag / previousLastModified peuvent être null
     * (première lecture). Ne lève pas : tout échec donne UNVERIFIABLE.
     */
    public static Result check(String previousSha256, String previousEtag,
                               String previousLastModified) {
        Result r = new Result();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(OFFICIAL_PAGE_URL).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Accept", "text/html");
            c.setRequestProperty("User-Agent", "CircuitRGIE/" + UpdateChecker.VERSION);
            if (previousEtag != null && !previousEtag.isEmpty())
                c.setRequestProperty("If-None-Match", previousEtag);
            if (previousLastModified != null && !previousLastModified.isEmpty())
                c.setRequestProperty("If-Modified-Since", previousLastModified);
            int code = c.getResponseCode();
            r.etag = c.getHeaderField("ETag");
            r.lastModified = c.getHeaderField("Last-Modified");
            if (code == 304) {
                r.state = State.UNCHANGED;
                r.sha256 = previousSha256;
                r.detail = "Page officielle inchangée (réponse 304 du serveur).";
                return r;
            }
            if (code != 200) {
                r.state = State.UNVERIFIABLE;
                r.detail = "Le site du SPF Économie répond HTTP " + code
                    + " : lecture impossible, état du RGIE non vérifié.";
                return r;
            }
            String html = readAll(c.getInputStream());
            return analyse(html, previousSha256, r);
        } catch (Exception e) {
            r.state = State.UNVERIFIABLE;
            r.detail = "Lecture de la page officielle impossible ("
                + e.getClass().getSimpleName() + ") : état du RGIE non vérifié.";
            return r;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Analyse pure (testable) d'un contenu HTML déjà lu. */
    static Result analyse(String html, String previousSha256, Result r) {
        if (html == null) html = "";
        if (looksLikeBotChallenge(html)) {
            r.state = State.UNVERIFIABLE;
            r.detail = "Le site du SPF Économie demande une vérification anti-robot : "
                + "lecture automatique impossible, état du RGIE non vérifié. "
                + "Ouvrir la page officielle dans le navigateur pour contrôler à l'œil.";
            return r;
        }
        String text = normalize(html);
        String low = text.toLowerCase(Locale.FRENCH);
        if (!low.contains("règlement général") || !low.contains("livre 1")) {
            r.state = State.UNVERIFIABLE;
            r.detail = "Page reçue inattendue (pas la page RGIE attendue) : "
                + "état du RGIE non vérifié.";
            return r;
        }
        r.sha256 = sha256Hex(text);
        r.latestArMention = extractLatestAr(text);
        r.downloadLinks = extractDownloadLinks(html);
        if (previousSha256 == null || previousSha256.isEmpty()) {
            r.state = State.BASELINE;
            r.detail = "Première lecture de la page officielle : empreinte de "
                + "référence enregistrée. Tout changement ultérieur sera signalé.";
        } else if (r.sha256.equals(previousSha256)) {
            r.state = State.UNCHANGED;
            r.detail = "Page officielle inchangée depuis la dernière lecture.";
        } else {
            r.state = State.CHANGED;
            r.detail = "La page officielle du RGIE a changé depuis la dernière "
                + "lecture. Les règles codées dans l'app (référence version "
                + RGIE_VERSION + " du " + RGIE_VERSION_DATE + ") ne sont PAS "
                + "mises à jour automatiquement : vérifier le texte officiel, "
                + "et attendre une mise à jour de l'app si une règle a changé.";
        }
        return r;
    }

    static boolean looksLikeBotChallenge(String html) {
        String low = html.toLowerCase(Locale.ROOT);
        return low.contains("please enable javascript")
            || low.contains("what code is in the image")
            || low.contains("testing whether you are a human")
            || low.contains("captcha");
    }

    /**
     * Texte visible normalisé : sans scripts/styles/balises, entités HTML
     * courantes décodées, espaces réduits. Volontairement simple : le but
     * est de détecter un changement de contenu, pas de parser le RGIE.
     * Les jetons volatils évidents (support ID, token=…) sont retirés pour
     * éviter les fausses alertes.
     */
    static String normalize(String html) {
        String s = html;
        s = s.replaceAll("(?is)<script.*?</script>", " ");
        s = s.replaceAll("(?is)<style.*?</style>", " ");
        s = s.replaceAll("(?is)<!--.*?-->", " ");
        s = s.replaceAll("(?s)<[^>]+>", " ");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&")
             .replace("&eacute;", "é").replace("&egrave;", "è")
             .replace("&agrave;", "à").replace("&ccedil;", "ç")
             .replace("&#039;", "'").replace("&quot;", "\"");
        s = s.replaceAll("(?i)support id is:?\\s*\\d+", " ");
        s = s.replaceAll("(?i)token=[A-Za-z0-9_-]+", "token=");
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    /** Premier « arrêté royal du JJ mois AAAA » de la page (le plus récent y est en tête). */
    static String extractLatestAr(String text) {
        Matcher m = Pattern.compile(
            "(?i)arrêté royal du\\s+(\\d{1,2}\\s+\\p{L}+\\s+\\d{4})").matcher(text);
        return m.find() ? "arrêté royal du " + m.group(1) : null;
    }

    /** Liens de téléchargement officiels (/fr/file/&lt;id&gt;/download…) présents dans la page. */
    static List<String> extractDownloadLinks(String html) {
        List<String> links = new ArrayList<>();
        Matcher m = Pattern.compile(
            "href\\s*=\\s*\"([^\"]*/file/\\d+/download[^\"]*)\"").matcher(html);
        while (m.find()) {
            String href = m.group(1).replace("&amp;", "&");
            if (href.startsWith("/")) href = "https://economie.fgov.be" + href;
            if (!links.contains(href)) links.add(href);
        }
        return links;
    }

    static String sha256Hex(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BYTES) break;
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
