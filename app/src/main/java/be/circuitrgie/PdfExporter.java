package be.circuitrgie;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Export PDF A4 via android.graphics.pdf.PdfDocument (aucun serveur).
 * Le rapport exporté est celui de l'écran : pièces avec pose (cloison,
 * plafond, saignée/apparent/goulotte/tube, distance tableau, hauteurs),
 * mètres de câble automatiques et type de câble choisi par circuit et au
 * total, liste matériel avec blochets par type/orientation et plaques de
 * finition (nombre et orientation).
 */
public final class PdfExporter {
    private PdfExporter() {}

    /** Terminologie : « prise(s) » partout, jamais « socle(s) ». */
    static String normalizeTerms(String report) {
        if (report == null) return "";
        return report.replace("Socles", "Prises").replace("socles", "prises")
                     .replace("Socle", "Prise").replace("socle", "prise");
    }

    public static File export(Context ctx, String report) throws IOException {
        report = normalizeTerms(report);
        PdfDocument doc = new PdfDocument();
        int pageW = 595, pageH = 842, margin = 42; // A4 en points
        Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
        title.setTextSize(15f); title.setFakeBoldText(true);
        Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        body.setTextSize(10.5f);
        float lineH = 14.5f;
        List<String> lines = wrap(report, body, pageW - 2 * margin);
        int perPage = (int) ((pageH - 2 * margin - 30) / lineH);
        int pages = Math.max(1, (lines.size() + perPage - 1) / perPage);
        for (int p = 0; p < pages; p++) {
            PdfDocument.Page page = doc.startPage(
                new PdfDocument.PageInfo.Builder(pageW, pageH, p + 1).create());
            float y = margin + 16;
            if (p == 0) {
                page.getCanvas().drawText("Circuit RGIE — estimation simplifiée", margin, y, title);
                y += 12;
            }
            for (int i = p * perPage; i < Math.min(lines.size(), (p + 1) * perPage); i++) {
                y += lineH;
                page.getCanvas().drawText(lines.get(i), margin, y, body);
            }
            page.getCanvas().drawText("Page " + (p + 1) + "/" + pages
                + " — vérifier le RGIE en vigueur / organisme agréé",
                margin, pageH - margin / 2f, body);
            doc.finishPage(page);
        }
        File dir = new File(ctx.getCacheDir(), "shared");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, "circuit-rgie.pdf");
        try (FileOutputStream fos = new FileOutputStream(out)) {
            doc.writeTo(fos);
        } finally {
            doc.close();
        }
        return out;
    }

    static List<String> wrap(String text, Paint paint, float maxWidth) {
        List<String> out = new ArrayList<>();
        for (String raw : text.split("\n", -1)) {
            if (raw.isEmpty()) { out.add(""); continue; }
            StringBuilder cur = new StringBuilder();
            for (String word : raw.split(" ")) {
                String trial = cur.length() == 0 ? word : cur + " " + word;
                if (paint.measureText(trial) > maxWidth && cur.length() > 0) {
                    out.add(cur.toString());
                    cur = new StringBuilder("   ").append(word);
                } else {
                    cur = new StringBuilder(trial);
                }
            }
            out.add(cur.toString());
        }
        return out;
    }
}
