package com.alphaxine.alphavyne.hcm.api;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Gap wave 2 reference data (configuration, none shipped): per-diem and mileage rate tables (HCM-102). Rates are policy and carry tax rules (A-1613): the company enters its own. */
final class HcmW2Types {
    private HcmW2Types() {}

    static final String R_PERDIEM = "PERDIEM_RATE", R_MILEAGE = "MILEAGE_RATE";

    private static Field text(String n, String l, boolean r) { return new Field(n, l, Type.TEXT, r); }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, R_PERDIEM, "Per-diem rates (HCM-102): a daily amount for a kind of location and, optionally, a grade, valid for a period. None shipped; the company enters its own policy", List.of(text("name", "Name", true),
                        text("locationClass", "Kind of location, as used on travel requests (for example METRO, OTHER_CITY, ABROAD)", true), text("grade", "Grade this rate is for (blank = every grade)", false),
                        new Field("currency", "Currency", Type.CURRENCY, true), new Field("ratePerDayMinor", "Amount per day in minor units", Type.NUMBER, true), new Field("effectiveFrom", "Valid from", Type.DATE, true), new Field("effectiveTo", "Valid to (blank = open)", Type.DATE, false)), "perdiemrate"),
                new RefKind(MODULE, R_MILEAGE, "Mileage rates (HCM-102): an amount per kilometre for a vehicle type, valid for a period. None shipped; the company enters its own policy", List.of(text("name", "Name", true),
                        text("vehicleType", "Vehicle type (for example CAR, TWO_WHEELER)", true), new Field("currency", "Currency", Type.CURRENCY, true), new Field("ratePerKmMinor", "Amount per kilometre in minor units", Type.NUMBER, true),
                        new Field("effectiveFrom", "Valid from", Type.DATE, true), new Field("effectiveTo", "Valid to (blank = open)", Type.DATE, false)), "mileagerate"));
    }
}
