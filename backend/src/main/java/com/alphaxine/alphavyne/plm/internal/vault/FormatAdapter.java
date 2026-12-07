package com.alphaxine.alphavyne.plm.internal.vault;

import java.util.Map;

/**
 * Exchange-format ingestion adapter of the document and model vault (PLM-001). An adapter recognises one neutral or native format, checks that the bytes really are that
 * format and extracts metadata. It never needs the originating CAD system or a licence. Adapters for further formats are added as beans.
 */
public interface FormatAdapter {
    /** Short format code stored on the revision, for example STEP. */
    String format();

    /** True if the file name (extension) belongs to this format. */
    boolean accepts(String fileName);

    /** Validates the content and extracts metadata; throws {@code PlatformException.Invalid} if it is not this format. */
    Map<String, Object> metadata(String fileName, byte[] content);
}
