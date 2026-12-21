package com.alphaxine.alphavyne.src.api;

import java.util.List;

/**
 * File storage for Src documents. The platform's attachment API (platform branch) implements this interface at integration; until then the default implementation reports {@code available() == false} and every upload is refused
 * (fail closed). Content is passed as bytes; the implementation decides where it is kept and scans it.
 */
public interface SrcFiles {
    record FileRef(String id, String name, String contentType, long size, String uploadedBy, String uploadedAt) {}

    boolean available();

    FileRef put(String kind, String number, String name, String contentType, byte[] content, String by);

    List<FileRef> list(String kind, String number);
}
