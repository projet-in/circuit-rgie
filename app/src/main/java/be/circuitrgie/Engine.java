package be.circuitrgie;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Moteur de calcul pur Java (testable hors Android).
 *
 * Règles SIMPLIFIÉES demandées pour la v1 — ce n'est pas le RGIE complet :
 *  - prises : max 8 socles / circuit (un socle double/multiple = 1 point),
 *    XVB 3G2,5, disjoncteur max 20 A ;
 *  - éclairage : XVB 3G1,5, max 16 A ; au moins 2 circuits d'éclairage
 *    (ou mixtes portant de l'éclairage) si plus de 2 locaux ;
 *  - circuit mixte prises+éclairage : les points lumineux comptent comme
 *    des points (max 8 au total), XVB 3G2,5, 16 A (choix prudent : le
 *    calibre éclairage plafonne le circuit mixte) ;
 *  - dédiés : lave-linge, sèche-linge, lave-vaisselle, four, cuisson,
 *    chauffage fixe, appareil fixe >= 2600 W : XVB 3G2,5 / 20 A, sauf
 *    cuisson en XVB 3G6 avec disjoncteur selon puissance mono
 *    (20/25/32 A, plafond 32 A retenu ; tableau 40 A) ;
 *  - différentiel général 300 mA ; 30 mA pour salle de bain, lave-linge,
 *    sèche-linge, lave-vaisselle, extérieur / pièce humide.
 *    Option "30 mA partout" : prises et éclairage aussi derrière 30 mA
 *    (à privilégier en neuf / modification importante, voir README).
 *  - un différentiel 30 mA regroupe au plus 8 circuits terminaux.
 *
 * Longueur câble : longueur totale estimée par pièce, répartie entre les
 * circuits qui desservent la pièce au prorata des points (un dédié = 2).
 * Si non renseignée (0), forfait 15 m par segment de circuit + alerte.
 * Liste matériel : câble par section + 10 % de réserve, arrondi à 5 m.
 */
public final class Engine {
    private Engine() {}

    public static final int MAX_POINTS = 8;
    public static final int DEDICATED_THRESHOLD_W = 2600;
    public static final double VOLTAGE = 230.0;
    public static final int BOARD_LIMIT_A = 40;

    public enum ApplianceType {
        LAVE_LINGE("Lave-linge", true),
        SECHE_LINGE("Sèche-linge", true),
        LAVE_VAISSELLE("Lave-vaisselle", true),
        FOUR("Four", false),
        CUISSON("Cuisson (plaque/cuisinière)", false),
        CHAUFFAGE_FIXE("Chauffage fixe", false),
        APPAREIL_FIXE("Appareil fixe", false);
        public final String label;
        public final boolean wet30;
        ApplianceType(String label, boolean wet30) { this.label = label; this.wet30 = wet30; }
    }

    public static final class Appliance {
        public ApplianceType type;
        public int powerW;
        public Appliance(ApplianceType type, int powerW) { this.type = type; this.powerW = powerW; }
    }

    public static final class Room {
        public String name = "";
        public int sockets;       // socles (double = 1)
        public int lightPoints;
        public int switches;
        public boolean wet;       // humide / extérieur (30 mA)
        public double cableMeters; // total estimé pour la pièce, 0 = inconnu
        public List<Appliance> appliances = new ArrayList<>();
        public Room() {}
        public Room(String name, int sockets, int lightPoints, int switches,
                    boolean wet, double cableMeters) {
            this.name = name; this.sockets = sockets; this.lightPoints = lightPoints;
            this.switches = switches; this.wet = wet; this.cableMeters = cableMeters;
        }
        boolean isWet() {
            if (wet) return true;
            String n = name == null ? "" : name.toLowerCase(Locale.FRENCH);
            return n.contains("bain") || n.contains("douche") || n.contains("extér")
                || n.contains("exter") || n.contains("terrasse") || n.contains("jardin")
                || n.contains("buanderie") || n.contains("humide");
        }
    }

    public static final class Options {
        public boolean mixedCircuits = true;   // prises+éclairage ensemble
        public boolean rcd30Everywhere = false; // prises/éclairage aussi en 30 mA
    }

    public static final class Circuit {
        public int number;
        public String kind;        // Prises / Éclairage / Mixte / Dédié …
        public String cable;       // XVB 3G2,5 …
        public int breakerA;
        public int rcdMa;          // 30 ou 300
        public int socketPoints;
        public int lightPoints;
        public int powerW;         // dédiés uniquement, sinon 0
        public double cableMeters; // part estimée, avant réserve
        public List<String> segments = new ArrayList<>(); // "Salon : 5 prises"
        public int points() { return socketPoints + lightPoints; }
        public String label() {
            return "C" + number + " — " + kind + " — " + cable + " — disj. "
                + breakerA + " A — diff. " + rcdMa + " mA";
        }
    }

    public static final class Material {
        public Map<String, Double> cableBySection = new LinkedHashMap<>(); // avec +10 %
        public Map<Integer, Integer> breakersByRating = new LinkedHashMap<>();
        public int rcd300;
        public int rcd30;
        public int sockets;
        public int switches;
        public int lightPoints;
        public int flushBoxes;      // boîtes d'encastrement = socles + interrupteurs
        public int junctionBoxes;   // estimation : 1 / pièce desservie
        public int modulesUsed;
        public int modulesRecommended; // taille de tableau conseillée (réserve incluse)
    }

    public static final class Result {
        public List<Circuit> circuits = new ArrayList<>();
        public List<String> alerts = new ArrayList<>();
        public Material material = new Material();
        public int totalDedicatedW;
    }

    /** Un point à placer dans un circuit prises/éclairage/mixte. */
    private static final class Point {
        final Room room; final boolean light;
        Point(Room room, boolean light) { this.room = room; this.light = light; }
    }

    public static Result compute(List<Room> rooms, Options opt) {
        if (opt == null) opt = new Options();
        Result r = new Result();
        if (rooms == null) rooms = new ArrayList<>();

        // --- Validation / alertes d'entrée ---
        int roomsWithLight = 0;
        for (Room room : rooms) {
            String name = displayName(room);
            if (room.sockets < 0 || room.lightPoints < 0 || room.switches < 0) {
                r.alerts.add(name + " : valeurs négatives ignorées (ramenées à 0).");
                room.sockets = Math.max(0, room.sockets);
                room.lightPoints = Math.max(0, room.lightPoints);
                room.switches = Math.max(0, room.switches);
            }
            if (room.lightPoints > 0) {
                roomsWithLight++;
                if (room.switches == 0)
                    r.alerts.add(name + " : " + room.lightPoints
                        + " point(s) lumineux sans interrupteur renseigné.");
            }
            if (room.sockets > MAX_POINTS)
                r.alerts.add(name + " : " + room.sockets + " socles > 8, répartis sur plusieurs circuits.");
            boolean hasPoints = room.sockets + room.lightPoints > 0 || !room.appliances.isEmpty();
            if (hasPoints && room.cableMeters <= 0)
                r.alerts.add(name + " : longueur câble non renseignée, forfait 15 m/circuit appliqué (à corriger).");
        }

        // --- Circuits prises / éclairage / mixtes, regroupés par classe 30/300 mA ---
        // On ne mélange jamais une pièce humide (30 mA) avec une pièce sèche (300 mA),
        // sauf si l'option 30 mA partout est active (alors une seule classe).
        List<Point> dry = new ArrayList<>(), wet = new ArrayList<>();
        if (opt.mixedCircuits) {
            for (Room room : rooms) {
                List<Point> dst = (opt.rcd30Everywhere || room.isWet()) ? wet : dry;
                // Éclairage d'abord puis prises : les circuits mixtes portent
                // ainsi de l'éclairage dès le premier circuit (min. 2 circuits).
                for (int i = 0; i < room.lightPoints; i++) dst.add(new Point(room, true));
                for (int i = 0; i < room.sockets; i++) dst.add(new Point(room, false));
            }
            addPointCircuits(r, dry, 300, true);
            addPointCircuits(r, wet, 30, true);
        } else {
            List<Point> dryS = new ArrayList<>(), wetS = new ArrayList<>();
            List<Point> dryL = new ArrayList<>(), wetL = new ArrayList<>();
            for (Room room : rooms) {
                boolean w = opt.rcd30Everywhere || room.isWet();
                for (int i = 0; i < room.sockets; i++) (w ? wetS : dryS).add(new Point(room, false));
                for (int i = 0; i < room.lightPoints; i++) (w ? wetL : dryL).add(new Point(room, true));
            }
            addPointCircuits(r, dryS, 300, false);
            addPointCircuits(r, wetS, 30, false);
            addPointCircuits(r, dryL, 300, false);
            addPointCircuits(r, wetL, 30, false);
        }

        // --- Minimum 2 circuits d'éclairage si plus de 2 locaux ---
        if (rooms.size() > 2) {
            int lightingCircuits = 0;
            Circuit only = null;
            for (Circuit c : r.circuits) if (c.lightPoints > 0) { lightingCircuits++; only = c; }
            if (lightingCircuits == 0) {
                r.alerts.add("Plus de 2 locaux mais aucun point lumineux : prévoir au moins 2 circuits d'éclairage.");
            } else if (lightingCircuits == 1 && only.points() >= 2) {
                splitCircuit(r, only);
                r.alerts.add("Plus de 2 locaux : circuit d'éclairage/mixte scindé pour obtenir au moins 2 circuits portant de l'éclairage.");
            } else if (lightingCircuits == 1) {
                r.alerts.add("Plus de 2 locaux mais un seul point lumineux : impossible d'obtenir 2 circuits d'éclairage, vérifier la saisie.");
            }
        }

        // --- Circuits dédiés ---
        for (Room room : rooms) {
            for (Appliance a : room.appliances) {
                if (a == null || a.type == null) continue;
                Circuit c = new Circuit();
                c.kind = "Dédié " + a.type.label.toLowerCase(Locale.FRENCH);
                c.powerW = Math.max(0, a.powerW);
                c.rcdMa = (a.type.wet30 || room.isWet() || opt.rcd30Everywhere) ? 30 : 300;
                c.segments.add(displayName(room) + " : " + a.type.label
                    + (c.powerW > 0 ? " " + c.powerW + " W" : " (puissance non renseignée)"));
                double amps = c.powerW / VOLTAGE;
                if (a.type == ApplianceType.CUISSON) {
                    c.cable = "XVB 3G6";
                    c.breakerA = amps <= 20 ? 20 : (amps <= 25 ? 25 : 32);
                    if (amps > 32)
                        r.alerts.add(displayName(room) + " cuisson " + c.powerW + " W ≈ "
                            + fmt(amps) + " A en mono > 32 A : vérifier triphasé / limitation / puissance réelle (plafond retenu 32 A, tableau 40 A).");
                } else {
                    c.cable = "XVB 3G2,5";
                    c.breakerA = 20;
                    if (amps > 20)
                        r.alerts.add(displayName(room) + " " + a.type.label + " " + c.powerW
                            + " W ≈ " + fmt(amps) + " A > 20 A : section/calibre à revoir (dépassement).");
                    if (a.type == ApplianceType.APPAREIL_FIXE && c.powerW > 0
                            && c.powerW < DEDICATED_THRESHOLD_W)
                        r.alerts.add(displayName(room) + " appareil fixe " + c.powerW
                            + " W < 2600 W : circuit dédié conservé car demandé, mais non imposé par le seuil simplifié.");
                }
                if (c.powerW == 0)
                    r.alerts.add(displayName(room) + " " + a.type.label + " : puissance non renseignée, calibre par défaut.");
                r.totalDedicatedW += c.powerW;
                c.socketPoints = 0; c.lightPoints = 0;
                // Poids câble : un dédié compte double dans la répartition de la pièce.
                c.cableMeters = cableShare(room, 2);
                r.circuits.add(c);
            }
        }
        if (r.totalDedicatedW > BOARD_LIMIT_A * VOLTAGE)
            r.alerts.add("Puissance dédiée totale " + r.totalDedicatedW + " W > "
                + (int) (BOARD_LIMIT_A * VOLTAGE) + " W (40 A mono) : vérifier raccordement, simultanéité, délestage ou triphasé.");

        // --- Numérotation + matériel ---
        for (int i = 0; i < r.circuits.size(); i++) r.circuits.get(i).number = i + 1;
        buildMaterial(r, rooms);
        return r;
    }

    private static void addPointCircuits(Result r, List<Point> points, int rcdMa, boolean mixedMode) {
        for (int from = 0; from < points.size(); from += MAX_POINTS) {
            List<Point> chunk = points.subList(from, Math.min(from + MAX_POINTS, points.size()));
            r.circuits.add(makePointCircuit(chunk, rcdMa, mixedMode));
        }
    }

    private static Circuit makePointCircuit(List<Point> chunk, int rcdMa, boolean mixedMode) {
        Circuit c = new Circuit();
        c.rcdMa = rcdMa;
        // Segments par pièce, dans l'ordre d'apparition.
        Map<Room, int[]> byRoom = new LinkedHashMap<>(); // [prises, éclairage]
        for (Point p : chunk) {
            int[] v = byRoom.computeIfAbsent(p.room, k -> new int[2]);
            if (p.light) { v[1]++; c.lightPoints++; } else { v[0]++; c.socketPoints++; }
        }
        for (Map.Entry<Room, int[]> e : byRoom.entrySet()) {
            StringBuilder sb = new StringBuilder(displayName(e.getKey())).append(" : ");
            boolean first = true;
            if (e.getValue()[0] > 0) { sb.append(e.getValue()[0]).append(" prise(s)"); first = false; }
            if (e.getValue()[1] > 0) {
                if (!first) sb.append(", ");
                sb.append(e.getValue()[1]).append(" point(s) lumineux");
            }
            c.segments.add(sb.toString());
            c.cableMeters += cableShare(e.getKey(), e.getValue()[0] + e.getValue()[1]);
        }
        if (c.socketPoints > 0 && c.lightPoints > 0) {
            c.kind = "Mixte prises+éclairage";
            c.cable = "XVB 3G2,5";
            c.breakerA = 16; // prudent : plafond éclairage
        } else if (c.lightPoints > 0) {
            c.kind = "Éclairage";
            c.cable = "XVB 3G1,5";
            c.breakerA = 16;
        } else {
            c.kind = "Prises";
            c.cable = "XVB 3G2,5";
            c.breakerA = 20;
        }
        return c;
    }

    /** Scinde un circuit en deux moitiés (éclairage réparti des deux côtés). */
    private static void splitCircuit(Result r, Circuit c) {
        Circuit a = new Circuit(), b = new Circuit();
        for (Circuit x : new Circuit[]{a, b}) {
            x.kind = c.kind; x.cable = c.cable; x.breakerA = c.breakerA; x.rcdMa = c.rcdMa;
            x.cableMeters = c.cableMeters / 2.0;
            x.segments.addAll(c.segments);
        }
        a.lightPoints = (c.lightPoints + 1) / 2;
        b.lightPoints = c.lightPoints - a.lightPoints;
        a.socketPoints = (c.socketPoints + 1) / 2;
        b.socketPoints = c.socketPoints - a.socketPoints;
        if (a.lightPoints == 0 || b.lightPoints == 0) return; // ne devrait pas arriver
        // Recalibrer kind/câble selon le contenu réel de chaque moitié.
        for (Circuit x : new Circuit[]{a, b}) {
            if (x.socketPoints > 0 && x.lightPoints > 0) { x.kind = "Mixte prises+éclairage"; x.cable = "XVB 3G2,5"; x.breakerA = 16; }
            else if (x.lightPoints > 0) { x.kind = "Éclairage"; x.cable = "XVB 3G1,5"; x.breakerA = 16; }
            else { x.kind = "Prises"; x.cable = "XVB 3G2,5"; x.breakerA = 20; }
            x.segments.add("(scission pour min. 2 circuits d'éclairage — répartition à confirmer sur plan)");
        }
        int idx = r.circuits.indexOf(c);
        r.circuits.remove(idx);
        r.circuits.add(idx, b);
        r.circuits.add(idx, a);
    }

    /**
     * Part de câble d'une pièce pour un poids donné.
     * Poids total pièce = prises + points lumineux + 2 par dédié.
     */
    private static double cableShare(Room room, int weight) {
        int totalWeight = room.sockets + room.lightPoints + 2 * room.appliances.size();
        if (totalWeight <= 0) return 0;
        if (room.cableMeters > 0) return room.cableMeters * weight / totalWeight;
        int estCircuits = (int) Math.ceil((room.sockets + room.lightPoints) / (double) MAX_POINTS)
            + room.appliances.size();
        double fallbackTotal = 15.0 * Math.max(1, estCircuits);
        return fallbackTotal * weight / totalWeight;
    }

    private static void buildMaterial(Result r, List<Room> rooms) {
        Material m = r.material;
        int circuits30 = 0;
        for (Circuit c : r.circuits) {
            m.cableBySection.merge(c.cable, c.cableMeters * 1.10, Double::sum);
            m.breakersByRating.merge(c.breakerA, 1, Integer::sum);
            if (c.rcdMa == 30) circuits30++;
        }
        // Arrondi câble à 5 m supérieur (achat).
        for (Map.Entry<String, Double> e : m.cableBySection.entrySet())
            e.setValue(Math.ceil(e.getValue() / 5.0) * 5.0);
        m.rcd300 = 1; // général, toujours
        m.rcd30 = circuits30 == 0 ? 0 : (int) Math.ceil(circuits30 / 8.0);
        for (Room room : rooms) {
            m.sockets += Math.max(0, room.sockets);
            m.switches += Math.max(0, room.switches);
            m.lightPoints += Math.max(0, room.lightPoints);
            if (room.sockets + room.lightPoints > 0 || !room.appliances.isEmpty()) m.junctionBoxes++;
        }
        m.flushBoxes = m.sockets + m.switches;
        // Modules : disjoncteur 1P+N = 2, différentiel = 2 (estimation).
        m.modulesUsed = r.circuits.size() * 2 + (m.rcd300 + m.rcd30) * 2;
        int withReserve = (int) Math.ceil(m.modulesUsed * 1.30);
        int[] sizes = {18, 36, 54, 72, 90, 108, 144};
        m.modulesRecommended = sizes[sizes.length - 1];
        for (int s : sizes) if (withReserve <= s) { m.modulesRecommended = s; break; }
    }

    public static String displayName(Room room) {
        return room.name == null || room.name.trim().isEmpty() ? "(pièce sans nom)" : room.name.trim();
    }

    public static String fmt(double v) {
        return String.format(Locale.FRENCH, "%.1f", v);
    }

    /** Rapport texte complet (écran + PDF). */
    public static String report(List<Room> rooms, Options opt, Result r) {
        StringBuilder sb = new StringBuilder();
        sb.append("CIRCUIT RGIE — estimation simplifiée\n");
        sb.append("====================================\n\n");
        sb.append("Pièces saisies : ").append(rooms.size()).append("\n");
        for (Room room : rooms) {
            sb.append("- ").append(displayName(room))
              .append(" : ").append(room.sockets).append(" socle(s), ")
              .append(room.lightPoints).append(" point(s) lumineux, ")
              .append(room.switches).append(" interrupteur(s)")
              .append(room.isWet() ? ", humide/extérieur (30 mA)" : "")
              .append(", câble estimé ").append(room.cableMeters > 0 ? fmt(room.cableMeters) + " m" : "non renseigné");
            for (Appliance a : room.appliances)
                sb.append(" ; dédié ").append(a.type.label).append(" ").append(a.powerW).append(" W");
            sb.append("\n");
        }
        sb.append("\nCircuits générés : ").append(r.circuits.size()).append("\n");
        for (Circuit c : r.circuits) {
            sb.append(c.label()).append("\n");
            sb.append("   Points : ").append(c.socketPoints).append(" prise(s), ")
              .append(c.lightPoints).append(" éclairage");
            if (c.powerW > 0) sb.append(", ").append(c.powerW).append(" W (≈")
                .append(fmt(c.powerW / VOLTAGE)).append(" A)");
            sb.append(" — câble estimé ").append(fmt(c.cableMeters)).append(" m\n");
            for (String s : c.segments) sb.append("   · ").append(s).append("\n");
        }
        Material m = r.material;
        sb.append("\nListe matériel agrégée (estimation)\n");
        for (Map.Entry<String, Double> e : m.cableBySection.entrySet())
            sb.append("- Câble ").append(e.getKey()).append(" : ")
              .append(fmt(e.getValue())).append(" m (réserve +10 % incluse, arrondi à 5 m)\n");
        for (Map.Entry<Integer, Integer> e : m.breakersByRating.entrySet())
            sb.append("- Disjoncteurs ").append(e.getKey()).append(" A : ").append(e.getValue()).append("\n");
        sb.append("- Différentiel général 300 mA : ").append(m.rcd300).append("\n");
        sb.append("- Différentiels 30 mA : ").append(m.rcd30)
          .append(" (max 8 circuits par différentiel 30 mA)\n");
        sb.append("- Socles de prise (double = 1 point circuit) : ").append(m.sockets).append("\n");
        sb.append("- Interrupteurs : ").append(m.switches).append("\n");
        sb.append("- Points lumineux : ").append(m.lightPoints).append("\n");
        sb.append("- Boîtes d'encastrement (socles + interrupteurs) : ").append(m.flushBoxes).append("\n");
        sb.append("- Boîtes de dérivation (estimation 1/pièce desservie) : ").append(m.junctionBoxes).append("\n");
        sb.append("- Tableau : ").append(m.modulesUsed).append(" modules occupés estimés, ")
          .append("coffret ").append(m.modulesRecommended)
          .append(" modules conseillé (réserve ±30 %)\n");
        if (!r.alerts.isEmpty()) {
            sb.append("\nAlertes / dépassements\n");
            for (String a : r.alerts) sb.append("! ").append(a).append("\n");
        }
        sb.append("\nAvertissement : règles simplifiées, estimation seulement. ")
          .append("Vérifier le RGIE en vigueur, les conditions du GRD et faire contrôler ")
          .append("par un organisme agréé avant mise en service. En neuf ou modification ")
          .append("importante, prises et éclairage sont généralement aussi derrière un ")
          .append("différentiel 30 mA : cocher l'option correspondante si applicable.\n");
        return sb.toString();
    }
}
