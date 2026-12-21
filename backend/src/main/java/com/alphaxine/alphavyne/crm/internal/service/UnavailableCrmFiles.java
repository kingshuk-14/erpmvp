package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmFiles;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.util.List;
import org.springframework.stereotype.Component;

/** Fail-closed default of {@link CrmFiles}: no file storage until the platform attachment API supplies an implementation. */
@Component
public class UnavailableCrmFiles implements CrmFiles {
    @Override public boolean available() { return false; }
    @Override public FileRef put(String kind, String number, String name, String contentType, byte[] content, String by) { throw new PlatformException.Conflict("File storage is not available yet."); }
    @Override public List<FileRef> list(String kind, String number) { return List.of(); }
}
