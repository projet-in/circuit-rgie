package be.circuitrgie;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Circuit RGIE — estimation simplifiée, 100 % local.
 * Aucun serveur, aucun compte, aucune pub. Internet uniquement pour
 * vérifier une mise à jour GitHub quand on appuie sur le bouton.
 */
public class MainActivity extends Activity {
    private LinearLayout roomsBox;
    private TextView resultView, rgieStatusView;
    private CheckBox mixedBox, all30Box;
    // Réserves câble (coefficients du moteur, modifiables, persistées).
    private EditText reservePoint, reserveSwitch, reserveBoard, reserveBuyPercent;
    private final List<RoomViews> roomViews = new ArrayList<>();
    private String lastReport = "";

    private static final class ApplianceViews {
        Spinner type; EditText power; LinearLayout row;
    }
    private static final class RoomViews {
        LinearLayout card;
        EditText name, sockets, lights, switches, cable;
        CheckBox wet;
        // Pose : cloison, plafond, saignée/apparent/goulotte/tube,
        // distance au tableau, hauteurs, dimensions de la pièce.
        Spinner wall, ceiling, install;
        EditText distance, ceilingHeight, socketHeight, switchHeight;
        EditText roomLength, roomWidth;
        // Blochets par groupe : [taille simple..quadruple][horizontal/vertical],
        // séparés prises / interrupteurs (simple : colonne horizontal seule).
        final EditText[][] socketBlochets = new EditText[4][2];
        final EditText[][] switchBlochets = new EditText[4][2];
        TextView cableInfo;
        LinearLayout appliancesBox;
        final List<ApplianceViews> appliances = new ArrayList<>();
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(32));
        scroll.addView(root);

        TextView title = text("Circuit RGIE", 24, true);
        root.addView(title);
        root.addView(text("Estimation simplifiée des circuits (Belgique) — v"
            + UpdateChecker.VERSION + " — gratuit, sans serveur, sans compte, sans pub.", 14, false));
        TextView warn = text("⚠ Règles simplifiées seulement. Vérifier le RGIE en vigueur, "
            + "les conditions du GRD et faire contrôler par un organisme agréé avant mise en service.", 14, true);
        warn.setTextColor(Color.rgb(160, 60, 0));
        root.addView(warn);
        root.addView(text(RgieSource.rulesReferenceLabel()
            + " Une nouvelle règle RGIE n'entre dans l'app que par une mise à jour"
            + " de l'app, jamais automatiquement.", 13, false));
        rgieStatusView = text(rgieStatusLabel(), 13, false);
        root.addView(rgieStatusView);
        root.addView(text("Saisie par pièce : prises (une double/multiple = 1 point), points "
            + "lumineux, interrupteurs, appareils dédiés (type + puissance W), pose "
            + "(cloison, plafond, saignée/apparent/goulotte/tube, distance au tableau, "
            + "hauteurs) pour les mètres de câble automatiques et le type de câble choisi "
            + "(XVB en saignée, XGB en apparent/goulotte/tube), groupes de blochets "
            + "prises/interrupteurs (simple/double/triple/quadruple, horizontal/vertical) "
            + "pour les plaques de finition. Câble manuel (m) seulement si on veut "
            + "remplacer le calcul automatique.", 14, false));

        mixedBox = check("Circuits mixtes prises+éclairage (max 8 points, 3G2,5, 16 A prudent)", true);
        root.addView(mixedBox);
        all30Box = check("30 mA aussi sur prises/éclairage (neuf / grosse modification — recommandé)", false);
        root.addView(all30Box);

        root.addView(text("Réserves câble :", 14, true));
        LinearLayout reserves = hRow();
        reservePoint = decimalField("0,30", "0,3");
        reserveSwitch = decimalField("0,20", "0,2");
        reserveBoard = decimalField("1", "1");
        reserveBuyPercent = decimalField("10", "10");
        reserves.addView(labeled("Rés./prise (m)", reservePoint), weight());
        reserves.addView(labeled("Rés./interr. (m)", reserveSwitch), weight());
        reserves.addView(labeled("Rés. tableau (m)", reserveBoard), weight());
        reserves.addView(labeled("Rés. achat (%)", reserveBuyPercent), weight());
        root.addView(reserves);

        roomsBox = new LinearLayout(this);
        roomsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(roomsBox);

        Button addRoom = button("＋ Ajouter une pièce");
        addRoom.setOnClickListener(v -> addRoomCard(new Engine.Room("", 0, 0, 0, false, 0)));
        root.addView(addRoom);

