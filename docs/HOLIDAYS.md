# Holiday list (A-742)

**The owner must supply the list.** No holiday is built in and none is seeded. An attempt to obtain the official West Bengal Government holiday list from an official source could not be completed in the build environment (the pages found by search could not be fetched), so no date was typed in from memory. Dates must never be invented; copy them from the notification the company follows.

## What exists
- Record type `HOLIDAY` (module HCM, reference data in the Admin Console): fields `name` and `date`. A holiday is company-wide (one list for the Kolkata office). Monday to Friday minus the active holidays is the working week for leave and timesheets.
- The legacy setting `hcm.leave.holidays` is still read for compatibility; prefer records.
- Template: `docs/templates/holiday_import_template.csv` (header only, no rows).

## File format (for the owner's list)
UTF-8 CSV, one holiday per line, header `name,date`.
- `name`: the holiday as notified, for example `<holiday name>`.
- `date`: ISO `YYYY-MM-DD`.
- No duplicate dates; one year per file is easiest to review.

Entry today is through Admin Console reference data (one record per line, copied from the CSV). There is no bulk importer for HOLIDAY in this wave; a handler modelled on `hcm/internal/migration/EmployeeImporter` is a small follow-up if the owner wants bulk load.

## Other leave defaults added in wave 9
`hcm.leave.pro_rata_default` (true) and `hcm.leave.carry_over_expiry_month_default` (3, 0 = never lapse). They apply only where the leave type's own field is empty.
