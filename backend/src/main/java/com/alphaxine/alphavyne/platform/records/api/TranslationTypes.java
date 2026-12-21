package com.alphaxine.alphavyne.platform.records.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import java.util.List;
import org.springframework.stereotype.Component;

/** Translation tables as reference data (PLATFORM-083/084): screen texts by key and language, and master-data names by kind, code and language. Entered or imported by the customer; none ship. */
@Component
public class TranslationTypes implements DocTypeProvider {
    public static final String MODULE = "iam", UI_TEXT = "UI_TEXT", MASTER_TEXT = "MASTER_TEXT";

    @Override public List<DocType> docTypes() { return List.of(); }

    @Override public List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, UI_TEXT, "Screen texts in other languages (PLATFORM-083): the key a screen asks for, the language and the text. A screen without a translation shows its own English text",
                        List.of(new Field("key", "Text key (for example nav:/hcm/employee)", Type.TEXT, true), new Field("language", "Language (en, hi, bn, or with region such as hi-IN)", Type.TEXT, true), new Field("text", "Text", Type.TEXT, true)), "uitext"),
                new RefKind(MODULE, MASTER_TEXT, "Master-data names in other languages (PLATFORM-084): the kind and code of the record, the language and the translated name. Without a translation the record's own name is shown",
                        List.of(new Field("kind", "Kind (for example MATERIAL, or hcm.LEAVE_TYPE)", Type.TEXT, true), new Field("recordCode", "Code of the record", Type.TEXT, true), new Field("language", "Language", Type.TEXT, true), new Field("text", "Translated name", Type.TEXT, true)), "mastertext"));
    }
}
