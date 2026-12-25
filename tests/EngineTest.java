package be.circuitrgie;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import be.circuitrgie.Engine.*;

/** Tests JVM du moteur (aucun framework). Échec = AssertionError. */
public class EngineTest {
    static int passed = 0;
    static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("ÉCHEC: " + msg);
        passed++;
        System.out.println("OK  " + msg);
    }
    static Room room(String n, int s, int l, int sw, boolean wet, double cable) {
        return new Room(n, s, l, sw, wet, cable);
    }

    public static void main(String[] args) {
        Options mixed = new Options(); // mixte oui, 30 mA partout non

        // 1) 17 socles -> 3 circuits prises 8/8/1, 3G2,5, 20 A (double=1 déjà en saisie)
        Result r1 = Engine.compute(Collections.singletonList(
            room("Salon", 17, 0, 0, false, 60)), mixed);
        check(r1.circuits.size() == 3, "17 socles -> 3 circuits");
        check(r1.circuits.get(0).points() == 8 && r1.circuits.get(2).points() == 1,
              "répartition 8/8/1");
        check(r1.circuits.get(0).breakerA == 20 && r1.circuits.get(0).cable.equals("XVB 3G2,5"),
              "prises 20 A / 3G2,5");
        check(r1.circuits.get(0).rcdMa == 300, "prises pièce sèche -> 300 mA (règle simplifiée)");
        // câble 60 m +10% = 66 -> arrondi 70 m
        check(Math.abs(r1.material.cableBySection.get("XVB 3G2,5") - 70.0) < 0.01,
              "câble +10% arrondi 5 m : 60 -> 70 m");
        check(r1.material.breakersByRating.get(20) == 3, "3 disjoncteurs 20 A");
        check(r1.material.rcd300 == 1 && r1.material.rcd30 == 0, "1 diff 300, 0 diff 30");

        // 2) Mixte : 5 prises + 4 éclairages = 9 points -> 2 circuits, 16 A prudent
        Result r2 = Engine.compute(Collections.singletonList(
            room("Cuisine", 5, 4, 2, false, 40)), mixed);
        check(r2.circuits.size() == 2, "mixte 9 points -> 2 circuits (max 8)");
        check(r2.circuits.get(0).kind.startsWith("Mixte") && r2.circuits.get(0).breakerA == 16
              && r2.circuits.get(0).cable.equals("XVB 3G2,5"), "mixte 3G2,5 / 16 A");

        // 3) Séparé : éclairage 3G1,5 16 A, prises 3G2,5 20 A
        Options sep = new Options(); sep.mixedCircuits = false;
        Result r3 = Engine.compute(Collections.singletonList(
            room("Chambre", 4, 2, 1, false, 30)), sep);
        check(r3.circuits.size() == 2, "séparé -> 2 circuits");
        boolean hasLight = r3.circuits.stream().anyMatch(c ->
            c.cable.equals("XVB 3G1,5") && c.breakerA == 16 && c.lightPoints == 2);
        check(hasLight, "éclairage séparé 3G1,5 / 16 A");

        // 4) >2 locaux, 1 point lumineux/pièce (3 pièces) -> min 2 circuits éclairage
        Result r4 = Engine.compute(Arrays.asList(
            room("A", 0, 1, 1, false, 10),
            room("B", 0, 1, 1, false, 10),
            room("C", 0, 1, 1, false, 10)), sep);
        long lightCircuits = r4.circuits.stream().filter(c -> c.lightPoints > 0).count();
        check(lightCircuits >= 2, ">2 locaux -> au moins 2 circuits éclairage (" + lightCircuits + ")");

        // 5) Salle de bain (nom) -> 30 mA ; extérieur coché -> 30 mA
        Result r5 = Engine.compute(Arrays.asList(
            room("Salle de bain", 2, 1, 1, false, 20),
            room("Terrasse", 2, 0, 0, true, 15)), mixed);
        check(r5.circuits.stream().allMatch(c -> c.rcdMa == 30), "bain + extérieur -> 30 mA");
        check(r5.material.rcd30 >= 1, "différentiel 30 mA compté");

        // 6) Dédiés humides 30 mA, four 300 mA, cuisson 7000 W -> 3G6 / 32 A
        Room cuisine = room("Cuisine", 4, 1, 1, false, 50);
        cuisine.appliances.add(new Appliance(ApplianceType.LAVE_VAISSELLE, 2400));
        cuisine.appliances.add(new Appliance(ApplianceType.FOUR, 3000));
        cuisine.appliances.add(new Appliance(ApplianceType.CUISSON, 7000));
        Room buanderie = room("Buanderie", 1, 1, 1, false, 30);
        buanderie.appliances.add(new Appliance(ApplianceType.LAVE_LINGE, 2500));
        buanderie.appliances.add(new Appliance(ApplianceType.SECHE_LINGE, 2800));
        Result r6 = Engine.compute(Arrays.asList(cuisine, buanderie), mixed);
        Circuit cuisson = r6.circuits.stream()
            .filter(c -> c.kind.contains("cuisson")).findFirst().orElseThrow();
        check(cuisson.cable.equals("XVB 3G6") && cuisson.breakerA == 32,
              "cuisson 7000 W mono -> 3G6 / 32 A");
        check(r6.circuits.stream().filter(c -> c.kind.contains("lave-linge"))
              .allMatch(c -> c.rcdMa == 30 && c.breakerA == 20), "lave-linge dédié 20 A / 30 mA");
        check(r6.circuits.stream().filter(c -> c.kind.contains("four"))
              .allMatch(c -> c.rcdMa == 300), "four dédié 300 mA (simplifié)");

        // 7) Cuisson 9000 W -> alerte > 32 A, calibre plafonné 32 A
        Room c2 = room("Cuisine", 0, 0, 0, false, 20);
        c2.appliances.add(new Appliance(ApplianceType.CUISSON, 9000));
        Result r7 = Engine.compute(Collections.singletonList(c2), mixed);
        check(r7.circuits.get(0).breakerA == 32
              && r7.alerts.stream().anyMatch(a -> a.contains("32 A")),
              "cuisson 9000 W -> alerte dépassement 32 A");

        // 8) Appareil fixe >=2600 dédié sans alerte seuil ; 2000 W -> alerte seuil
        Room g1 = room("Garage", 0, 0, 0, false, 20);
        g1.appliances.add(new Appliance(ApplianceType.APPAREIL_FIXE, 3000));
        Room g2 = room("Atelier", 0, 0, 0, false, 20);
        g2.appliances.add(new Appliance(ApplianceType.APPAREIL_FIXE, 2000));
        Result r8 = Engine.compute(Arrays.asList(g1, g2), mixed);
        check(r8.circuits.size() == 2 && r8.alerts.stream().anyMatch(a -> a.contains("2600")),
              "appareil fixe 2000 W -> alerte seuil 2600 W, dédié conservé");

        // 9) Chauffage fixe 5000 W > 20 A -> alerte dépassement
        Room h = room("Salon", 0, 0, 0, false, 20);
        h.appliances.add(new Appliance(ApplianceType.CHAUFFAGE_FIXE, 5000));
        Result r9 = Engine.compute(Collections.singletonList(h), mixed);
        check(r9.alerts.stream().anyMatch(a -> a.contains("> 20 A")),
              "chauffage 5000 W -> alerte > 20 A");

        // 10) Option 30 mA partout : prises sèches aussi en 30 mA
        Options all30 = new Options(); all30.rcd30Everywhere = true;
        Result r10 = Engine.compute(Collections.singletonList(
            room("Salon", 6, 2, 1, false, 40)), all30);
        check(r10.circuits.stream().allMatch(c -> c.rcdMa == 30), "option 30 mA partout");

        // 11) Matériel : boîtes, modules, tableau recommandé >= occupés
        check(r1.material.flushBoxes == 17, "boîtes encastrement = socles + interrupteurs");
        check(r1.material.modulesRecommended >= r1.material.modulesUsed,
              "tableau recommandé >= modules occupés");
        check(r6.material.cableBySection.containsKey("XVB 3G6"), "câble 3G6 dans le matériel");

        // 12) Longueur absente -> alerte + forfait (câble > 0)
        Result r12 = Engine.compute(Collections.singletonList(
            room("Bureau", 4, 1, 1, false, 0)), mixed);
        check(r12.alerts.stream().anyMatch(a -> a.contains("longueur"))
              && r12.material.cableBySection.values().stream().allMatch(v -> v > 0),
              "longueur absente -> alerte + forfait câble");

        // 13) Rapport contient avertissement RGIE / organisme agréé
        String rep = Engine.report(Collections.singletonList(room("Salon", 4, 1, 1, false, 30)),
            mixed, Engine.compute(Collections.singletonList(room("Salon", 4, 1, 1, false, 30)), mixed));
        check(rep.contains("organisme agréé") && rep.contains("RGIE"), "rapport : avertissement présent");
        check(rep.contains("C1"), "rapport : circuits numérotés");

        // 14) Aucun circuit prises/mixte ne dépasse 8 points (gros cas)
        List<Room> big = Arrays.asList(
            room("R1", 20, 6, 3, false, 80), room("R2", 15, 5, 2, true, 60),
            room("R3", 9, 9, 4, false, 70));
        Result r14 = Engine.compute(big, mixed);
        check(r14.circuits.stream().allMatch(c -> c.points() <= 8),
              "gros cas : aucun circuit > 8 points");
        check(r14.material.rcd30 == (int) Math.ceil(
                r14.circuits.stream().filter(c -> c.rcdMa == 30).count() / 8.0),
              "diff 30 mA : max 8 circuits par différentiel");

        System.out.println("\n" + passed + " tests OK");
    }
}
