package be.circuitrgie;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileNotFoundException;

/** Expose uniquement le PDF généré dans cache/shared/ (partage Android). */
public class ShareProvider extends ContentProvider {
    public boolean onCreate() { return true; }
    public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    public String getType(Uri u) { return "application/pdf"; }
    public Uri insert(Uri u, ContentValues v) { return null; }
    public int delete(Uri u, String s, String[] a) { return 0; }
    public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        File f = new File(new File(getContext().getCacheDir(), "shared"), "circuit-rgie.pdf");
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }
}
