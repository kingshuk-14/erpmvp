-- Gap wave 3 (FI-110, FI-111, FI-113, FI-117): posting events for assets under construction, scrapping, impairment, netted revaluation and leases (Ind AS 116).
-- ADDITIVE: new posting events only, no table or constraint change, no data, NO account mapping (a new event refuses to post until the finance owner maps its keys in account determination).
-- Every event is used only behind a switch that ships off (fi.asset.auc.enabled, fi.asset.retirement.enabled, fi.asset.impairment.enabled, fi.lease.enabled).
INSERT INTO fi.posting_event (code, description) VALUES
 ('ASSET_AUC_CAPEX',            'Capital cost booked to an asset under construction (AuC vs asset acquisition clearing)'),
 ('ASSET_AUC_SETTLEMENT',       'Settlement of AuC line items to a fixed asset (asset cost vs AuC)'),
 ('ASSET_SCRAP',                'Retire a fixed asset by scrapping or without revenue (cost and accumulated depreciation removed; scrap proceeds, scrap loss)'),
 ('ASSET_IMPAIRMENT',           'Impairment of a fixed asset (impairment loss vs accumulated depreciation and impairment)'),
 ('ASSET_IMPAIRMENT_REVERSAL',  'Reversal of an impairment loss (accumulated depreciation and impairment vs impairment reversal)'),
 ('ASSET_REVALUATION_NET',      'Revaluation that nets increases against earlier losses and decreases against the reserve (Ind AS 16)'),
 ('LEASE_COMMENCEMENT',         'Lease commencement: right-of-use asset vs lease liability (Ind AS 116)'),
 ('LEASE_PAYMENT',              'Lease payment: lease liability and interest vs settlement account'),
 ('LEASE_REMEASUREMENT',        'Lease liability remeasurement with the matching change of the right-of-use asset');
INSERT INTO fi.posting_event_line (event_code, line_no, side, account_key, component, subledger, optional) VALUES
 ('ASSET_AUC_CAPEX',1,'D','AUC_COST','AMOUNT',NULL,false), ('ASSET_AUC_CAPEX',2,'C','ASSET_CLEARING','AMOUNT',NULL,false),
 ('ASSET_AUC_SETTLEMENT',1,'D','ASSET_COST','AMOUNT',NULL,false), ('ASSET_AUC_SETTLEMENT',2,'C','AUC_COST','AMOUNT',NULL,false),
 ('ASSET_SCRAP',1,'D','ACCUMULATED_DEPRECIATION','ACCUM',NULL,true), ('ASSET_SCRAP',2,'D','SCRAP_PROCEEDS','PROCEEDS',NULL,true),
 ('ASSET_SCRAP',3,'D','SCRAP_LOSS','LOSS',NULL,true), ('ASSET_SCRAP',4,'C','ASSET_COST','COST',NULL,false),
 ('ASSET_SCRAP',5,'C','DISPOSAL_GAIN','GAIN',NULL,true),
 ('ASSET_IMPAIRMENT',1,'D','IMPAIRMENT_LOSS','AMOUNT',NULL,false), ('ASSET_IMPAIRMENT',2,'C','ACCUMULATED_DEPRECIATION','AMOUNT',NULL,false),
 ('ASSET_IMPAIRMENT_REVERSAL',1,'D','ACCUMULATED_DEPRECIATION','AMOUNT',NULL,false), ('ASSET_IMPAIRMENT_REVERSAL',2,'C','IMPAIRMENT_REVERSAL','AMOUNT',NULL,false),
 ('ASSET_REVALUATION_NET',1,'D','ASSET_COST','INCREASE',NULL,true), ('ASSET_REVALUATION_NET',2,'C','REVALUATION_RESERVE','INCREASE_RESERVE',NULL,true),
 ('ASSET_REVALUATION_NET',3,'C','REVALUATION_LOSS','INCREASE_PL',NULL,true), ('ASSET_REVALUATION_NET',4,'D','REVALUATION_RESERVE','DECREASE_RESERVE',NULL,true),
 ('ASSET_REVALUATION_NET',5,'D','REVALUATION_LOSS','DECREASE_PL',NULL,true), ('ASSET_REVALUATION_NET',6,'C','ASSET_COST','DECREASE',NULL,true),
 ('LEASE_COMMENCEMENT',1,'D','ROU_ASSET','ROU',NULL,false), ('LEASE_COMMENCEMENT',2,'C','LEASE_LIABILITY','LIABILITY',NULL,false),
 ('LEASE_COMMENCEMENT',3,'C','LEASE_SETTLEMENT','PAID',NULL,true), ('LEASE_COMMENCEMENT',4,'D','LEASE_SETTLEMENT','INCENTIVE',NULL,true),
 ('LEASE_PAYMENT',1,'D','LEASE_LIABILITY','PRINCIPAL',NULL,true), ('LEASE_PAYMENT',2,'D','LEASE_INTEREST','INTEREST',NULL,true), ('LEASE_PAYMENT',3,'C','LEASE_SETTLEMENT','PAYMENT',NULL,false),
 ('LEASE_REMEASUREMENT',1,'D','ROU_ASSET','INCREASE',NULL,true), ('LEASE_REMEASUREMENT',2,'C','LEASE_LIABILITY','INCREASE',NULL,true),
 ('LEASE_REMEASUREMENT',3,'D','LEASE_LIABILITY','DECREASE',NULL,true), ('LEASE_REMEASUREMENT',4,'C','ROU_ASSET','DECREASE_ROU',NULL,true),
 ('LEASE_REMEASUREMENT',5,'C','LEASE_REMEASUREMENT_GAIN','DECREASE_PL',NULL,true);
