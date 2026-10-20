package com.oninxl.prismsonal.util;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 通过 MediaStore 异步导出到公共 Documents/Prismsonal。 */
public final class LogExportUtil {
    public interface Callback {
        void onComplete(Uri uri, Exception error);
    }

    private LogExportUtil() {
    }

    public static void export(Context context, Callback callback) {
        Context applicationContext = context.getApplicationContext();
        LogTaskExecutor.IO.execute(() -> {
            Uri result = null;
            Exception failure = null;
            try {
                result = writeSnapshot(applicationContext, RuntimeLogStore.readForDisplay(applicationContext));
            } catch (Exception exception) {
                failure = exception;
            }
            Uri finalResult = result;
            Exception finalFailure = failure;
            LogTaskExecutor.MAIN.post(() -> callback.onComplete(finalResult, finalFailure));
        });
    }

    private static Uri writeSnapshot(Context context, String content) throws IOException {
        String timestamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                .format(new Date());
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, "prismsonal-" + timestamp + ".txt");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOCUMENTS + "/Prismsonal");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        ContentResolver resolver = context.getContentResolver();
        Uri uri = resolver.insert(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        if (uri == null) {
            throw new IOException("无法创建日志导出文件");
        }
        try (OutputStream stream = resolver.openOutputStream(uri, "w")) {
            if (stream == null) {
                throw new IOException("无法打开日志导出文件");
            }
            stream.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException exception) {
            resolver.delete(uri, null, null);
            throw exception;
        }

        ContentValues completed = new ContentValues();
        completed.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(uri, completed, null, null);
        return uri;
    }
}
