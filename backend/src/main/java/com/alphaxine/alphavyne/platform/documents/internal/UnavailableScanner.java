package com.alphaxine.alphavyne.platform.documents.internal;

import com.alphaxine.alphavyne.platform.documents.api.UploadScanner;
import org.springframework.stereotype.Component;

/** Stands in until a real malware scanner is installed: with documents.upload.scan_required on, every upload is refused (fail closed). It never reports a file clean. */
@Component
public class UnavailableScanner implements UploadScanner {
    @Override public String scan(String filename, String contentType, byte[] data) { return "no malware scanner is installed"; }
}
