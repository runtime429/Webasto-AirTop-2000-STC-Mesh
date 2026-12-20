package de.vito.fernwaerme;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

// Only the checked APK can be opened, using an OS-issued read grant.
public final class ApkProvider extends ContentProvider {
    static final Uri URI=Uri.parse("content://de.vito.fernwaerme.update/AirTop-Mesh.apk");
    static final String TYPE="application/vnd.android.package-archive";
    static File file(Context c){return new File(c.getCacheDir(),"AirTop-Mesh.apk");}
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){return URI.equals(uri)?TYPE:null;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        if(!URI.equals(uri)||!"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(getContext()),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri,String[] fields,String filter,String[] args,String sort){
        if(!URI.equals(uri))throw new IllegalArgumentException();
        if(fields==null)fields=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor c=new MatrixCursor(fields);
        MatrixCursor.RowBuilder row=c.newRow();
        for(String field:fields){
            if(OpenableColumns.SIZE.equals(field))row.add(file(getContext()).length());
            else if(OpenableColumns.DISPLAY_NAME.equals(field))row.add(URI.getLastPathSegment());
            else row.add(null);
        }
        return c;
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String f,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String f,String[] a){throw new UnsupportedOperationException();}
}
