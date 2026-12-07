package com.alphaxine.alphavyne.platform.common.records;

/** Gives each module its own {@link RecordStore} bound to its schema. */
public interface RecordStores {
    RecordStore of(String schema);
}
