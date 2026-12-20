package com.aboezzat.share;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Registry for separately delivered, signed runtime packages.
 *
 * Runtime payloads are intentionally not downloaded as executable files into app-private storage.
 * A package is considered installed only when Android PackageManager confirms its package.
 */
final class DownloaderPackageRegistry {
    static final String PYTHON = "python";
    static final String JAVASCRIPT = "javascript";
    static final String FFMPEG = "ffmpeg";
    static final String ARIA2 = "aria2";

    static final class PackageSpec {
        final String id;
        final String packageName;
        final String displayName;
        final boolean requiredForBasicExtraction;

        PackageSpec(String id, String packageName, String displayName, boolean required) {
            this.id = id;
            this.packageName = packageName;
            this.displayName = displayName;
            this.requiredForBasicExtraction = required;
        }
    }

    static final class PackageState {
        final PackageSpec spec;
        final boolean installed;
        final long versionCode;

        PackageState(PackageSpec spec, boolean installed, long versionCode) {
            this.spec = spec;
            this.installed = installed;
            this.versionCode = versionCode;
        }
    }

    private static final List<PackageSpec> SPECS;
    static {
        List<PackageSpec> items = new ArrayList<>();
        items.add(new PackageSpec(PYTHON, "com.aboadam.share.runtime.python",
                "Python + yt-dlp", true));
        items.add(new PackageSpec(JAVASCRIPT, "com.aboadam.share.runtime.javascript",
                "JavaScript runtimes", false));
        items.add(new PackageSpec(FFMPEG, "com.aboadam.share.runtime.ffmpeg",
                "FFmpeg", false));
        items.add(new PackageSpec(ARIA2, "com.aboadam.share.runtime.aria2",
                "Aria2", false));
        SPECS = Collections.unmodifiableList(items);
    }

    private DownloaderPackageRegistry() {}

    static List<PackageState> getStates(Context context) {
        List<PackageState> states = new ArrayList<>();
        if (context == null) return states;
        PackageManager manager = context.getPackageManager();
        for (PackageSpec spec : SPECS) {
            boolean installed = false;
            long version = 0L;
            try {
                PackageInfo info = manager.getPackageInfo(spec.packageName, 0);
                installed = true;
                if (android.os.Build.VERSION.SDK_INT >= 28) version = info.getLongVersionCode();
                else version = info.versionCode;
            } catch (PackageManager.NameNotFoundException ignored) {
                // Not installed; package manager UI can offer a compatible signed package later.
            }
            states.add(new PackageState(spec, installed, version));
        }
        return Collections.unmodifiableList(states);
    }

    static boolean hasRequiredPackages(Context context) {
        for (PackageState state : getStates(context)) {
            if (state.spec.requiredForBasicExtraction && !state.installed) return false;
        }
        return true;
    }
}
