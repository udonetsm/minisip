package ru.minisip.app.settings;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;

import ru.minisip.log.LogFile;

final class LogSaverImpl implements LogSaver {

    private final Fragment host;
    /** Storage permission launcher for log persistence on Android <= 9. */
    private final ActivityResultLauncher<String> permission;
    /** Pending log save waiting for storage permission on Android <= 9. */
    private Runnable pending;

    LogSaverImpl(Fragment host) {
        this.host = host;
        permission = host.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> {
                    Runnable r = pending;
                    pending = null;
                    if (granted && r != null) r.run();
                });
    }

    @Override
    public void save(String prefix, String text) {
        if (text.trim().isEmpty()) {
            Toast.makeText(host.requireContext(), "Log is empty", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT <= 28
                && host.requireContext().checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pending = () -> save(prefix, text);
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            return;
        }
        String result = LogFile.save(host.requireContext(), prefix, text);
        Toast.makeText(host.requireContext(),
                result.startsWith("error:") ? result : "Saved: " + result,
                Toast.LENGTH_LONG).show();
    }
}
