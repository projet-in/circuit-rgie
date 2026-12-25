# Circuit RGIE — Android, gratuit, sans serveur

Estimation simplifiée des circuits électriques domestiques belges, pièce par
pièce, pour électricien. 100 % local : aucun serveur propre, aucun compte,
aucune pub, aucune donnée envoyée. Internet uniquement pour « Mise à jour » (GitHub Releases) et la lecture
de la page officielle RGIE du SPF Économie (bouton « RGIE officiel » +
contrôle automatique silencieux au lancement, max 1×/24 h).

- Package : `be.circuitrgie` — version 1.1.0 (code 2, non publiée ;
  dernière publiée : v1.0.0), Android 8+ (minSdk 26)
- APK signé : `build/manual/circuit-rgie.apk` (clé propre à l'app dans
  `signing/`, gitignorée, jamais publiée — la sauvegarder : les mises à jour
  doivent garder la même signature)
- Certificat SHA-256 v1.0.0 :
  `601c2558a8823bc831b68bfc35ff251136eb0ffa764c41b7d2767d4068b6ea8d`

## Saisie (par pièce)

Nom, prises (une double/multiple = 1 point), points lumineux,
interrupteurs, pièce humide/extérieur (30 mA, aussi détecté au nom :
bain/douche/terrasse/jardin/buanderie…), appareils dédiés (type +
puissance W), et pose par pièce : cloison (placo/brique/béton), plafond
(faux plafond/dalle/apparent), saignée/apparent/goulotte/tube, distance
au tableau (m), hauteurs plafond/prises/interrupteurs (m), dimensions
optionnelles de la pièce. Réserves câble modifiables en haut d'écran
(par prise, par interrupteur, au tableau, réserve d'achat %). Groupes
de blochets séparés prises/interrupteurs : nombre de blochets simples,
doubles/triples/quadruples horizontaux ou verticaux (vide = 1 simple
par prise/interrupteur). Mètres de câble automatiques par circuit et au
total, type de câble choisi selon la pose (XVB en saignée, XGB en
apparent/goulotte/tube) ; longueur câble manuelle par pièce possible,
prioritaire sur l'auto. Saisie conservée sur l'appareil
(SharedPreferences, ancienne saisie sans pose/blochets toujours lue).

## Règles simplifiées codées (v1)

- Prises : max 8 prises/circuit, 3G2,5, disjoncteur 20 A.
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
- Câble : mètres automatiques par segment circuit × pièce (départ
  tableau/liaisons + distribution + descentes selon hauteurs + réserves,
  détours cloison/plafond/pose), type XVB (saignée) ou XGB
  (apparent/goulotte/tube), affichés par circuit et au total ; longueur
  manuelle de pièce prioritaire si renseignée, répartie au prorata des
  points (dédié = poids 2).
- Matériel agrégé : câble par type+section + réserve d'achat (défaut
  +10 %) arrondi à 5 m, total à acheter, disjoncteurs par calibre,
  différentiels, prises, interrupteurs, points lumineux, blochets par
  type/orientation (simple, double/triple/quadruple horizontal/vertical,
  détail prises/interrupteurs), plaques de finition en nombre et
  orientation (1 par blochet, même taille/orientation), boîtes de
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

## Mise à jour de l'app

Dépôt : **`projet-in/circuit-rgie`** (constante `REPO` dans
`UpdateChecker.java`), v1.0.0 publiée. L'app lit
`GET /repos/projet-in/circuit-rgie/releases/latest`, compare `tag_name`
(ex. `v1.0.0`) à sa version et propose le téléchargement de l'asset
`.apk` (message explicite si la release plus récente n'a pas d'APK).
`VERSION` dans `UpdateChecker.java` doit rester alignée avec
`VERSION_NAME`/`VERSION_CODE` de `scripts/build-apk.sh`.

## Source officielle RGIE en ligne (SPF Économie) — mécanisme honnête

- Source officielle unique : page SPF Économie « Règlement général sur
  les installations électriques (RGIE) - Livres 1, 2 et 3 »
  https://economie.fgov.be/fr/publications/reglement-general-sur-les
  (les liens PDF y sont de la forme `/fr/file/<id>/download?token=…`,
  jeton instable : jamais codés en dur, extraits de la page si lisible).
- Référence versionnée affichée dans l'app (`RgieSource.java`) : Livre 1
  **version 07 du 15/09/2026** (AR du 13/08/2026, applicable dès le
  01/11/2026 : fin du scellage du différentiel général). Version 06 :
  AR du 06/10/2025, applicable 01/04/2026 (courant continu/batteries/PV,
  terminologie). D'après les résumés officiels, ni la v06 ni la v07 ne
  modifient les règles simplifiées codées — ce n'est pas une relecture
  article par article du Livre 1 complet.
- Lecture automatique : au lancement (max 1×/24 h, silencieux sauf
  changement) et via le bouton « RGIE officiel ». Détection de
  changement : requête conditionnelle ETag/Last-Modified (304 =
  inchangé), sinon empreinte SHA-256 du texte visible normalisé
  (scripts/styles/balises et jetons volatils retirés) comparée à la
  référence stockée sur l'appareil ; extraction du dernier « arrêté
  royal du … » mentionné et des liens PDF officiels.
- Si la page a changé : alerte explicite. **Les règles codées ne sont
  jamais modifiées automatiquement** — une nouvelle règle RGIE =
  relecture humaine + mise à jour de l'app via GitHub Releases.
  L'empreinte de référence n'avance que si l'utilisateur marque
  « vu » (sinon l'alerte revient, un 304 ne la masque pas).
- Limite réelle constatée le 25/12/2026 : economie.fgov.be répond par
  une protection anti-robot (« Please enable JavaScript… What code is
  in the image? ») à la lecture automatisée. Dans ce cas (ou hors
  ligne, ou page inattendue) l'app affiche « non vérifiable » — jamais
  « à jour » — et propose d'ouvrir la page officielle dans le
  navigateur pour contrôler à l'œil. Aucun contournement anti-robot.

## Build / tests

```bash
bash scripts/run-tests.sh   # tests JVM moteur + source RGIE/UpdateChecker
bash scripts/build-apk.sh   # tests + APK signé build/manual/circuit-rgie.apk
```

Build manuel sans Gradle (aapt2 + javac + d8 + zipalign + apksigner,
JDK 17 + SDK 35 dans `~/workspace/tools/`). Moteur pur Java
(`Engine.java`) testable hors Android ; aucun test sur appareil réel
effectué à ce stade.

## Sources consultées (2026-12-25)

- Règles simplifiées : cahier des charges de David (voir ci-dessus).
- Source officielle RGIE : SPF Économie,
  https://economie.fgov.be/fr/publications/reglement-general-sur-les
  (Livre 1 version 07 du 15/09/2026 ; page protégée anti-robot à la
  lecture automatisée le 25/12/2026, version/date relevées via l'index
  de recherche du PDF officiel et le résumé officiel de la page).
- Recoupement 30 mA / 8 prises / calibres (sources secondaires) :
  - https://calculpro.be/outils/electricite/dimensionnement-tableau-electrique
  - https://calculpro.be/outils/electricite/section-cable
  - https://amperio.be/blog/differentiels-300-30-ma
  - https://planelec.be/fr/blog/30ma-ddr-par-prise
  - https://www.schemaunifilaire.app/blog/qu-est-ce-que-le-rgie
