package be.circuitrgie;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Moteur de calcul pur Java (testable hors Android).
 *
 * Règles SIMPLIFIÉES demandées pour la v1 — ce n'est pas le RGIE complet :
 *  - prises : max 8 prises / circuit (une prise double/multiple = 1 point),
 *    3G2,5, disjoncteur max 20 A ;
 *  - éclairage : 3G1,5, max 16 A ; au moins 2 circuits d'éclairage
 *    (ou mixtes portant de l'éclairage) si plus de 2 locaux ;
 *  - circuit mixte prises+éclairage : les points lumineux comptent comme
 *    des points (max 8 au total), 3G2,5, 16 A (choix prudent : le
 *    calibre éclairage plafonne le circuit mixte) ;
 *  - dédiés : lave-linge, sèche-linge, lave-vaisselle, four, cuisson,
 *    chauffage fixe, appareil fixe >= 2600 W : 3G2,5 / 20 A, sauf
 *    cuisson en 3G6 avec disjoncteur selon puissance mono
 *    (20/25/32 A, plafond 32 A retenu ; tableau 40 A) ;
 *  - différentiel général 300 mA ; 30 mA pour salle de bain, lave-linge,
 *    sèche-linge, lave-vaisselle, extérieur / pièce humide.
 *    Option "30 mA partout" : prises et éclairage aussi derrière 30 mA
 *    (à privilégier en neuf / modification importante, voir README).
 *  - un différentiel 30 mA regroupe au plus 8 circuits terminaux.
 *
 * Type de câble choisi automatiquement selon la pose de chaque pièce
 * (section selon le circuit, voir ci-dessus) :
 *  - saignée / encastré          -> XVB (classique domestique BE encastré) ;
 *  - apparent / goulotte / tube  -> XGB (sans halogène, Cca s1,d2,a1 :
 *    choix prudent en apparent et en faisceau).
 * Vérifié (sources BE, 2026-12-25) : XVB et XGB sont tous deux admis en
 * pose apparente, sous tube, en goulotte et encastrés ; le XGB sans
 * halogène est exigé notamment en voies d'évacuation / locaux publics,
 * pas imposé en apparent domestique — le mapping ci-dessus est donc une
 * convention de chiffrage documentée, pas une obligation RGIE. Sous tube,
 * du VOB (fils séparés) est aussi possible en BE : non retenu ici, car les
 * mètres comptés sont des mètres de câble complet 3G (en VOB il faudrait
 * compter chaque fil). Extérieur exposé / enterré : vérifier la fiche
 * technique (UV) de la référence exacte, EXVB si enterré directement —
 * non calculé ici, alerte émise.
 * Un circuit qui traverse des pièces de poses différentes peut donc
 * contenir plusieurs types : le détail est dans Circuit.cableSegments et
 * le matériel est agrégé par type+section (ex. "XVB 3G2,5", "XGB 3G2,5").
 *
 * Mètres de câble automatiques, par segment (circuit x pièce) :
 *   départ tableau (1er segment du circuit) OU liaison inter-pièces
 *   + distribution horizontale dans la pièce
 *   + descentes verticales (prises / interrupteurs / points lumineux)
 *   + réserves et raccords (boîtes, tableau, dérivation).
 * Le tout majoré par un facteur de détours = 1 + cloison + plafond + pose
 * (coefficients dans CableCoefficients, tous modifiables via Options).
 * Hypothèses : cheminement haut (plafond) puis descentes, sauf goulotte
 * supposée à hauteur de prise (descentes quasi nulles) ; circuit chaîné
 * de pièce en pièce dans l'ordre de saisie (un seul départ tableau par
 * circuit, les pièces suivantes comptent une liaison inter-pièces) ;
 * distance au tableau = trajet horizontal estimé, majoré des détours.
 * Si Room.cableMeters > 0 (saisie manuelle), il reste prioritaire :
 * total de la pièce réparti au prorata des points (dédié = poids 2),
 * sans départ tableau ajouté (supposé inclus dans la saisie).
 * Blochets (boîtes d'encastrement) et plaques de finition : groupes
 * déclarés par pièce et par usage (prises / interrupteurs séparés),
 * taille simple/double/triple/quadruple (postes côte à côte) et
 * orientation horizontale/verticale (sans objet en simple). Une plaque
 * de finition par blochet, même taille et même orientation. Sans groupe
 * déclaré : un blochet simple + une plaque simple par prise/interrupteur
 * (comportement historique). Groupes déclarés couvrant moins de postes
 * que de points : le reste est complété en simples, avec alerte ; plus
 * de postes que de points : alerte, groupes conservés tels que déclarés.
 * Un groupe mixte prise+interrupteur n'est pas modélisé : le déclarer
 * dans l'un des deux usages.
 * Liste matériel : câble par type+section + réserve d'achat (défaut
 * +10 %), arrondi à 5 m — distincte des réserves de raccord ci-dessus,
 * déjà incluses dans les mètres par circuit.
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

    /** Type de cloison / mur de la pièce. */
    public enum WallType {
        PLACO("Placo / cloison creuse"),
        BRIQUE("Brique / bloc"),
        BETON("Béton");
        public final String label;
        WallType(String label) { this.label = label; }
    }

    /** Type de plafond de la pièce (cheminement haut supposé). */
    public enum CeilingType {
        FAUX_PLAFOND("Faux plafond"),
        DALLE("Dalle / plafond plein"),
        APPARENT("Plafond apparent");
        public final String label;
        CeilingType(String label) { this.label = label; }
    }

    /** Mode de pose dans la pièce. Détermine le type de câble (XVB/XGB). */
    public enum InstallMethod {
        SAIGNEE("Saignée / encastré"),
        APPARENT("Apparent"),
        GOULOTTE("Goulotte"),
        TUBE("Tube");
        public final String label;
        InstallMethod(String label) { this.label = label; }
    }

    /** Taille d'un blochet : nombre de postes (mécanismes) côte à côte. */
    public enum BlochetSize {
        SIMPLE(1, "simple"),
        DOUBLE(2, "double"),
        TRIPLE(3, "triple"),
        QUADRUPLE(4, "quadruple");
        public final int postes;
        public final String label;
        BlochetSize(int postes, String label) { this.postes = postes; this.label = label; }
    }

    /** Orientation d'un groupe de blochets (sans objet en simple). */
    public enum Orientation {
        HORIZONTAL("horizontal", "horizontale"),
        VERTICAL("vertical", "verticale");
        public final String label;        // blochet double horizontal
        public final String labelFeminine; // plaque double horizontale
        Orientation(String label, String labelFeminine) {
            this.label = label; this.labelFeminine = labelFeminine;
        }
    }

    /** Groupe de blochets identiques dans une pièce (ex. 2 doubles horizontaux). */
    public static final class BlochetGroup {
        public BlochetSize size;
        public Orientation orientation;
        public int count; // nombre de blochets de ce type
        public BlochetGroup(BlochetSize size, Orientation orientation, int count) {
            this.size = size; this.orientation = orientation; this.count = count;
        }
        public BlochetGroup(BlochetSize size, int count) {
            this(size, Orientation.HORIZONTAL, count);
        }
    }

    /** Libellé matériel d'un blochet : "simple", "double horizontal"… */
    public static String blochetLabel(BlochetSize size, Orientation orientation) {
        if (size == null) size = BlochetSize.SIMPLE;
        if (orientation == null) orientation = Orientation.HORIZONTAL;
        return size == BlochetSize.SIMPLE ? size.label
            : size.label + " " + orientation.label;
    }

    /** Libellé matériel de la plaque correspondante : "double horizontale"… */
    public static String finishPlateLabel(BlochetSize size, Orientation orientation) {
        if (size == null) size = BlochetSize.SIMPLE;
        if (orientation == null) orientation = Orientation.HORIZONTAL;
        return size == BlochetSize.SIMPLE ? size.label
            : size.label + " " + orientation.labelFeminine;
    }

    /**
     * Coefficients du calcul automatique des mètres de câble.
     * Tous modifiables (Options.cableCoefficients) ; valeurs par défaut
     * = estimation de chiffrage, à recaler sur les chantiers réels.
     * Les "detour" sont des majorations relatives (0,10 = +10 % de trajet
     * pour angles, contournements, coudes) additionnées entre elles.
     */
    public static final class CableCoefficients {
        // --- Départ tableau / liaisons ---
        /** Distance tableau->pièce si non renseignée dans la pièce (m). */
        public double defaultDistanceToBoardMeters = 10.0;
        /** Liaison d'une pièce à la suivante pour un même circuit (m). */
        public double interRoomMeters = 3.0;
        /** Réserve de raccord dans le tableau, par circuit (m). */
        public double boardReserveMeters = 1.0;
        /** Réserve à la boîte de dérivation / entrée de pièce, par segment (m). */
        public double junctionReserveMeters = 0.30;
        // --- Distribution dans la pièce ---
        /** Entrée de pièce -> premier point (m). */
        public double entryToFirstPointMeters = 1.5;
        /** Entraxe moyen entre points si dimensions de pièce inconnues (m). */
        public double spacingBetweenPointsMeters = 2.0;
        /**
         * Si longueur x largeur renseignées : entraxe = périmètre x ce
         * coefficient / nombre de points de la pièce (0,50 = cheminement
         * sur environ la moitié du périmètre).
         */
        public double roomPerimeterCoverage = 0.50;
        // --- Descentes verticales ---
        /** Descente / raccord par point lumineux au plafond (m). */
        public double lightDropMeters = 0.30;
        /**
         * Part de la descente plafond->prise/interrupteur réellement
         * comptée par point, selon la pose (1 = une descente par point
         * depuis le cheminement haut ; goulotte à hauteur de prise ≈ 0).
         */
        public double saigneeDropFactor = 1.0;
        public double apparentDropFactor = 1.0;
        public double goulotteDropFactor = 0.10;
        public double tubeDropFactor = 1.0;
        // --- Réserves / raccords dans les boîtes ---
        /** Boucle de réserve par prise / point lumineux / dédié (m). */
        public double reservePerPointMeters = 0.30;
        /** Boucle de réserve par interrupteur (m). */
        public double reservePerSwitchMeters = 0.20;
        // --- Détours : cloison (saignée/tube seulement, voir detourFactor) ---
        public double placoDetour = 0.05;   // vide de cloison, montants à contourner
        public double briqueDetour = 0.10;  // saignées à angles droits
        public double betonDetour = 0.15;   // saignée béton, tracés imposés
        // --- Détours : plafond ---
        public double fauxPlafondDetour = 0.05; // passage libre dans le vide
        public double dalleDetour = 0.10;       // contournement / encastrement
        public double plafondApparentDetour = 0.0; // trajet direct visible
        // --- Détours : pose ---
        public double saigneeDetour = 0.10;
        public double apparentDetour = 0.05;
        public double goulotteDetour = 0.05;
        public double tubeDetour = 0.10;    // coudes de tube
        // --- Réserve d'achat (liste matériel uniquement) ---
        /** Réserve d'achat en % ajoutée aux mètres calculés. */
        public double materialReservePercent = 10.0;
        /** Arrondi d'achat supérieur (m) ; 0 = pas d'arrondi. */
        public double materialRoundingMeters = 5.0;

        /**
         * Facteur de détours d'une pièce : 1 + plafond + pose, plus la
         * cloison uniquement en saignée/tube (en apparent/goulotte le mur
         * ne rallonge pas le trajet).
         */
        public double detourFactor(Room room) {
            double d = ceilingDetour(room.ceilingType()) + installDetour(room.installMethod());
            InstallMethod m = room.installMethod();
            if (m == InstallMethod.SAIGNEE || m == InstallMethod.TUBE)
                d += wallDetour(room.wallType());
            return Math.max(0.1, 1.0 + d);
        }
        public double wallDetour(WallType w) {
            switch (w) {
                case PLACO: return placoDetour;
                case BETON: return betonDetour;
                default: return briqueDetour;
            }
        }
        public double ceilingDetour(CeilingType c) {
            switch (c) {
                case FAUX_PLAFOND: return fauxPlafondDetour;
                case APPARENT: return plafondApparentDetour;
                default: return dalleDetour;
            }
        }
        public double installDetour(InstallMethod m) {
            switch (m) {
                case APPARENT: return apparentDetour;
                case GOULOTTE: return goulotteDetour;
                case TUBE: return tubeDetour;
                default: return saigneeDetour;
            }
        }
        public double dropFactor(InstallMethod m) {
            switch (m) {
                case APPARENT: return apparentDropFactor;
                case GOULOTTE: return goulotteDropFactor;
                case TUBE: return tubeDropFactor;
                default: return saigneeDropFactor;
            }
        }
    }

    public static final class Appliance {
        public ApplianceType type;
        public int powerW;
        public Appliance(ApplianceType type, int powerW) { this.type = type; this.powerW = powerW; }
    }

    public static final class Room {
        public String name = "";
        public int sockets;       // prises (double/multiple = 1 point)
        public int lightPoints;
        public int switches;
        public boolean wet;       // humide / extérieur (30 mA)
        /**
         * Longueur câble totale MANUELLE pour la pièce (m), 0 = calcul
         * automatique selon pose/distance/hauteurs (voir en-tête).
         */
        public double cableMeters;
        // --- Pose et géométrie pour le calcul automatique (défauts =
        //     comportement historique : brique, dalle, saignée -> XVB) ---
        public WallType wall = WallType.BRIQUE;
        public CeilingType ceiling = CeilingType.DALLE;
        public InstallMethod install = InstallMethod.SAIGNEE;
        /** Distance estimée tableau -> pièce (m), 0 = défaut des coefficients. */
        public double distanceToBoardMeters;
        /** Hauteur sous plafond (m), référence des descentes. */
        public double ceilingHeightMeters = 2.50;
        /** Hauteur des prises (m). */
        public double socketHeightMeters = 0.30;
        /** Hauteur des interrupteurs (m). */
        public double switchHeightMeters = 1.10;
        /** Dimensions optionnelles (m) ; 0 = inconnues (entraxe par défaut). */
        public double roomLengthMeters;
        public double roomWidthMeters;
        /**
         * Groupes de blochets des prises / des interrupteurs de la pièce.
         * Vides = un blochet simple par point (voir en-tête).
         */
        public List<BlochetGroup> socketBlochets = new ArrayList<>();
        public List<BlochetGroup> switchBlochets = new ArrayList<>();
        public List<Appliance> appliances = new ArrayList<>();
        public void addSocketBlochets(BlochetSize size, Orientation orientation, int count) {
            socketBlochets.add(new BlochetGroup(size, orientation, count));
        }
        public void addSwitchBlochets(BlochetSize size, Orientation orientation, int count) {
            switchBlochets.add(new BlochetGroup(size, orientation, count));
        }
        public Room() {}
        public Room(String name, int sockets, int lightPoints, int switches,
                    boolean wet, double cableMeters) {
            this.name = name; this.sockets = sockets; this.lightPoints = lightPoints;
            this.switches = switches; this.wet = wet; this.cableMeters = cableMeters;
        }
        // Accesseurs tolérant un null (saisie UI future) -> défauts.
        public WallType wallType() { return wall == null ? WallType.BRIQUE : wall; }
        public CeilingType ceilingType() { return ceiling == null ? CeilingType.DALLE : ceiling; }
        public InstallMethod installMethod() { return install == null ? InstallMethod.SAIGNEE : install; }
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
        /** Coefficients mètres de câble (modifiables, jamais null après compute). */
        public CableCoefficients cableCoefficients = new CableCoefficients();
    }

    /** Part de câble d'un circuit dans une pièce, avec son détail. */
    public static final class CableSegment {
        public Room room;
        public String roomName;
        public String cable;          // "XVB 3G2,5", "XGB 3G1,5"…
        public double meters;         // total du segment, réserves de raccord incluses
        public double homeRunMeters;  // départ tableau ou liaison inter-pièces
        public double distributionMeters; // horizontal dans la pièce (ou part manuelle)
        public double verticalMeters;     // descentes prises/interrupteurs/éclairage
        public double reserveMeters;      // réserves/raccords (boîtes, tableau, dérivation)
        public boolean manual;            // issu de Room.cableMeters saisi à la main
    }

    public static final class Circuit {
        public int number;
        public String kind;        // Prises / Éclairage / Mixte / Dédié …
        public String section;     // "3G2,5", "3G1,5", "3G6"
        public String cable;       // "XVB 3G2,5", ou "XVB/XGB 3G2,5" si poses mélangées
        public int breakerA;
        public int rcdMa;          // 30 ou 300
        public int socketPoints;
        public int lightPoints;
        public int powerW;         // dédiés uniquement, sinon 0
        public double cableMeters; // total estimé, réserves de raccord incluses,
                                   // avant réserve d'achat du matériel
        // Détail du total ci-dessus (somme des segments).
        public double homeRunMeters;
        public double distributionMeters;
        public double verticalMeters;
        public double reserveMeters;
        public List<CableSegment> cableSegments = new ArrayList<>();
        public List<String> segments = new ArrayList<>(); // "Salon : 5 prise(s)"
        public int points() { return socketPoints + lightPoints; }
        public String label() {
            return "C" + number + " — " + kind + " — " + cable + " — disj. "
                + breakerA + " A — diff. " + rcdMa + " mA";
        }
    }

    public static final class Material {
        /** Mètres à acheter par type+section, réserve d'achat et arrondi inclus. */
        public Map<String, Double> cableBySection = new LinkedHashMap<>();
        /** Mètres calculés avant réserve d'achat / arrondi. */
        public double cableMetersRaw;
        /** Mètres à acheter, total (somme de cableBySection). */
        public double cableMetersToBuy;
        public Map<Integer, Integer> breakersByRating = new LinkedHashMap<>();
        public int rcd300;
        public int rcd30;
        public int sockets;
        public int switches;
        public int lightPoints;
        /**
         * Blochets par type+orientation ("simple", "double horizontal"…),
         * prises et interrupteurs confondus ; détail par usage ci-dessous.
         */
        public Map<String, Integer> blochetsByType = new LinkedHashMap<>();
        public Map<String, Integer> socketBlochetsByType = new LinkedHashMap<>();
        public Map<String, Integer> switchBlochetsByType = new LinkedHashMap<>();
        /**
         * Plaques de finition correspondantes : 1 par blochet, même taille
         * et orientation ("simple", "double horizontale"…).
         */
        public Map<String, Integer> finishPlatesByType = new LinkedHashMap<>();
        public int blochetsTotal;
        public int finishPlatesTotal;
        /** Compatibilité : total des blochets (anciennement prises+interrupteurs). */
        public int flushBoxes;
        public int junctionBoxes;   // estimation : 1 / pièce desservie
        public int modulesUsed;
        public int modulesRecommended; // taille de tableau conseillée (réserve incluse)
    }

    public static final class Result {
        public List<Circuit> circuits = new ArrayList<>();
        public List<String> alerts = new ArrayList<>();
        public Material material = new Material();
        public int totalDedicatedW;
        /** Total mètres de câble de tous les circuits, avant réserve d'achat. */
        public double totalCableMeters;
    }

    /** Type de câble selon la pose (voir convention documentée en en-tête). */
    public static String cableTypeFor(InstallMethod method) {
        if (method == null) method = InstallMethod.SAIGNEE;
        return method == InstallMethod.SAIGNEE ? "XVB" : "XGB";
    }

    /** Un point à placer dans un circuit prises/éclairage/mixte. */
    private static final class Point {
        final Room room; final boolean light;
        Point(Room room, boolean light) { this.room = room; this.light = light; }
    }

    public static Result compute(List<Room> rooms, Options opt) {
        if (opt == null) opt = new Options();
        if (opt.cableCoefficients == null) opt.cableCoefficients = new CableCoefficients();
        CableCoefficients coeff = opt.cableCoefficients;
        Result r = new Result();
        if (rooms == null) rooms = new ArrayList<>();

        // --- Validation / alertes d'entrée ---
        for (Room room : rooms) {
            String name = displayName(room);
            if (room.sockets < 0 || room.lightPoints < 0 || room.switches < 0) {
                r.alerts.add(name + " : valeurs négatives ignorées (ramenées à 0).");
                room.sockets = Math.max(0, room.sockets);
                room.lightPoints = Math.max(0, room.lightPoints);
                room.switches = Math.max(0, room.switches);
            }
            if (room.lightPoints > 0 && room.switches == 0)
                r.alerts.add(name + " : " + room.lightPoints
                    + " point(s) lumineux sans interrupteur renseigné.");
            if (room.sockets > MAX_POINTS)
                r.alerts.add(name + " : " + room.sockets + " prises > 8, réparties sur plusieurs circuits.");
            boolean hasPoints = room.sockets + room.lightPoints > 0 || !room.appliances.isEmpty();
            if (hasPoints && room.cableMeters <= 0 && room.distanceToBoardMeters <= 0)
                r.alerts.add(name + " : distance au tableau non renseignée, défaut "
                    + fmt(Math.max(0, coeff.defaultDistanceToBoardMeters))
                    + " m appliqué au calcul câble (à corriger).");
            double ceilH = ceilingHeight(room);
            if (hasPoints && (room.socketHeightMeters < 0 || room.socketHeightMeters > ceilH
                    || room.switchHeightMeters < 0 || room.switchHeightMeters > ceilH))
                r.alerts.add(name + " : hauteur prise/interrupteur hors plafond ("
                    + fmt(ceilH) + " m), ramenée dans les limites pour les descentes.");
            if (hasPoints && (room.roomLengthMeters > 0) != (room.roomWidthMeters > 0))
                r.alerts.add(name + " : une seule dimension de pièce renseignée, ignorée (entraxe par défaut).");
            if (hasPoints && room.wallType() == WallType.PLACO
                    && room.installMethod() == InstallMethod.SAIGNEE)
                r.alerts.add(name + " : placo + saignée interprété en passage dans le vide de cloison (XVB).");
            if (hasPoints && room.wallType() == WallType.BETON
                    && room.installMethod() == InstallMethod.SAIGNEE)
                r.alerts.add(name + " : saignée dans béton, vérifier structure et enrobage minimal avant travaux.");
            if (hasPoints && room.isWet()
                    && room.installMethod() != InstallMethod.SAIGNEE)
                r.alerts.add(name + " : pièce humide/extérieur en pose "
                    + room.installMethod().label.toLowerCase(Locale.FRENCH)
                    + ", vérifier tenue UV/eau de la référence XGB choisie (EXVB si enterré directement, non calculé).");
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
            addPointCircuits(r, dry, 300, coeff);
            addPointCircuits(r, wet, 30, coeff);
        } else {
            List<Point> dryS = new ArrayList<>(), wetS = new ArrayList<>();
            List<Point> dryL = new ArrayList<>(), wetL = new ArrayList<>();
            for (Room room : rooms) {
                boolean w = opt.rcd30Everywhere || room.isWet();
                for (int i = 0; i < room.sockets; i++) (w ? wetS : dryS).add(new Point(room, false));
                for (int i = 0; i < room.lightPoints; i++) (w ? wetL : dryL).add(new Point(room, true));
            }
            addPointCircuits(r, dryS, 300, coeff);
            addPointCircuits(r, wetS, 30, coeff);
            addPointCircuits(r, dryL, 300, coeff);
            addPointCircuits(r, wetL, 30, coeff);
        }

        // --- Minimum 2 circuits d'éclairage si plus de 2 locaux ---
        if (rooms.size() > 2) {
            int lightingCircuits = 0;
            Circuit only = null;
            for (Circuit c : r.circuits) if (c.lightPoints > 0) { lightingCircuits++; only = c; }
            if (lightingCircuits == 0) {
                r.alerts.add("Plus de 2 locaux mais aucun point lumineux : prévoir au moins 2 circuits d'éclairage.");
            } else if (lightingCircuits == 1 && only.points() >= 2) {
                splitCircuit(r, only, coeff);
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
                    c.section = "3G6";
                    c.breakerA = amps <= 20 ? 20 : (amps <= 25 ? 25 : 32);
                    if (amps > 32)
                        r.alerts.add(displayName(room) + " cuisson " + c.powerW + " W ≈ "
                            + fmt(amps) + " A en mono > 32 A : vérifier triphasé / limitation / puissance réelle (plafond retenu 32 A, tableau 40 A).");
                } else {
                    c.section = "3G2,5";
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
                // Un dédié = un départ tableau propre, raccord à hauteur de prise.
                addCableSegment(c, room, 0, 0, 1, true, coeff);
                r.circuits.add(c);
            }
        }
        if (r.totalDedicatedW > BOARD_LIMIT_A * VOLTAGE)
            r.alerts.add("Puissance dédiée totale " + r.totalDedicatedW + " W > "
                + (int) (BOARD_LIMIT_A * VOLTAGE) + " W (40 A mono) : vérifier raccordement, simultanéité, délestage ou triphasé.");

        // --- Numérotation + matériel ---
        for (int i = 0; i < r.circuits.size(); i++) r.circuits.get(i).number = i + 1;
        for (Circuit c : r.circuits) r.totalCableMeters += c.cableMeters;
        buildMaterial(r, rooms, coeff);
        return r;
    }

    private static void addPointCircuits(Result r, List<Point> points, int rcdMa,
                                         CableCoefficients coeff) {
        for (int from = 0; from < points.size(); from += MAX_POINTS) {
            List<Point> chunk = points.subList(from, Math.min(from + MAX_POINTS, points.size()));
            r.circuits.add(makePointCircuit(chunk, rcdMa, coeff));
        }
    }

    private static Circuit makePointCircuit(List<Point> chunk, int rcdMa,
                                            CableCoefficients coeff) {
        Circuit c = new Circuit();
        c.rcdMa = rcdMa;
        // Comptage par pièce, dans l'ordre d'apparition (ordre du chaînage).
        Map<Room, int[]> byRoom = new LinkedHashMap<>(); // [prises, éclairage]
        for (Point p : chunk) {
            int[] v = byRoom.computeIfAbsent(p.room, k -> new int[2]);
            if (p.light) { v[1]++; c.lightPoints++; } else { v[0]++; c.socketPoints++; }
        }
        // Section/calibre selon le contenu, avant le détail câble par pièce.
        if (c.socketPoints > 0 && c.lightPoints > 0) {
            c.kind = "Mixte prises+éclairage"; c.section = "3G2,5"; c.breakerA = 16; // prudent
        } else if (c.lightPoints > 0) {
            c.kind = "Éclairage"; c.section = "3G1,5"; c.breakerA = 16;
        } else {
            c.kind = "Prises"; c.section = "3G2,5"; c.breakerA = 20;
        }
        boolean first = true;
        for (Map.Entry<Room, int[]> e : byRoom.entrySet()) {
            StringBuilder sb = new StringBuilder(displayName(e.getKey())).append(" : ");
            boolean firstPart = true;
            if (e.getValue()[0] > 0) { sb.append(e.getValue()[0]).append(" prise(s)"); firstPart = false; }
            if (e.getValue()[1] > 0) {
                if (!firstPart) sb.append(", ");
                sb.append(e.getValue()[1]).append(" point(s) lumineux");
            }
            c.segments.add(sb.toString());
            addCableSegment(c, e.getKey(), e.getValue()[0], e.getValue()[1], 0, first, coeff);
            first = false;
        }
        return c;
    }

    /**
     * Ajoute au circuit la part de câble d'une pièce (voir formule en
     * en-tête). firstSegment = départ tableau, sinon liaison inter-pièces.
     * Saisie manuelle Room.cableMeters > 0 : part au prorata, rien d'ajouté.
     */
    private static void addCableSegment(Circuit c, Room room, int socketPts, int lightPts,
                                        int dedicatedPts, boolean firstSegment,
                                        CableCoefficients coeff) {
        CableSegment s = new CableSegment();
        s.room = room;
        s.roomName = displayName(room);
        s.cable = cableTypeFor(room.installMethod()) + " " + c.section;
        int points = socketPts + lightPts + dedicatedPts;
        if (room.cableMeters > 0) {
            s.manual = true;
            s.distributionMeters = cableShare(room, socketPts + lightPts + 2 * dedicatedPts);
            s.meters = s.distributionMeters;
        } else {
            double detour = coeff.detourFactor(room);
            double distance = room.distanceToBoardMeters > 0
                ? room.distanceToBoardMeters
                : Math.max(0, coeff.defaultDistanceToBoardMeters);
            s.homeRunMeters = (firstSegment ? distance
                : Math.max(0, coeff.interRoomMeters)) * detour;
            double spacing = spacingMeters(room, coeff);
            s.distributionMeters = (Math.max(0, coeff.entryToFirstPointMeters)
                + spacing * Math.max(0, points - 1)) * detour;
            // Interrupteurs répartis au prorata des points lumineux du segment.
            double switchShare = (lightPts > 0 && room.lightPoints > 0)
                ? room.switches * (double) lightPts / room.lightPoints : 0;
            double ceilH = ceilingHeight(room);
            double drop = Math.max(0, coeff.dropFactor(room.installMethod()));
            s.verticalMeters = drop * ((socketPts + dedicatedPts)
                    * Math.max(0, ceilH - clampHeight(room.socketHeightMeters, ceilH))
                    + switchShare
                    * Math.max(0, ceilH - clampHeight(room.switchHeightMeters, ceilH)))
                + lightPts * Math.max(0, coeff.lightDropMeters);
            s.reserveMeters = points * Math.max(0, coeff.reservePerPointMeters)
                + switchShare * Math.max(0, coeff.reservePerSwitchMeters)
                + Math.max(0, coeff.junctionReserveMeters)
                + (firstSegment ? Math.max(0, coeff.boardReserveMeters) : 0);
            s.meters = s.homeRunMeters + s.distributionMeters
                + s.verticalMeters + s.reserveMeters;
        }
        c.cableSegments.add(s);
        c.cableMeters += s.meters;
        c.homeRunMeters += s.homeRunMeters;
        c.distributionMeters += s.distributionMeters;
        c.verticalMeters += s.verticalMeters;
        c.reserveMeters += s.reserveMeters;
        refreshCableLabel(c);
    }

    /** Libellé câble du circuit : types présents dans ses segments + section. */
    private static void refreshCableLabel(Circuit c) {
        Set<String> types = new LinkedHashSet<>();
        for (CableSegment s : c.cableSegments)
            types.add(s.cable.substring(0, s.cable.indexOf(' ')));
        if (types.isEmpty()) types.add("XVB");
        c.cable = String.join("/", types) + " " + c.section;
    }

    private static double ceilingHeight(Room room) {
        return room.ceilingHeightMeters > 0 ? room.ceilingHeightMeters : 2.50;
    }
    private static double clampHeight(double h, double ceilH) {
        return Math.max(0, Math.min(h, ceilH));
    }

    /** Entraxe moyen entre points : dimensions si connues, sinon coefficient. */
    private static double spacingMeters(Room room, CableCoefficients coeff) {
        if (room.roomLengthMeters > 0 && room.roomWidthMeters > 0) {
            int totalPoints = Math.max(1,
                room.sockets + room.lightPoints + room.appliances.size());
            double perimeter = 2 * (room.roomLengthMeters + room.roomWidthMeters);
            return perimeter * Math.max(0, coeff.roomPerimeterCoverage) / totalPoints;
        }
        return Math.max(0, coeff.spacingBetweenPointsMeters);
    }

    /** Scinde un circuit en deux moitiés (éclairage réparti des deux côtés). */
    private static void splitCircuit(Result r, Circuit c, CableCoefficients coeff) {
        Circuit a = new Circuit(), b = new Circuit();
        for (Circuit x : new Circuit[]{a, b}) {
            x.rcdMa = c.rcdMa;
            x.segments.addAll(c.segments);
            // Chaque moitié devient un vrai circuit : son départ tableau et
            // sa réserve tableau sont comptés en entier, le reste est partagé
            // (saisie manuelle : total simplement partagé, rien d'ajouté).
            for (int i = 0; i < c.cableSegments.size(); i++) {
                CableSegment s = c.cableSegments.get(i);
                CableSegment h = new CableSegment();
                h.room = s.room; h.roomName = s.roomName; h.cable = s.cable;
                h.manual = s.manual;
                if (s.manual) {
                    h.distributionMeters = s.distributionMeters / 2.0;
                } else {
                    // Réserve tableau : uniquement dans le 1er segment.
                    double boardPart = i == 0
                        ? Math.max(0, coeff.boardReserveMeters) : 0;
                    h.homeRunMeters = s.homeRunMeters;
                    h.distributionMeters = s.distributionMeters / 2.0;
                    h.verticalMeters = s.verticalMeters / 2.0;
                    h.reserveMeters = (s.reserveMeters - boardPart) / 2.0 + boardPart;
                }
                h.meters = h.homeRunMeters + h.distributionMeters
                    + h.verticalMeters + h.reserveMeters;
                x.cableSegments.add(h);
                x.cableMeters += h.meters;
                x.homeRunMeters += h.homeRunMeters;
                x.distributionMeters += h.distributionMeters;
                x.verticalMeters += h.verticalMeters;
                x.reserveMeters += h.reserveMeters;
            }
        }
        a.lightPoints = (c.lightPoints + 1) / 2;
        b.lightPoints = c.lightPoints - a.lightPoints;
        a.socketPoints = (c.socketPoints + 1) / 2;
        b.socketPoints = c.socketPoints - a.socketPoints;
        if (a.lightPoints == 0 || b.lightPoints == 0) return; // ne devrait pas arriver
        // Recalibrer kind/section/calibre selon le contenu réel de chaque moitié.
        for (Circuit x : new Circuit[]{a, b}) {
            if (x.socketPoints > 0 && x.lightPoints > 0) { x.kind = "Mixte prises+éclairage"; x.section = "3G2,5"; x.breakerA = 16; }
            else if (x.lightPoints > 0) { x.kind = "Éclairage"; x.section = "3G1,5"; x.breakerA = 16; }
            else { x.kind = "Prises"; x.section = "3G2,5"; x.breakerA = 20; }
            // La section a pu changer (mixte -> éclairage) : réétiqueter les segments.
            for (CableSegment s : x.cableSegments)
                s.cable = s.cable.substring(0, s.cable.indexOf(' ')) + " " + x.section;
            refreshCableLabel(x);
            x.segments.add("(scission pour min. 2 circuits d'éclairage — répartition à confirmer sur plan)");
        }
        int idx = r.circuits.indexOf(c);
        r.circuits.remove(idx);
        r.circuits.add(idx, b);
        r.circuits.add(idx, a);
    }

    /**
     * Part de câble manuel d'une pièce pour un poids donné.
     * Poids total pièce = prises + points lumineux + 2 par dédié.
     */
    private static double cableShare(Room room, int weight) {
        int totalWeight = room.sockets + room.lightPoints + 2 * room.appliances.size();
        if (totalWeight <= 0 || room.cableMeters <= 0) return 0;
        return room.cableMeters * weight / totalWeight;
    }

    private static void buildMaterial(Result r, List<Room> rooms, CableCoefficients coeff) {
        Material m = r.material;
        int circuits30 = 0;
        for (Circuit c : r.circuits) {
            // Agrégation par type+section, segment par segment (poses mélangées).
            if (c.cableSegments.isEmpty()) {
                m.cableBySection.merge(c.cable, c.cableMeters, Double::sum);
            } else {
                for (CableSegment s : c.cableSegments)
                    m.cableBySection.merge(s.cable, s.meters, Double::sum);
            }
            m.breakersByRating.merge(c.breakerA, 1, Integer::sum);
            if (c.rcdMa == 30) circuits30++;
        }
        m.cableMetersRaw = r.totalCableMeters;
        double reserveFactor = 1.0 + Math.max(0, coeff.materialReservePercent) / 100.0;
        double rounding = Math.max(0, coeff.materialRoundingMeters);
        for (Map.Entry<String, Double> e : m.cableBySection.entrySet()) {
            double buy = e.getValue() * reserveFactor;
            if (rounding > 0) buy = Math.ceil(buy / rounding) * rounding;
            e.setValue(buy);
            m.cableMetersToBuy += buy;
        }
        m.rcd300 = 1; // général, toujours
        m.rcd30 = circuits30 == 0 ? 0 : (int) Math.ceil(circuits30 / 8.0);
        for (Room room : rooms) {
            m.sockets += Math.max(0, room.sockets);
            m.switches += Math.max(0, room.switches);
            m.lightPoints += Math.max(0, room.lightPoints);
            if (room.sockets + room.lightPoints > 0 || !room.appliances.isEmpty()) m.junctionBoxes++;
        }
        // Blochets + plaques : groupes déclarés par pièce/usage, complétés
        // en simples si besoin (alertes en cas d'écart avec les points).
        int[][] socketCounts = new int[BlochetSize.values().length][Orientation.values().length];
        int[][] switchCounts = new int[BlochetSize.values().length][Orientation.values().length];
        for (Room room : rooms) {
            addBlochetCounts(r, room, room.socketBlochets, Math.max(0, room.sockets),
                "prises", socketCounts);
            addBlochetCounts(r, room, room.switchBlochets, Math.max(0, room.switches),
                "interrupteurs", switchCounts);
        }
        for (BlochetSize size : BlochetSize.values()) {
            for (Orientation orientation : Orientation.values()) {
                int so = socketCounts[size.ordinal()][orientation.ordinal()];
                int sw = switchCounts[size.ordinal()][orientation.ordinal()];
                if (size == BlochetSize.SIMPLE && orientation == Orientation.VERTICAL) {
                    // Orientation sans objet en simple : déjà comptée en horizontal.
                    continue;
                }
                if (so > 0) m.socketBlochetsByType.put(blochetLabel(size, orientation), so);
                if (sw > 0) m.switchBlochetsByType.put(blochetLabel(size, orientation), sw);
                if (so + sw > 0) {
                    m.blochetsByType.put(blochetLabel(size, orientation), so + sw);
                    m.finishPlatesByType.put(finishPlateLabel(size, orientation), so + sw);
                    m.blochetsTotal += so + sw;
                }
            }
        }
        m.finishPlatesTotal = m.blochetsTotal; // 1 plaque par blochet
        m.flushBoxes = m.blochetsTotal;
        // Modules : disjoncteur 1P+N = 2, différentiel = 2 (estimation).
        m.modulesUsed = r.circuits.size() * 2 + (m.rcd300 + m.rcd30) * 2;
        int withReserve = (int) Math.ceil(m.modulesUsed * 1.30);
        int[] sizes = {18, 36, 54, 72, 90, 108, 144};
        m.modulesRecommended = sizes[sizes.length - 1];
        for (int s : sizes) if (withReserve <= s) { m.modulesRecommended = s; break; }
    }

    /**
     * Cumule les blochets d'un usage d'une pièce dans counts[taille][orientation].
     * Aucun groupe déclaré : un simple par point. Postes déclarés < points :
     * reste complété en simples + alerte. Postes > points : alerte, déclaré
     * conservé. Groupe invalide (taille null, nombre <= 0) : ignoré + alerte ;
     * orientation null : horizontale.
     */
    private static void addBlochetCounts(Result r, Room room, List<BlochetGroup> groups,
                                         int points, String usage, int[][] counts) {
        int declaredPostes = 0;
        boolean anyGroup = false;
        if (groups != null) {
            for (BlochetGroup g : groups) {
                if (g == null || g.size == null || g.count <= 0) {
                    r.alerts.add(displayName(room) + " : groupe de blochets " + usage
                        + " invalide ignoré (taille ou nombre manquant).");
                    continue;
                }
                anyGroup = true;
                Orientation o = g.orientation == null ? Orientation.HORIZONTAL : g.orientation;
                // Simple : orientation sans objet, tout est compté en horizontal.
                if (g.size == BlochetSize.SIMPLE) o = Orientation.HORIZONTAL;
                counts[g.size.ordinal()][o.ordinal()] += g.count;
                declaredPostes += g.size.postes * g.count;
            }
        }
        if (!anyGroup) {
            counts[BlochetSize.SIMPLE.ordinal()][Orientation.HORIZONTAL.ordinal()] += points;
        } else if (declaredPostes < points) {
            int reste = points - declaredPostes;
            counts[BlochetSize.SIMPLE.ordinal()][Orientation.HORIZONTAL.ordinal()] += reste;
            r.alerts.add(displayName(room) + " : blochets " + usage + " déclarés pour "
                + declaredPostes + " poste(s) sur " + points + " point(s), "
                + reste + " blochet(s) simple(s) ajouté(s) par défaut.");
        } else if (declaredPostes > points) {
            r.alerts.add(displayName(room) + " : blochets " + usage + " déclarés pour "
                + declaredPostes + " poste(s) alors que " + points
                + " point(s) renseigné(s) : groupes conservés tels que déclarés, vérifier la saisie.");
        }
    }

    /** Résumé texte des groupes déclarés d'un usage, "" si aucun. */
    private static String blochetGroupsSummary(List<BlochetGroup> groups) {
        if (groups == null || groups.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (BlochetGroup g : groups) {
            if (g == null || g.size == null || g.count <= 0) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(g.count).append(" x ").append(blochetLabel(g.size, g.orientation));
        }
        return sb.toString();
    }

    public static String displayName(Room room) {
        return room.name == null || room.name.trim().isEmpty() ? "(pièce sans nom)" : room.name.trim();
    }

    public static String fmt(double v) {
        return String.format(Locale.FRENCH, "%.1f", v);
    }

    /** Rapport texte complet (écran + PDF). */
    public static String report(List<Room> rooms, Options opt, Result r) {
        if (opt == null) opt = new Options();
        if (opt.cableCoefficients == null) opt.cableCoefficients = new CableCoefficients();
        CableCoefficients coeff = opt.cableCoefficients;
        StringBuilder sb = new StringBuilder();
        sb.append("CIRCUIT RGIE — estimation simplifiée\n");
        sb.append("====================================\n\n");
        sb.append("Pièces saisies : ").append(rooms.size()).append("\n");
        for (Room room : rooms) {
            double roomMeters = 0;
            for (Circuit c : r.circuits)
                for (CableSegment s : c.cableSegments)
                    if (s.room == room) roomMeters += s.meters;
            sb.append("- ").append(displayName(room))
              .append(" : ").append(room.sockets).append(" prise(s), ")
              .append(room.lightPoints).append(" point(s) lumineux, ")
              .append(room.switches).append(" interrupteur(s)")
              .append(room.isWet() ? ", humide/extérieur (30 mA)" : "")
              .append("\n   Pose : ").append(room.installMethod().label)
              .append(" (").append(cableTypeFor(room.installMethod())).append("), cloison ")
              .append(room.wallType().label.toLowerCase(Locale.FRENCH))
              .append(", plafond ").append(room.ceilingType().label.toLowerCase(Locale.FRENCH))
              .append(", distance tableau ")
              .append(room.distanceToBoardMeters > 0
                  ? fmt(room.distanceToBoardMeters) + " m"
                  : "non renseignée (défaut " + fmt(Math.max(0, coeff.defaultDistanceToBoardMeters)) + " m)")
              .append(", hauteurs prises/interrupteurs/plafond ")
              .append(fmt(room.socketHeightMeters)).append("/")
              .append(fmt(room.switchHeightMeters)).append("/")
              .append(fmt(ceilingHeight(room))).append(" m");
            if (room.roomLengthMeters > 0 && room.roomWidthMeters > 0)
                sb.append(", pièce ").append(fmt(room.roomLengthMeters))
                  .append(" x ").append(fmt(room.roomWidthMeters)).append(" m");
            sb.append("\n   Câble pièce : ").append(fmt(roomMeters)).append(" m")
              .append(room.cableMeters > 0
                  ? " (saisie manuelle " + fmt(room.cableMeters) + " m, prioritaire)"
                  : " (calcul automatique selon pose)");
            for (Appliance a : room.appliances)
                sb.append(" ; dédié ").append(a.type.label).append(" ").append(a.powerW).append(" W");
            String socketGroups = blochetGroupsSummary(room.socketBlochets);
            String switchGroups = blochetGroupsSummary(room.switchBlochets);
            if (!socketGroups.isEmpty() || !switchGroups.isEmpty()) {
                sb.append("\n   Blochets :");
                if (!socketGroups.isEmpty()) sb.append(" prises ").append(socketGroups);
                if (!switchGroups.isEmpty())
                    sb.append(socketGroups.isEmpty() ? " interrupteurs " : " ; interrupteurs ")
                      .append(switchGroups);
            }
            sb.append("\n");
        }
        sb.append("\nCircuits générés : ").append(r.circuits.size()).append("\n");
        for (Circuit c : r.circuits) {
            sb.append(c.label()).append("\n");
            sb.append("   Points : ").append(c.socketPoints).append(" prise(s), ")
              .append(c.lightPoints).append(" éclairage");
            if (c.powerW > 0) sb.append(", ").append(c.powerW).append(" W (≈")
                .append(fmt(c.powerW / VOLTAGE)).append(" A)");
            sb.append(" — câble estimé ").append(fmt(c.cableMeters)).append(" m")
              .append(" (départ/liaisons ").append(fmt(c.homeRunMeters))
              .append(" + distribution ").append(fmt(c.distributionMeters))
              .append(" + descentes ").append(fmt(c.verticalMeters))
              .append(" + réserves/raccords ").append(fmt(c.reserveMeters)).append(")\n");
            for (String s : c.segments) sb.append("   · ").append(s).append("\n");
            for (CableSegment s : c.cableSegments)
                sb.append("   · câble ").append(s.roomName).append(" : ")
                  .append(s.cable).append(" ").append(fmt(s.meters)).append(" m")
                  .append(s.manual ? " (part de la saisie manuelle)" : "").append("\n");
        }
        Material m = r.material;
        sb.append("\nTotal câble calculé (tous circuits, avant réserve d'achat) : ")
          .append(fmt(r.totalCableMeters)).append(" m\n");
        sb.append("\nListe matériel agrégée (estimation)\n");
        for (Map.Entry<String, Double> e : m.cableBySection.entrySet())
            sb.append("- Câble ").append(e.getKey()).append(" : ")
              .append(fmt(e.getValue())).append(" m (réserve d'achat +")
              .append(fmt(Math.max(0, coeff.materialReservePercent)))
              .append(" % incluse, arrondi à ")
              .append(fmt(Math.max(0, coeff.materialRoundingMeters))).append(" m)\n");
        sb.append("- Câble total à acheter : ").append(fmt(m.cableMetersToBuy)).append(" m\n");
        for (Map.Entry<Integer, Integer> e : m.breakersByRating.entrySet())
            sb.append("- Disjoncteurs ").append(e.getKey()).append(" A : ").append(e.getValue()).append("\n");
        sb.append("- Différentiel général 300 mA : ").append(m.rcd300).append("\n");
        sb.append("- Différentiels 30 mA : ").append(m.rcd30)
          .append(" (max 8 circuits par différentiel 30 mA)\n");
        sb.append("- Prises (double/multiple = 1 point circuit) : ").append(m.sockets).append("\n");
        sb.append("- Interrupteurs : ").append(m.switches).append("\n");
        sb.append("- Points lumineux : ").append(m.lightPoints).append("\n");
        sb.append("- Blochets (boîtes d'encastrement) : ").append(m.blochetsTotal).append(" au total\n");
        for (Map.Entry<String, Integer> e : m.blochetsByType.entrySet()) {
            int so = m.socketBlochetsByType.getOrDefault(e.getKey(), 0);
            int sw = m.switchBlochetsByType.getOrDefault(e.getKey(), 0);
            sb.append("   · ").append(e.getKey()).append(" : ").append(e.getValue())
              .append(" (prises ").append(so).append(", interrupteurs ").append(sw).append(")\n");
        }
        sb.append("- Plaques de finition : ").append(m.finishPlatesTotal)
          .append(" au total (1 par blochet, même taille/orientation)\n");
        for (Map.Entry<String, Integer> e : m.finishPlatesByType.entrySet())
            sb.append("   · ").append(e.getKey()).append(" : ").append(e.getValue()).append("\n");
        sb.append("- Boîtes de dérivation (estimation 1/pièce desservie) : ").append(m.junctionBoxes).append("\n");
        sb.append("- Tableau : ").append(m.modulesUsed).append(" modules occupés estimés, ")
          .append("coffret ").append(m.modulesRecommended)
          .append(" modules conseillé (réserve ±30 %)\n");
        if (!r.alerts.isEmpty()) {
            sb.append("\nAlertes / dépassements\n");
            for (String a : r.alerts) sb.append("! ").append(a).append("\n");
        }
        sb.append("\nCâble : XVB en saignée/encastré, XGB (sans halogène) en apparent, "
            + "goulotte et tube — convention de chiffrage, les deux types étant admis "
            + "dans ces poses en domestique BE ; vérifier la classe de réaction au feu "
            + "et la fiche de la référence exacte (UV/eau en extérieur, EXVB si enterré). "
            + "Mètres automatiques = départ tableau + distribution + descentes + "
            + "réserves/raccords, majorés des détours cloison/plafond/pose ; "
            + "coefficients modifiables dans le moteur.\n");
        sb.append("\nAvertissement : règles simplifiées, estimation seulement. ")
          .append("Vérifier le RGIE en vigueur, les conditions du GRD et faire contrôler ")
          .append("par un organisme agréé avant mise en service. En neuf ou modification ")
          .append("importante, prises et éclairage sont généralement aussi derrière un ")
          .append("différentiel 30 mA : cocher l'option correspondante si applicable.\n");
        return sb.toString();
    }
}
