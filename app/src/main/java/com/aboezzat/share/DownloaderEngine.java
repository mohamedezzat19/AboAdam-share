package com.aboezzat.share;

import java.util.List;

/** Contract shared by extraction backends. Implementations must not claim formats until validated. */
interface DownloaderEngine {
    String id();
    String displayName();
    boolean isAvailable();
    void extract(String url, Callback callback);

    interface Callback {
        void onProgress(String stage);
        void onSuccess(ExtractionResult result);
        void onFailure(String code, String message, Throwable cause);
    }
}
