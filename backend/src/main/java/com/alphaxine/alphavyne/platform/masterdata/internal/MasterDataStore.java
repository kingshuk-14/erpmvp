package com.alphaxine.alphavyne.platform.masterdata.internal;

import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.BusinessPartner;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Currency;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.ExchangeRate;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Material;
import com.alphaxine.alphavyne.platform.masterdata.internal.MasterDataModel.Uom;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface MasterDataStore {
    List<Currency> currencies();
    Optional<Currency> currency(String code);
    void insertCurrency(Currency c);

    List<Uom> uoms();
    Optional<Uom> uom(String code);
    void insertUom(Uom u);

    /** query matches name (contains, case-insensitive) or number (prefix); role may be null. */
    List<BusinessPartner> searchPartners(String query, String role, int limit);
    Optional<BusinessPartner> partner(String number);
    void insertPartner(BusinessPartner p);
    /** Optimistic: false if the stored version differs from p.version(). Increments the version on success. */
    boolean updatePartner(BusinessPartner p);

    List<Material> materials(String query, int limit);
    Optional<Material> material(String number);
    void insertMaterial(Material m);
    boolean updateMaterial(Material m);

    /** Newest first; any filter may be null. */
    List<ExchangeRate> rates(String from, String to, String rateType, int limit);
    /** The row with the latest valid_from on or before {@code on}. */
    Optional<ExchangeRate> rateOn(String from, String to, String rateType, LocalDate on);
    /** False if a rate with the same key already exists. */
    boolean insertRate(ExchangeRate r);
}
