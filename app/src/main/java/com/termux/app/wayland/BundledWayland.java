package com.termux.app.wayland;

import android.content.Context;

import com.termux.shared.file.FileUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class BundledWayland {
    private static final String ASSETS = "wayland/";

    private BundledWayland() {}

    static File executable(Context context) {
        return new File(context.getApplicationInfo().nativeLibraryDir, "libtermux-wayland-server.so");
    }

    /** XKB reads its data from disk. Publish a complete tree only after successful extraction. */
    static synchronized File prepareKeymaps(Context context) throws IOException {
        String version;
        try (BufferedReader input = new BufferedReader(new InputStreamReader(
            context.getAssets().open(ASSETS + "xkb-version.txt"), StandardCharsets.US_ASCII))) {
            version = input.readLine();
        }
        if (version == null || !version.matches("[0-9a-f]{64}")) {
            throw new IOException("Invalid bundled XKB data version");
        }

        File parent = context.getDir("wayland", Context.MODE_PRIVATE);
        File keymaps = new File(parent, version);
        if (new File(keymaps, "rules/evdev").isFile()) return keymaps;

        File staging = new File(parent, version + ".tmp");
        FileUtils.deleteDirectoryFile("staged XKB data", staging.getAbsolutePath(), true);
        if (!staging.mkdir()) throw new IOException("Could not stage XKB data");

        String base = staging.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(context.getAssets().open(ASSETS + "xkb.zip"))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                File target = new File(staging, entry.getName());
                if (!target.getCanonicalPath().startsWith(base)) throw new IOException("Invalid XKB archive path");
                File directory = entry.isDirectory() ? target : target.getParentFile();
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Could not create XKB directory");
                if (!entry.isDirectory()) {
                    try (FileOutputStream output = new FileOutputStream(target)) {
                        int count;
                        while ((count = zip.read(buffer)) != -1) output.write(buffer, 0, count);
                    }
                }
            }

            if (!new File(staging, "rules/evdev").isFile() || !staging.renameTo(keymaps)) {
                throw new IOException("Could not install bundled XKB rules");
            }
        } finally {
            if (staging.exists()) FileUtils.deleteDirectoryFile("staged XKB data", staging.getAbsolutePath(), true);
        }
        return keymaps;
    }
}
