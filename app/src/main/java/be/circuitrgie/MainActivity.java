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
    private TextView resultView;
    private CheckBox mixedBox, all30Box;
    private final List<RoomViews> roomViews = new ArrayList<>();
    private String lastReport = "";

    private static final class ApplianceViews {
        Spinner type; EditText power; LinearLayout row;
    }
    private static final class RoomViews {
        LinearLayout card;
        EditText name, sockets, lights, switches, cable;
        CheckBox wet;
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
        root.addView(text("Saisie par pièce : socles de prise (un double = 1 point), points "
            + "lumineux, interrupteurs, appareils dédiés (type + puissance W), longueur "
            + "câble totale estimée dans la pièce (m).", 14, false));

        mixedBox = check("Circuits mixtes prises+éclairage (max 8 points, 3G2,5, 16 A prudent)", true);
        root.addView(mixedBox);
        all30Box = check("30 mA aussi sur prises/éclairage (neuf / grosse modification — recommandé)", false);
        root.addView(all30Box);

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

        resultView = text("", 14, false);
        resultView.setTextIsSelectable(true);
        root.addView(resultView);
        setContentView(scroll);

        List<Engine.Room> restored = restore();
        loadRooms(restored.isEmpty() ? exampleRooms() : restored);
        calculate(false);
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
        rv.sockets = field("Socles", num(room.sockets), true);
        rv.lights = field("Points lum.", num(room.lightPoints), true);
        rv.switches = field("Interrupteurs", num(room.switches), true);
        rv.cable = field("Câble m", room.cableMeters > 0 ? trimNum(room.cableMeters) : "", true);
        rv.cable.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        nums.addView(labeled("Socles", rv.sockets), weight());
        nums.addView(labeled("Éclairage", rv.lights), weight());
        nums.addView(labeled("Interr.", rv.switches), weight());
        nums.addView(labeled("Câble (m)", rv.cable), weight());
        card.addView(nums);

        rv.wet = check("Pièce humide / extérieur (30 mA)", room.wet);
        card.addView(rv.wet);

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
            for (ApplianceViews av : rv.appliances) {
                Engine.ApplianceType t = Engine.ApplianceType.values()[av.type.getSelectedItemPosition()];
                r.appliances.add(new Engine.Appliance(t, parseInt(av.power)));
            }
            rooms.add(r);
        }
        return rooms;
    }

    private Engine.Options options() {
        Engine.Options o = new Engine.Options();
        o.mixedCircuits = mixedBox.isChecked();
        o.rcd30Everywhere = all30Box.isChecked();
        return o;
    }

    private void calculate(boolean toast) {
        List<Engine.Room> rooms = collect();
        Engine.Options opt = options();
        Engine.Result res = Engine.compute(rooms, opt);
        lastReport = Engine.report(rooms, opt, res);
        resultView.setText(lastReport);
        save();
        if (toast) Toast.makeText(this, res.circuits.size() + " circuit(s), "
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
            sb.append('\n');
        }
        getSharedPreferences("circuit-rgie", MODE_PRIVATE).edit()
            .putString("rooms", sb.toString())
            .putBoolean("mixed", mixedBox.isChecked())
            .putBoolean("all30", all30Box.isChecked())
            .apply();
    }

    private List<Engine.Room> restore() {
        SharedPreferences p = getSharedPreferences("circuit-rgie", MODE_PRIVATE);
        mixedBox.setChecked(p.getBoolean("mixed", true));
        all30Box.setChecked(p.getBoolean("all30", false));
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
                rooms.add(r);
            } catch (Exception ignored) { }
        }
        return rooms;
    }

    private List<Engine.Room> exampleRooms() {
        List<Engine.Room> rooms = new ArrayList<>();
        rooms.add(new Engine.Room("Salon", 6, 2, 2, false, 45));
        Engine.Room cuisine = new Engine.Room("Cuisine", 6, 2, 1, false, 50);
        cuisine.appliances.add(new Engine.Appliance(Engine.ApplianceType.LAVE_VAISSELLE, 2400));
        cuisine.appliances.add(new Engine.Appliance(Engine.ApplianceType.FOUR, 3000));
        cuisine.appliances.add(new Engine.Appliance(Engine.ApplianceType.CUISSON, 7000));
        rooms.add(cuisine);
        rooms.add(new Engine.Room("Salle de bain", 2, 2, 1, true, 25));
        Engine.Room buanderie = new Engine.Room("Buanderie", 2, 1, 1, false, 30);
        buanderie.appliances.add(new Engine.Appliance(Engine.ApplianceType.LAVE_LINGE, 2500));
        buanderie.appliances.add(new Engine.Appliance(Engine.ApplianceType.SECHE_LINGE, 2800));
        rooms.add(buanderie);
        rooms.add(new Engine.Room("Chambre", 4, 1, 1, false, 35));
        rooms.add(new Engine.Room("Terrasse", 2, 1, 1, true, 20));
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
    private View labeled(String label, EditText field) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(text(label, 12, false));
        l.addView(field);
        return l;
    }
    private static String num(int v) { return v == 0 ? "" : String.valueOf(v); }
    private static String trimNum(double v) {
        return v == Math.floor(v) ? String.valueOf((int) v) : String.valueOf(v);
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
