package com.alphaxine.alphavyne.platform.documents.api;

/** Malware scan hook for uploads. No scanner ships; with documents.upload.scan_required on and no scanner present every upload is refused (fail closed). */
public interface UploadScanner {
    /** @return null when the content is clean, otherwise a short reason. */
    String scan(String filename, String contentType, byte[] data);
}
