# Circuit RGIE — Android, gratuit, sans serveur

Estimation simplifiée des circuits électriques domestiques belges, pièce par
pièce, pour électricien. 100 % local : aucun serveur propre, aucun compte,
aucune pub, aucune donnée envoyée. Internet uniquement si on appuie sur
« Mise à jour » (lecture GitHub Releases).

- Package : `be.circuitrgie` — version 1.0.0 (code 1), Android 8+ (minSdk 26)
- APK signé : `build/manual/circuit-rgie.apk` (clé propre à l'app dans
  `signing/`, gitignorée, jamais publiée — la sauvegarder : les mises à jour
  doivent garder la même signature)
- Certificat SHA-256 v1.0.0 :
  `601c2558a8823bc831b68bfc35ff251136eb0ffa764c41b7d2767d4068b6ea8d`

## Saisie (par pièce)

Nom, socles de prise (un double/multiple = 1 point), points lumineux,
interrupteurs, pièce humide/extérieur (30 mA, aussi détecté au nom :
bain/douche/terrasse/jardin/buanderie…), longueur câble totale estimée
dans la pièce (m), appareils dédiés (type + puissance W).
Saisie conservée sur l'appareil (SharedPreferences).

## Règles simplifiées codées (v1)

- Prises : max 8 socles/circuit, XVB 3G2,5, disjoncteur 20 A.
- Éclairage : XVB 3G1,5, 16 A ; au moins 2 circuits portant de l'éclairage
  si plus de 2 locaux (scission automatique si un seul circuit).
- Mixte prises+éclairage (option, défaut oui) : les points lumineux comptent
  comme des points, max 8 au total, XVB 3G2,5, **16 A** (choix prudent :
  plafond éclairage). Option décochée = circuits prises et éclairage séparés.
- Dédiés : lave-linge, sèche-linge, lave-vaisselle, four, cuisson, chauffage
  fixe, appareil fixe ≥ 2600 W → XVB 3G2,5 / 20 A, sauf cuisson XVB 3G6 avec
  disjoncteur selon puissance mono 230 V (20/25/32 A, plafond 32 A retenu,
  tableau 40 A ; alerte au-delà).
- Différentiel général 300 mA ; 30 mA pour salle de bain, lave-linge,
  sèche-linge, lave-vaisselle, extérieur/humide. Max 8 circuits par
  différentiel 30 mA. Option « 30 mA aussi sur prises/éclairage »
  (neuf / grosse modification) décochée par défaut, à cocher si applicable.
- Regroupement : les points sont mis en circuits dans l'ordre des pièces,
  sans mélanger pièces humides (30 mA) et sèches (300 mA).
- Câble : longueur de pièce répartie au prorata des points (dédié = poids 2) ;
  si non renseignée, forfait 15 m/circuit estimé + alerte.
- Matériel agrégé : câble par section +10 % de réserve arrondi à 5 m,
  disjoncteurs par calibre, différentiels, socles, interrupteurs, points
  lumineux, boîtes d'encastrement (socles+interrupteurs), boîtes de
  dérivation estimées (1/pièce desservie), modules tableau estimés
  (disjoncteur/différentiel = 2 modules) et taille de coffret conseillée
  avec ±30 % de réserve.
- Alertes : dépassements (cuisson > 32 A, dédié > 20 A, puissance dédiée
  totale > 40 A mono), seuil 2600 W non atteint, éclairage sans
  interrupteur, longueur câble absente, min. 2 circuits d'éclairage.
- Export PDF A4 via `PdfDocument` Android + partage (FileProvider maison,
  seul le PDF généré est exposé).

> ⚠ Estimation seulement, règles simplifiées — pas le RGIE complet
> (pas de chute de tension, sélectivité, terre, volumes salle de bain,
> schémas unifilaire/position, etc.). Vérifier le RGIE en vigueur, les
> conditions du GRD et faire contrôler par un organisme agréé avant
> mise en service.

## Point d'attention RGIE récent

Depuis l'AR du 5 mars 2023, en neuf / modification importante, les circuits
de prises (non dédiés à un appareil fixe) et d'éclairage sont aussi derrière
un différentiel 30 mA max, type A au moins, 8 circuits max par différentiel,
différentiel général 300 mA max / 40 A min en tête. La v1 code par défaut la
règle simplifiée demandée (30 mA humide/machines) et propose l'option
« 30 mA partout » pour le cas neuf — à valider par David selon son usage
(rénovation existante vs neuf).

## Mise à jour (à publier)

Dépôt discret proposé : **`projet-in/circuit-rgie`** (constante `REPO` dans
`UpdateChecker.java` — changer là si autre nom). L'app lit
`GET /repos/projet-in/circuit-rgie/releases/latest`, compare `tag_name`
(ex. `v1.0.0`) à sa version et propose le téléchargement de l'asset `.apk`.
Publication : créer le dépôt, pousser les sources (sans `signing/` ni
`build/`), créer une Release `v1.0.0` avec `circuit-rgie.apk` en asset.
Tant que ce n'est pas publié, le bouton affiche « Mise à jour indisponible ».

## Build / tests

```bash
bash scripts/run-tests.sh   # 29 tests JVM du moteur de calcul
bash scripts/build-apk.sh   # tests + APK signé build/manual/circuit-rgie.apk
```

Build manuel sans Gradle (aapt2 + javac + d8 + zipalign + apksigner,
JDK 17 + SDK 35 dans `~/workspace/tools/`). Moteur pur Java
(`Engine.java`) testable hors Android ; aucun test sur appareil réel
effectué à ce stade.

## Sources consultées (2026-12-25)

- Règles simplifiées : cahier des charges de David (voir ci-dessus).
- Recoupement 30 mA / 8 socles / calibres (sources secondaires, à confirmer
  dans le texte officiel du RGIE Livre 1, SPF Économie) :
  - https://calculpro.be/outils/electricite/dimensionnement-tableau-electrique
  - https://calculpro.be/outils/electricite/section-cable
  - https://amperio.be/blog/differentiels-300-30-ma
  - https://planelec.be/fr/blog/30ma-ddr-par-prise
  - https://www.schemaunifilaire.app/blog/qu-est-ce-que-le-rgie