        LinearLayout row1 = hRow();
        Button calc = button("Calculer");
        calc.setOnClickListener(v -> calculate(true));
        Button pdf = button("PDF + partager");
        pdf.setOnClickListener(v -> sharePdf());
        row1.addView(calc, weight()); row1.addView(pdf, weight());
        root.addView(row1);

        LinearLayout row2 = hRow();
        Button example = button("Exemple");
        example.setOnClickListener(v -> { loadRooms(exampleRooms()); calculate(true); });
        Button clear = button("Tout effacer");
        clear.setOnClickListener(v -> {
            roomsBox.removeAllViews(); roomViews.clear();
            addRoomCard(new Engine.Room("", 0, 0, 0, false, 0));
            resultView.setText("");
        });
        Button update = button("Mise à jour");
        update.setOnClickListener(v -> checkUpdate());
        row2.addView(example, weight()); row2.addView(clear, weight()); row2.addView(update, weight());
        root.addView(row2);
        LinearLayout row3 = hRow();
        Button rgie = button("RGIE officiel (SPF Économie)");
        rgie.setOnClickListener(v -> checkRgie(true));
        Button rgieOpen = button("Ouvrir la page officielle");
        rgieOpen.setOnClickListener(v -> openOfficialRgie());
        row3.addView(rgie, weight()); row3.addView(rgieOpen, weight());
        root.addView(row3);

        resultView = text("", 14, false);
        resultView.setTextIsSelectable(true);
        root.addView(resultView);
        setContentView(scroll);

