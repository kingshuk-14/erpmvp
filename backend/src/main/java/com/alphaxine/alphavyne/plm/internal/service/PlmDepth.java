package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.plm.internal.vault.FormatAdapter;
import com.alphaxine.alphavyne.plm.internal.vault.FormatAdapters;
import com.alphaxine.alphavyne.plm.internal.vault.MeshFormats;
import com.alphaxine.alphavyne.plm.internal.vault.MoreFormats;
import com.alphaxine.alphavyne.plm.internal.vault.StubGeometryConverter;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/** Hand-wired set of the PLM depth services and their document hooks, for tests and the stand-in harness (Spring wires the same classes as beans). */
public final class PlmDepth {
    public final DocumentControlService documents;
    public final MbomService mbom;
    public final StandardPartService stdParts;
    public final TraceabilityService trace;
    public final AsBuiltService asBuilt;
    private final List<DocHook> hooks = new ArrayList<>();

    private PlmDepth(RecordStores stores, ConfigApi config, Clock clock, PlmService plm) {
        List<FormatAdapter> adapters = List.of(new FormatAdapters.Step(), new FormatAdapters.Iges(), new FormatAdapters.Dxf(), new FormatAdapters.Pdf(), new FormatAdapters.NativeCad(), new MoreFormats.ThreeMf(), new MoreFormats.Ifc(), new MoreFormats.Jt(), new MoreFormats.Parasolid(), new MoreFormats.Sat(), new MeshFormats.Stl(), new MeshFormats.Obj(), new MeshFormats.Gltf(), new MeshFormats.Image());
        documents = new DocumentControlService(stores, config, clock, adapters, new StubGeometryConverter());
        mbom = new MbomService(stores, config, clock);
        stdParts = new StandardPartService(stores);
        hooks.add(new PlmHooks.DocumentHook(documents)); hooks.add(new PlmHooks.MbomHook(mbom)); hooks.add(new PlmHooks.StdPartHook(stdParts));
        trace = new TraceabilityService(stores); asBuilt = new AsBuiltService(stores, config, clock);
        hooks.add(new PlmHooks.RequirementHook(trace)); hooks.add(new PlmHooks.TraceLinkHook(trace)); hooks.add(new PlmHooks.AsBuiltHook(asBuilt));
    }

    public static PlmDepth create(RecordStores stores, ConfigApi config, Clock clock, PlmService plm) { return new PlmDepth(stores, config, clock, plm); }

    public List<DocHook> hooks() { return hooks; }
}