        List<Engine.Room> restored = restore();
        loadRooms(restored.isEmpty() ? exampleRooms() : restored);
        calculate(false);
        maybeAutoCheckRgie();
    }

    @Override protected void onPause() {
        super.onPause();
        save();
    }

    // ---------- Construction des cartes pièce ----------
    private void loadRooms(List<Engine.Room> rooms) {
        roomsBox.removeAllViews();
        roomViews.clear();
        for (Engine.Room r : rooms) addRoomCard(r);
        if (rooms.isEmpty()) addRoomCard(new Engine.Room("", 0, 0, 0, false, 0));
    }

    private void addRoomCard(Engine.Room room) {
        RoomViews rv = new RoomViews();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(12), dp(12), dp(12));
        card.setBackgroundColor(Color.rgb(243, 245, 248));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(8), 0, dp(8));
        card.setLayoutParams(lp);
        rv.card = card;

        rv.name = field("Nom de la pièce (ex. Cuisine, Salle de bain…)", room.name, false);
        card.addView(rv.name);
        LinearLayout nums = hRow();
        rv.sockets = field("Prises", num(room.sockets), true);
        rv.lights = field("Points lum.", num(room.lightPoints), true);
        rv.switches = field("Interrupteurs", num(room.switches), true);
        rv.cable = decimalField("auto si vide",
            room.cableMeters > 0 ? trimNum(room.cableMeters) : "");
        nums.addView(labeled("Prises", rv.sockets), weight());
        nums.addView(labeled("Éclairage", rv.lights), weight());
        nums.addView(labeled("Interr.", rv.switches), weight());
        nums.addView(labeled("Câble man. (m)", rv.cable), weight());
        card.addView(nums);

        rv.wet = check("Pièce humide / extérieur (30 mA)", room.wet);
        card.addView(rv.wet);

        // --- Pose : type de câble choisi + mètres automatiques ---
        card.addView(text("Pose (câble auto si câble manuel vide) :", 14, true));
        LinearLayout pose1 = hRow();
        rv.install = enumSpinner(Engine.InstallMethod.values(), room.installMethod());
        rv.wall = enumSpinner(Engine.WallType.values(), room.wallType());
        pose1.addView(labeled("Pose", rv.install), weight());
        pose1.addView(labeled("Cloison", rv.wall), weight());
        card.addView(pose1);
        LinearLayout pose2 = hRow();
        rv.ceiling = enumSpinner(Engine.CeilingType.values(), room.ceilingType());
        rv.distance = decimalField("défaut 10",
            room.distanceToBoardMeters > 0 ? trimNum(room.distanceToBoardMeters) : "");
        pose2.addView(labeled("Plafond", rv.ceiling), weight());
        pose2.addView(labeled("Distance tableau (m)", rv.distance), weight());
        card.addView(pose2);
        LinearLayout heights = hRow();
        rv.ceilingHeight = decimalField("2,50", trimNum(room.ceilingHeightMeters));
        rv.socketHeight = decimalField("0,30", trimNum(room.socketHeightMeters));
        rv.switchHeight = decimalField("1,10", trimNum(room.switchHeightMeters));
        heights.addView(labeled("Haut. plafond (m)", rv.ceilingHeight), weight());
        heights.addView(labeled("Haut. prises (m)", rv.socketHeight), weight());
        heights.addView(labeled("Haut. interr. (m)", rv.switchHeight), weight());
        card.addView(heights);
        LinearLayout dims = hRow();
        rv.roomLength = decimalField("optionnel",
            room.roomLengthMeters > 0 ? trimNum(room.roomLengthMeters) : "");
        rv.roomWidth = decimalField("optionnel",
            room.roomWidthMeters > 0 ? trimNum(room.roomWidthMeters) : "");
        dims.addView(labeled("Longueur pièce (m)", rv.roomLength), weight());
        dims.addView(labeled("Largeur pièce (m)", rv.roomWidth), weight());
        card.addView(dims);
        rv.cableInfo = text("", 13, false);
        card.addView(rv.cableInfo);

        // --- Blochets par groupe, prises et interrupteurs séparés ---
        card.addView(text("Blochets (nombre par groupe ; vide = 1 simple par "
            + "prise/interrupteur ; 1 plaque de finition par blochet) :", 14, true));
        card.addView(text("1 = simple, 2H/2V = double horizontal/vertical, "
            + "3H/3V = triple, 4H/4V = quadruple.", 12, false));
        card.addView(blochetRow("Prises", rv.socketBlochets, room.socketBlochets));
        card.addView(blochetRow("Interr.", rv.switchBlochets, room.switchBlochets));

        card.addView(text("Appareils dédiés :", 14, true));
        rv.appliancesBox = new LinearLayout(this);
        rv.appliancesBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(rv.appliancesBox);
        for (Engine.Appliance a : room.appliances) addApplianceRow(rv, a);

        LinearLayout actions = hRow();
        Button addApp = button("＋ Appareil dédié");
        addApp.setOnClickListener(v -> addApplianceRow(rv,
            new Engine.Appliance(Engine.ApplianceType.LAVE_LINGE, 0)));
        Button remove = button("Supprimer la pièce");
        remove.setOnClickListener(v -> { roomsBox.removeView(card); roomViews.remove(rv); });
        actions.addView(addApp, weight()); actions.addView(remove, weight());
        card.addView(actions);

        roomViews.add(rv);
        roomsBox.addView(card);
    }

    /** Ligne de saisie des groupes de blochets d'un usage (prises/interrupteurs). */
    private View blochetRow(String usage, EditText[][] fields,
                            List<Engine.BlochetGroup> groups) {
        int[][] counts = new int[4][2];
        if (groups != null) for (Engine.BlochetGroup g : groups) {
            if (g == null || g.size == null || g.count <= 0) continue;
            int o = (g.size == Engine.BlochetSize.SIMPLE || g.orientation == null)
                ? 0 : g.orientation.ordinal();
            counts[g.size.ordinal()][o] += g.count;
        }
        String[] labels = {"1", "2H", "2V", "3H", "3V", "4H", "4V"};
        int[][] slots = {{0, 0}, {1, 0}, {1, 1}, {2, 0}, {2, 1}, {3, 0}, {3, 1}};
        LinearLayout row = hRow();
        TextView name = text(usage, 13, true);
        row.addView(name, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
        for (int i = 0; i < labels.length; i++) {
            EditText f = field(labels[i], num(counts[slots[i][0]][slots[i][1]]), true);
            fields[slots[i][0]][slots[i][1]] = f;
            row.addView(labeled(labels[i], f), weight());
        }
        return row;
    }

    private Spinner enumSpinner(Engine.InstallMethod[] values, Engine.InstallMethod sel) {
        List<String> labels = new ArrayList<>();
        for (Engine.InstallMethod v : values) labels.add(v.label);
        return spinner(labels, sel == null ? 0 : sel.ordinal());
    }
    private Spinner enumSpinner(Engine.WallType[] values, Engine.WallType sel) {
        List<String> labels = new ArrayList<>();
        for (Engine.WallType v : values) labels.add(v.label);
        return spinner(labels, sel == null ? 0 : sel.ordinal());
    }
    private Spinner enumSpinner(Engine.CeilingType[] values, Engine.CeilingType sel) {
        List<String> labels = new ArrayList<>();
        for (Engine.CeilingType v : values) labels.add(v.label);
        return spinner(labels, sel == null ? 0 : sel.ordinal());
    }
    private Spinner spinner(List<String> labels, int selected) {
        Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<>(this,
            android.R.layout.simple_spinner_dropdown_item, labels));
        sp.setSelection(selected);
        return sp;
    }

    private void addApplianceRow(RoomViews rv, Engine.Appliance appliance) {
        ApplianceViews av = new ApplianceViews();
        LinearLayout row = hRow();
        av.row = row;
        List<String> labels = new ArrayList<>();
        for (Engine.ApplianceType t : Engine.ApplianceType.values()) labels.add(t.label);
        av.type = new Spinner(this);
        av.type.setAdapter(new ArrayAdapter<>(this,
            android.R.layout.simple_spinner_dropdown_item, labels));
        av.type.setSelection(appliance.type.ordinal());
        av.power = field("Puissance W", appliance.powerW > 0 ? num(appliance.powerW) : "", true);
        Button remove = button("✕");
        remove.setOnClickListener(v -> { rv.appliancesBox.removeView(row); rv.appliances.remove(av); });
        row.addView(av.type, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 2f));
        row.addView(av.power, weight());
        row.addView(remove);
        rv.appliances.add(av);
        rv.appliancesBox.addView(row);
    }

    // ---------- Lecture / calcul ----------
    private List<Engine.Room> collect() {
        List<Engine.Room> rooms = new ArrayList<>();
        for (RoomViews rv : roomViews) {
            Engine.Room r = new Engine.Room();
            r.name = rv.name.getText().toString().trim();
            r.sockets = parseInt(rv.sockets);
            r.lightPoints = parseInt(rv.lights);
            r.switches = parseInt(rv.switches);
            r.wet = rv.wet.isChecked();
            r.cableMeters = parseDouble(rv.cable);
            r.install = Engine.InstallMethod.values()[rv.install.getSelectedItemPosition()];
            r.wall = Engine.WallType.values()[rv.wall.getSelectedItemPosition()];
            r.ceiling = Engine.CeilingType.values()[rv.ceiling.getSelectedItemPosition()];
            r.distanceToBoardMeters = parseDouble(rv.distance);
            r.ceilingHeightMeters = parseDouble(rv.ceilingHeight);
            r.socketHeightMeters = parseDouble(rv.socketHeight);
            r.switchHeightMeters = parseDouble(rv.switchHeight);
            r.roomLengthMeters = parseDouble(rv.roomLength);
            r.roomWidthMeters = parseDouble(rv.roomWidth);
            collectBlochets(rv.socketBlochets, r.socketBlochets);
            collectBlochets(rv.switchBlochets, r.switchBlochets);
            for (ApplianceViews av : rv.appliances) {
                Engine.ApplianceType t = Engine.ApplianceType.values()[av.type.getSelectedItemPosition()];
                r.appliances.add(new Engine.Appliance(t, parseInt(av.power)));
            }
            rooms.add(r);
        }
        return rooms;
    }

    private static void collectBlochets(EditText[][] fields,
                                        List<Engine.BlochetGroup> out) {
        for (Engine.BlochetSize size : Engine.BlochetSize.values())
            for (Engine.Orientation o : Engine.Orientation.values()) {
                if (size == Engine.BlochetSize.SIMPLE
                        && o == Engine.Orientation.VERTICAL) continue;
                EditText f = fields[size.ordinal()][o.ordinal()];
                int count = f == null ? 0 : parseInt(f);
                if (count > 0) out.add(new Engine.BlochetGroup(size, o, count));
            }
    }

    private Engine.Options options() {
        Engine.Options o = new Engine.Options();
        o.mixedCircuits = mixedBox.isChecked();
        o.rcd30Everywhere = all30Box.isChecked();
        o.cableCoefficients.reservePerPointMeters = parseDouble(reservePoint);
        o.cableCoefficients.reservePerSwitchMeters = parseDouble(reserveSwitch);
        o.cableCoefficients.boardReserveMeters = parseDouble(reserveBoard);
        o.cableCoefficients.materialReservePercent = parseDouble(reserveBuyPercent);
        return o;
    }

    private void calculate(boolean toast) {
        List<Engine.Room> rooms = collect();
        Engine.Options opt = options();
        Engine.Result res = Engine.compute(rooms, opt);
        lastReport = Engine.report(rooms, opt, res);
        resultView.setText(lastReport);
        for (int i = 0; i < rooms.size() && i < roomViews.size(); i++) {
            Engine.Room room = rooms.get(i);
            double meters = 0;
            java.util.Set<String> types = new java.util.LinkedHashSet<>();
            for (Engine.Circuit c : res.circuits)
                for (Engine.CableSegment seg : c.cableSegments)
                    if (seg.room == room) { meters += seg.meters; types.add(seg.cable); }
            roomViews.get(i).cableInfo.setText("Câble pièce : " + Engine.fmt(meters)
                + " m — type choisi : " + Engine.cableTypeFor(room.installMethod())
                + " (" + room.installMethod().label + ")"
                + (types.isEmpty() ? "" : " — " + String.join(", ", types))
                + (room.cableMeters > 0 ? " — saisie manuelle prioritaire"
                                         : " — calcul automatique"));
        }
        save();
        if (toast) Toast.makeText(this, res.circuits.size() + " circuit(s), câble total "
            + Engine.fmt(res.totalCableMeters) + " m, "
            + res.alerts.size() + " alerte(s)", Toast.LENGTH_SHORT).show();
    }

    private void sharePdf() {
        calculate(false);
        try {
            File pdf = PdfExporter.export(this, lastReport);
            Uri uri = Uri.parse("content://be.circuitrgie.share/circuit-rgie.pdf");
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/pdf");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, "Circuit RGIE — estimation simplifiée");
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Partager le PDF"));
        } catch (Exception e) {
            Toast.makeText(this, "PDF impossible : " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void checkUpdate() {
        Toast.makeText(this, "Vérification GitHub…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                UpdateChecker.Update u = UpdateChecker.checkLatest();
                runOnUiThread(() -> {
                    if (u.newer && u.apkUrl != null) {
                        new AlertDialog.Builder(this)
                            .setTitle("Mise à jour " + u.tag)
                            .setMessage("Version actuelle " + UpdateChecker.VERSION
                                + ". Télécharger l'APK depuis GitHub ? Android demandera confirmation.")
                            .setPositiveButton("Télécharger", (d, w) ->
                                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u.apkUrl))))
                            .setNegativeButton("Plus tard", null)
                            .show();
                    } else if (u.newer) {
                        Toast.makeText(this, "Version " + u.tag + " publiée mais sans "
                            + "APK téléchargeable dans la release : voir GitHub.",
                            Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "À jour (version " + UpdateChecker.VERSION
                            + ", dernière release " + u.tag + ")", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                    "Mise à jour indisponible : " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    // ---------- Source officielle RGIE (SPF Économie) ----------
    private void openOfficialRgie() {
        startActivity(new Intent(Intent.ACTION_VIEW,
            Uri.parse(RgieSource.OFFICIAL_PAGE_URL)));
    }

    private String rgieStatusLabel() {
        SharedPreferences p = getSharedPreferences("circuit-rgie", MODE_PRIVATE);
        String last = p.getString("rgie_last_label", "");
        return "Source officielle : " + RgieSource.OFFICIAL_PAGE_URL
            + (last == null || last.isEmpty()
                ? "\nDernier contrôle automatique : jamais (contrôle au lancement, max 1×/24 h)."
                : "\nDernier contrôle : " + last);
    }

    private void maybeAutoCheckRgie() {
        SharedPreferences p = getSharedPreferences("circuit-rgie", MODE_PRIVATE);
        long last = p.getLong("rgie_last_check_ms", 0);
        if (System.currentTimeMillis() - last < 24L * 60 * 60 * 1000) return;
        checkRgie(false);
    }

    private void checkRgie(boolean manual) {
        if (manual) Toast.makeText(this, "Lecture page officielle SPF Économie…",
            Toast.LENGTH_SHORT).show();
        SharedPreferences p = getSharedPreferences("circuit-rgie", MODE_PRIVATE);
        String prevSha = p.getString("rgie_sha256", "");
        String prevEtag = p.getString("rgie_etag", "");
        String prevModified = p.getString("rgie_last_modified", "");
        new Thread(() -> {
            RgieSource.Result r = RgieSource.check(prevSha, prevEtag, prevModified);
            runOnUiThread(() -> onRgieResult(r, manual));
        }).start();
    }

    private void onRgieResult(RgieSource.Result r, boolean manual) {
        String date = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm",
            java.util.Locale.FRENCH).format(new java.util.Date());
        String stateLabel;
        switch (r.state) {
            case BASELINE: stateLabel = "référence enregistrée"; break;
            case UNCHANGED: stateLabel = "page inchangée"; break;
            case CHANGED: stateLabel = "PAGE MODIFIÉE — vérifier"; break;
            default: stateLabel = "non vérifiable"; break;
        }
        SharedPreferences.Editor e =
            getSharedPreferences("circuit-rgie", MODE_PRIVATE).edit();
        e.putLong("rgie_last_check_ms", System.currentTimeMillis());
        e.putString("rgie_last_label", date + " — " + stateLabel);
        // Référence (empreinte + ETag/Last-Modified) n'avance qu'après
        // lecture réussie et, en cas de changement, seulement si
        // l'utilisateur le marque vu — sinon un 304 ultérieur masquerait
        // l'alerte.
        if (r.state == RgieSource.State.BASELINE
                || r.state == RgieSource.State.UNCHANGED) {
            if (r.sha256 != null) e.putString("rgie_sha256", r.sha256);
            if (r.etag != null) e.putString("rgie_etag", r.etag);
            if (r.lastModified != null) e.putString("rgie_last_modified", r.lastModified);
        }
        e.apply();
        rgieStatusView.setText(rgieStatusLabel());

        String extra = r.latestArMention == null ? ""
            : "\nDernier arrêté mentionné sur la page : " + r.latestArMention + ".";
        if (r.state == RgieSource.State.CHANGED) {
            new AlertDialog.Builder(this)
                .setTitle("⚠ RGIE officiel : page modifiée")
                .setMessage(r.detail + extra)
                .setPositiveButton("Ouvrir la page officielle",
                    (d, w) -> openOfficialRgie())
                .setNeutralButton("Vérifier mise à jour app", (d, w) -> checkUpdate())
                .setNegativeButton("Marquer comme vu", (d, w) -> {
                    SharedPreferences.Editor ed = getSharedPreferences(
                        "circuit-rgie", MODE_PRIVATE).edit();
                    if (r.sha256 != null) ed.putString("rgie_sha256", r.sha256);
                    if (r.etag != null) ed.putString("rgie_etag", r.etag);
                    if (r.lastModified != null)
                        ed.putString("rgie_last_modified", r.lastModified);
                    ed.apply();
                })
                .show();
        } else if (manual) {
            new AlertDialog.Builder(this)
                .setTitle("RGIE officiel (SPF Économie)")
                .setMessage(r.detail + extra + "\n\n" + RgieSource.rulesReferenceLabel())
                .setPositiveButton("Ouvrir la page officielle",
                    (d, w) -> openOfficialRgie())
                .setNegativeButton("Fermer", null)
                .show();
        }
        // Contrôle automatique silencieux sauf changement : pas de toast.
    }

    // ---------- Persistance locale ----------
    private void save() {
        StringBuilder sb = new StringBuilder();
        for (Engine.Room r : collect()) {
            sb.append(clean(r.name)).append('\t').append(r.sockets).append('\t')
              .append(r.lightPoints).append('\t').append(r.switches).append('\t')
              .append(r.wet ? 1 : 0).append('\t').append(r.cableMeters).append('\t');
            for (int i = 0; i < r.appliances.size(); i++) {
                if (i > 0) sb.append(';');
                sb.append(r.appliances.get(i).type.name()).append(':')
                  .append(r.appliances.get(i).powerW);
            }
            // Pose + blochets (ajoutés après les anciens champs : une
            // ancienne saisie sans ces colonnes reste lisible).
            sb.append('\t').append(r.wallType().name())
              .append('\t').append(r.ceilingType().name())
              .append('\t').append(r.installMethod().name())
              .append('\t').append(r.distanceToBoardMeters)
              .append('\t').append(r.ceilingHeightMeters)
              .append('\t').append(r.socketHeightMeters)
              .append('\t').append(r.switchHeightMeters)
              .append('\t').append(r.roomLengthMeters)
              .append('\t').append(r.roomWidthMeters)
              .append('\t').append(encodeBlochets(r.socketBlochets))
              .append('\t').append(encodeBlochets(r.switchBlochets));
            sb.append('\n');
        }
        getSharedPreferences("circuit-rgie", MODE_PRIVATE).edit()
            .putString("rooms", sb.toString())
            .putBoolean("mixed", mixedBox.isChecked())
            .putBoolean("all30", all30Box.isChecked())
            .putString("reserve_point", reservePoint.getText().toString())
            .putString("reserve_switch", reserveSwitch.getText().toString())
            .putString("reserve_board", reserveBoard.getText().toString())
            .putString("reserve_buy_percent", reserveBuyPercent.getText().toString())
            .apply();
    }

    private static String encodeBlochets(List<Engine.BlochetGroup> groups) {
        StringBuilder sb = new StringBuilder();
        for (Engine.BlochetGroup g : groups) {
            if (g == null || g.size == null || g.count <= 0) continue;
            if (sb.length() > 0) sb.append(';');
            sb.append(g.size.name()).append(':')
              .append(g.orientation == null ? "HORIZONTAL" : g.orientation.name())
              .append(':').append(g.count);
        }
        return sb.toString();
    }

    private static void decodeBlochets(String data, List<Engine.BlochetGroup> out) {
        if (data == null || data.isEmpty()) return;
        for (String part : data.split(";")) {
            try {
                String[] kv = part.split(":");
                out.add(new Engine.BlochetGroup(
                    Engine.BlochetSize.valueOf(kv[0]),
                    Engine.Orientation.valueOf(kv[1]),
                    Integer.parseInt(kv[2])));
            } catch (Exception ignored) { }
        }
    }

    private List<Engine.Room> restore() {
        SharedPreferences p = getSharedPreferences("circuit-rgie", MODE_PRIVATE);
        mixedBox.setChecked(p.getBoolean("mixed", true));
        all30Box.setChecked(p.getBoolean("all30", false));
        reservePoint.setText(p.getString("reserve_point", "0,3"));
        reserveSwitch.setText(p.getString("reserve_switch", "0,2"));
        reserveBoard.setText(p.getString("reserve_board", "1"));
        reserveBuyPercent.setText(p.getString("reserve_buy_percent", "10"));
        List<Engine.Room> rooms = new ArrayList<>();
        String data = p.getString("rooms", "");
        if (data == null || data.trim().isEmpty()) return rooms;
        for (String line : data.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 6) continue;
            try {
                Engine.Room r = new Engine.Room(f[0], Integer.parseInt(f[1]),
                    Integer.parseInt(f[2]), Integer.parseInt(f[3]),
                    "1".equals(f[4]), Double.parseDouble(f[5]));
                if (f.length > 6 && !f[6].isEmpty()) {
                    for (String a : f[6].split(";")) {
                        String[] kv = a.split(":");
                        r.appliances.add(new Engine.Appliance(
                            Engine.ApplianceType.valueOf(kv[0]), Integer.parseInt(kv[1])));
                    }
                }
                // Pose + blochets : absents d'une ancienne saisie, défauts
                // du moteur conservés ; un champ illisible n'invalide pas
                // la pièce entière.
                try { if (f.length > 7) r.wall = Engine.WallType.valueOf(f[7]); }
                catch (Exception ignored) { }
                try { if (f.length > 8) r.ceiling = Engine.CeilingType.valueOf(f[8]); }
                catch (Exception ignored) { }
                try { if (f.length > 9) r.install = Engine.InstallMethod.valueOf(f[9]); }
                catch (Exception ignored) { }
                if (f.length > 10) r.distanceToBoardMeters = parseStored(f[10], 0);
                if (f.length > 11) r.ceilingHeightMeters = parseStored(f[11], 2.50);
                if (f.length > 12) r.socketHeightMeters = parseStored(f[12], 0.30);
                if (f.length > 13) r.switchHeightMeters = parseStored(f[13], 1.10);
                if (f.length > 14) r.roomLengthMeters = parseStored(f[14], 0);
                if (f.length > 15) r.roomWidthMeters = parseStored(f[15], 0);
                if (f.length > 16) decodeBlochets(f[16], r.socketBlochets);
                if (f.length > 17) decodeBlochets(f[17], r.switchBlochets);
                rooms.add(r);
            } catch (Exception ignored) { }
        }
        return rooms;
    }

    private List<Engine.Room> exampleRooms() {
        // Exemple en câble automatique (manuel vide) avec pose et blochets.
        List<Engine.Room> rooms = new ArrayList<>();
        Engine.Room salon = new Engine.Room("Salon", 6, 2, 2, false, 0);
        salon.wall = Engine.WallType.PLACO;
        salon.ceiling = Engine.CeilingType.FAUX_PLAFOND;
        salon.install = Engine.InstallMethod.SAIGNEE;
        salon.distanceToBoardMeters = 8;
        salon.roomLengthMeters = 5; salon.roomWidthMeters = 4;
        salon.addSocketBlochets(Engine.BlochetSize.DOUBLE, Engine.Orientation.HORIZONTAL, 2);
        salon.addSocketBlochets(Engine.BlochetSize.SIMPLE, Engine.Orientation.HORIZONTAL, 2);
        salon.addSwitchBlochets(Engine.BlochetSize.DOUBLE, Engine.Orientation.HORIZONTAL, 1);
        rooms.add(salon);
        Engine.Room cuisine = new Engine.Room("Cuisine", 6, 2, 1, false, 0);
        cuisine.install = Engine.InstallMethod.GOULOTTE;
        cuisine.distanceToBoardMeters = 10;
        cuisine.socketHeightMeters = 1.10; // prises plan de travail
        cuisine.addSocketBlochets(Engine.BlochetSize.TRIPLE, Engine.Orientation.HORIZONTAL, 1);
        cuisine.addSocketBlochets(Engine.BlochetSize.DOUBLE, Engine.Orientation.HORIZONTAL, 1);
        cuisine.addSocketBlochets(Engine.BlochetSize.SIMPLE, Engine.Orientation.HORIZONTAL, 1);
        cuisine.appliances.add(new Engine.Appliance(Engine.ApplianceType.LAVE_VAISSELLE, 2400));
        cuisine.appliances.add(new Engine.Appliance(Engine.ApplianceType.FOUR, 3000));
        cuisine.appliances.add(new Engine.Appliance(Engine.ApplianceType.CUISSON, 7000));
        rooms.add(cuisine);
        Engine.Room bain = new Engine.Room("Salle de bain", 2, 2, 1, true, 0);
        bain.distanceToBoardMeters = 12;
        bain.addSocketBlochets(Engine.BlochetSize.DOUBLE, Engine.Orientation.VERTICAL, 1);
        rooms.add(bain);
        Engine.Room buanderie = new Engine.Room("Buanderie", 2, 1, 1, false, 0);
        buanderie.install = Engine.InstallMethod.APPARENT;
        buanderie.distanceToBoardMeters = 14;
        buanderie.appliances.add(new Engine.Appliance(Engine.ApplianceType.LAVE_LINGE, 2500));
        buanderie.appliances.add(new Engine.Appliance(Engine.ApplianceType.SECHE_LINGE, 2800));
        rooms.add(buanderie);
        Engine.Room chambre = new Engine.Room("Chambre", 4, 1, 1, false, 0);
        chambre.wall = Engine.WallType.PLACO;
        chambre.ceiling = Engine.CeilingType.FAUX_PLAFOND;
        chambre.distanceToBoardMeters = 9;
        chambre.addSocketBlochets(Engine.BlochetSize.DOUBLE, Engine.Orientation.HORIZONTAL, 1);
        chambre.addSocketBlochets(Engine.BlochetSize.SIMPLE, Engine.Orientation.HORIZONTAL, 2);
        rooms.add(chambre);
        Engine.Room terrasse = new Engine.Room("Terrasse", 2, 1, 1, true, 0);
        terrasse.install = Engine.InstallMethod.APPARENT;
        terrasse.ceiling = Engine.CeilingType.APPARENT;
        terrasse.distanceToBoardMeters = 15;
        rooms.add(terrasse);
        return rooms;
    }

    // ---------- Petits helpers UI ----------
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }
    private Button button(String s) { Button b = new Button(this); b.setText(s); return b; }
    private CheckBox check(String s, boolean checked) {
        CheckBox c = new CheckBox(this); c.setText(s); c.setChecked(checked); return c;
    }
    private EditText field(String hint, String value, boolean numeric) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setText(value); e.setSingleLine(true);
        if (numeric) e.setInputType(InputType.TYPE_CLASS_NUMBER);
        return e;
    }
    private LinearLayout hRow() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }
    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }
    private EditText decimalField(String hint, String value) {
        EditText e = field(hint, value, false);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return e;
    }
    private View labeled(String label, View field) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(text(label, 12, false));
        l.addView(field);
        return l;
    }
    private static String num(int v) { return v == 0 ? "" : String.valueOf(v); }
    private static String trimNum(double v) {
        return (v == Math.floor(v) ? String.valueOf((int) v) : String.valueOf(v))
            .replace('.', ',');
    }
    private static double parseStored(String s, double fallback) {
        try { return Math.max(0, Double.parseDouble(s.trim().replace(',', '.'))); }
        catch (Exception e) { return fallback; }
    }
    private static int parseInt(EditText e) {
        try { return Math.max(0, Integer.parseInt(e.getText().toString().trim())); }
        catch (Exception ex) { return 0; }
    }
    private static double parseDouble(EditText e) {
        try { return Math.max(0, Double.parseDouble(
            e.getText().toString().trim().replace(',', '.'))); }
        catch (Exception ex) { return 0; }
    }
    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ');
    }
}
