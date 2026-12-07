# Role and permission matrix

Generated from the live catalogue: 1103 permissions, 20 roles. ADMIN holds every permission automatically.

## Roles

| Role | Name | Permissions | Purpose |
|---|---|---|---|
| ADMIN | Administrator | 1103 | Holds every permission (maintained automatically) |
| APPROVER | Approver | 114 | Decides approval requests at level 1 (orders, invoices, awards, contracts, payment runs); approves requisitions and supplier registrations |
| AUDITOR | Auditor | 349 | Read-only access across modules including the audit trail |
| CONFIG_MANAGER | Configuration manager | 100 | Maintains organisation, master data, number ranges and configuration |
| CONTROLLER | Controller | 129 | Cost-centre actuals, allocation cycles and runs, standard cost estimates and variance analysis; reads production and the product master |
| CUSTOMER_PORTAL | Customer portal (external) | 4 | External customer login: sees only its own orders, delivery tracking, invoices, account status and service tickets through the customer portal; holds no internal permission |
| EMPLOYEE | Employee (self-service) | 44 | Own profile, leave and timesheets, goals, check-ins, feedback, self-assessment, learning, surveys and own statements; sees only own records |
| FINANCE_USER | Finance user | 109 | Posts and reports in Finance; read access to master data |
| FINANCE_VIEWER | Finance viewer | 36 | Read-only Finance and reports |
| HR_USER | HR administrator | 212 | Employees, leave requests and timesheets, organisation chart and leave balances (no payroll) |
| MAINTENANCE_USER | Maintenance planner | 66 | Equipment, maintenance plans, notifications and orders including spare-part issue and labour; cost report; reads stock and the product master |
| MANAGER | Manager (self-service) | 65 | Everything an employee has, plus deciding leave and timesheets of the team, goals, assessments, compensation worksheets for the team, requisitions, interviews and scorecards; sees own and team records only |
| PROCUREMENT_USER | Procurement user | 232 | Sourcing, purchasing and invoice verification; cannot approve or release (see Approver) |
| PRODUCTION_USER | Production planner | 83 | MRP, planned and production orders, issue, confirmation, receipt, completion and settlement; reads the product master, stock and quality lots |
| PRODUCT_ENGINEER | Product engineer | 91 | Bills of material, routings and engineering changes (release and implement); where-used and impact analysis |
| PROJECT_MANAGER | Project manager | 53 | Projects, WBS budgets and cost bookings; cannot release an over-budget booking (that is a separate permission) |
| QUALITY_USER | Quality inspector | 64 | Inspection plans, lots, results, usage decision and non-conformance reports |
| SALES_USER | Sales user | 132 | CRM (leads, opportunities, tickets, campaigns), quotations, orders, deliveries, billing, returns and pricing; cannot release a credit block (see Approver) or maintain credit profiles |
| SUPPLIER_PORTAL | Supplier portal (external) | 8 | External supplier login: sees only its own events, auctions, orders, invoices and scorecard through the supplier portal; holds no internal permission |
| WAREHOUSE_USER | Warehouse user | 61 | Goods receipts, bins, putaway and picking, stock, material movements |

## Permissions held by each role other than ADMIN

### APPROVER

- **ai**: copilot.use
- **documents**: flow.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **mm**: catalog.read, contractconsumption.read, extrisk.read, forecast.read, gr.read, gr.reverse, impship.read, iv.cancel, iv.read, landedcost.read, match.read, matchar.read, matclass.read, matclassify.read, matdoc.read, matplant.read, module.access, move.read, po.read, pr.approve, pr.read, pricecond.read, punchout.read, punchoutsetup.read, resv.read, schedule.read, sto.read, stock.read, subcon.read, supplierrisk.read, tradecheck.read, tradedoc.read, valuationclass.read, vendoreval.read, vendorpurch.read
- **sd**: atp.read, billing.read, condition.read, contract.read, costing.read, credit.read, credit_memo.read, creditprofile.read, custacct.read, delivery.read, exportrestriction.read, module.access, openorders.read, order.credit_release, order.read, pricing.read, projbill.read, quotation.read, return.read, subscription.read
- **src**: analytics.read, asn.read, aucbid.read, auction.read, bid.read, category.read, clause.read, comparison.read, contract.read, contract.sign, countryrisk.read, ctemplate.read, module.access, obligation.read, onboarding.read, playbook.read, poack.read, portalacct.read, portalinv.read, qnaire.read, rfq.read, rfxresp.read, risksnap.read, saving.read, scorecard.read, shortlist.read, srcalert.read, supdoc.read, supdoc.verify, supdoctype.read, supplier360.read, supplier_reg.approve, supplier_reg.read, supprofile.qualify, supprofile.read, supquery.read
- **wm**: barcodemap.read, bin.read, binstock.read, kit.read, module.access, replen.read, scansession.read, slotting.read, storagetype.read, task.read, visibility.read, wave.read, xdock.read
- **workflow**: approval.level1, inbox.read, request.read

### AUDITOR

- **admin**: console.access
- **ai**: settings.read, usage.read
- **audit**: event.read
- **co**: abcrun.read, activity.read, actuals.read, alloccycle.read, allocrun.read, ccassignment.read, coactual.read, cohier.read, coplan.read, costestimate.read, costrun.read, dashboard.read, driver.read, forecast.read, intorder.read, module.access, ordersettlement.read, profitability.read, variance.read
- **config**: item.read, reference.read
- **crm**: account_link.read, activity.read, campaign.read, campaignresponse.read, churn.read, contact.read, customer360.read, forecast.read, lead.read, module.access, opportunity.read, pipelinestage.read, quota.read, sla.read, slapolicy.read, ticket.read, ticketmsg.read, touch.read
- **documents**: flow.read
- **events**: outbox.read
- **ewm**: module.access
- **fi**: account.read, accrualtemplate.read, asset.read, assetclass.read, assetregister.read, audit.read, bankstmt.read, closerun.read, closetask.read, company.read, custreceipt.read, deprun.read, determination.read, dunningblock.read, dunningitemblock.read, dunninglevel.read, dunningprocedure.read, dunningrun.read, icelim.read, icpartner.read, integrity.read, invoiceblock.read, journal.read, open_item.read, parkjv.read, payrun.read, period.read, reconciliation.read, report.read, reportpack.read, treasury.read, treasuryaccount.read, vendorblock.read, vendstmt.read, year_end.read
- **hcm**: analytics.read, application.read, candidate.read, careersite.read, cassess.read, ccycle.read, checkin.read, compbudget.read, competency.read, compliancerule.read, countryfield.read, course.read, cplan.read, demand.read, diversity.read, empdoc.read, employee.read, enrolment.read, eqevent.read, equity.read, feedback.read, globalassign.read, goal.read, hrrule.read, idp.read, inbox.read, interview.read, jobhistory.read, labour.read, learning.read, leavebalance.read, leaverequest.read, leavetype.read, module.access, ninebox.read, nurture.read, offer.read, onboarding.read, onboardingtask.read, orgchart.read, outbound.read, paygrade.read, paygroup.read, payruleset.read, payrun.read, planning.read, position.read, punch.read, rcycle.read, requisition.read, review.read, reviewtemplate.read, rolecompetency.read, roster.read, salary.read, scope.all, scorecard.read, self.read, session.read, shift.read, statement.read, succession.read, survey.read, surveyresp.read, talentpool.read, task.read, timesheet.read, workforce.read
- **iam**: permission.read, policy.read, role.read, sod.read, user.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **migration**: import.read
- **mm**: catalog.read, contractconsumption.read, extrisk.read, forecast.read, gr.read, impship.read, iv.read, landedcost.read, match.read, matchar.read, matclass.read, matclassify.read, matdoc.read, matplant.read, module.access, move.read, po.read, pr.read, pricecond.read, punchout.read, punchoutsetup.read, resv.read, schedule.read, sto.read, stock.read, subcon.read, supplierrisk.read, tradecheck.read, tradedoc.read, valuationclass.read, vendoreval.read, vendorpurch.read
- **numbering**: range.read
- **org**: unit.read
- **plm**: asbuilt.read, baseline.read, bom.read, bomxtract.read, change.read, changereq.read, document.read, effectivity.read, gendesign.read, impact.read, mbomxform.read, module.access, requirement.read, routing.read, stdpart.read, tracelink.read, varfamily.read, whereused.read, workcentre.read
- **pm**: calibration.read, compliance.read, costs.read, equipment.read, equiptemplate.read, funcloc.read, inspectionrequirement.read, maintorder.read, maintplan.read, maintstrategy.read, module.access, notification.read, predictive.read, reliability.read, schedule.read, sensoragg.read, sensorprofile.read, sensorreading.read, spares.read, statinspection.read
- **pp**: alert.read, capacity.read, downtime.read, module.access, mps.read, mrpparam.read, mrprun.read, planorder.read, ppresource.read, prodorder.read, shopholiday.read, summary.read, wcresource.read, workinstr.read
- **ps**: billplan.read, budget.read, calendar.read, changeorder.read, evm.read, gatereview.read, module.access, portfolio.read, project.read, pscost.read, psnetwork.read, psprogress.read, pstemplate.read, resource.read, stagegate.read
- **qm**: auditexport.read, auditprofile.read, calibration.read, calrec.read, capa.read, cert.read, insplot.read, inspplan.read, module.access, ncr.read, qualitystandard.read, spc.read, spcparam.read, spcsample.read, summary.read, supplier.read, visioncheckpoint.read, visionresult.read, warranty.read
- **sd**: atp.read, billing.read, condition.read, contract.read, costing.read, credit.read, credit_memo.read, creditprofile.read, custacct.read, delivery.read, exportrestriction.read, module.access, openorders.read, order.read, pricing.read, projbill.read, quotation.read, return.read, subscription.read
- **src**: analytics.read, asn.read, aucbid.read, auction.read, bid.read, category.read, clause.read, comparison.read, contract.read, countryrisk.read, ctemplate.read, module.access, obligation.read, onboarding.read, playbook.read, poack.read, portalacct.read, portalinv.read, qnaire.read, rfq.read, rfxresp.read, risksnap.read, saving.read, scorecard.read, shortlist.read, srcalert.read, supdoc.read, supdoctype.read, supplier360.read, supplier_reg.read, supprofile.read, supquery.read
- **tm**: module.access
- **wm**: barcodemap.read, bin.read, binstock.read, kit.read, module.access, replen.read, scansession.read, slotting.read, storagetype.read, task.read, visibility.read, wave.read, xdock.read
- **workflow**: chain.read, inbox.read, request.read

### CONFIG_MANAGER

- **admin**: console.access
- **audit**: event.read
- **co**: ccassignment.read, ccassignment.update
- **config**: item.activate, item.draft, item.export, item.import, item.read, reference.read, reference.update
- **crm**: pipelinestage.read, pipelinestage.update, quota.read, quota.update, slapolicy.read, slapolicy.update
- **fi**: account.assign, assetclass.read, assetclass.update, company.create, company.import, company.read, company.update, determination.read, determination.simulate, determination.update, dunninglevel.read, dunninglevel.update, dunningprocedure.read, dunningprocedure.update, vendorblock.read, vendorblock.update
- **hcm**: competency.read, competency.update, compliancerule.read, compliancerule.update, course.read, course.update, hrrule.read, hrrule.update, leavetype.read, leavetype.update, onboardingtask.read, onboardingtask.update, paygrade.read, paygrade.update, reviewtemplate.read, reviewtemplate.update, rolecompetency.read, rolecompetency.update, shift.read, shift.update, talentpool.read, talentpool.update
- **masterdata**: business_partner.create, business_partner.read, business_partner.update, currency.create, currency.read, exchange_rate.create, exchange_rate.read, import.run, material.create, material.read, material.update, uom.create, uom.read
- **mm**: matplant.create, matplant.read, matplant.update, valuationclass.read, valuationclass.update
- **numbering**: range.create, range.read, range.update
- **org**: unit.create, unit.import, unit.read, unit.update
- **plm**: workcentre.read, workcentre.update
- **pp**: mrpparam.read, mrpparam.update
- **qm**: auditprofile.read, auditprofile.update
- **sd**: creditprofile.read, creditprofile.update
- **src**: category.read, category.update, clause.read, clause.update, countryrisk.read, countryrisk.update, ctemplate.read, ctemplate.update, supdoctype.read, supdoctype.update
- **wm**: storagetype.read, storagetype.update

### CONTROLLER

- **ai**: copilot.use
- **co**: abcrun.create, abcrun.execute, abcrun.read, abcrun.update, activity.read, activity.update, actuals.read, alloccycle.activate, alloccycle.create, alloccycle.read, alloccycle.update, allocrun.create, allocrun.execute, allocrun.read, allocrun.update, ccassignment.read, ccassignment.update, coactual.create, coactual.post, coactual.read, coactual.update, cohier.activate, cohier.create, cohier.read, cohier.update, coplan.approve, coplan.create, coplan.read, coplan.update, costestimate.calculate, costestimate.create, costestimate.read, costestimate.release, costestimate.update, costrun.create, costrun.execute, costrun.read, costrun.update, dashboard.read, driver.read, driver.update, forecast.read, intorder.create, intorder.read, intorder.release, intorder.settle, intorder.update, module.access, ordersettlement.create, ordersettlement.read, ordersettlement.update, profitability.read, variance.read
- **documents**: flow.read
- **fi**: account.read, accrualtemplate.read, asset.read, assetclass.read, assetregister.read, audit.read, bankstmt.read, closerun.read, closetask.read, company.read, custreceipt.read, deprun.read, determination.read, dunningblock.read, dunningitemblock.read, dunninglevel.read, dunningprocedure.read, dunningrun.read, icelim.read, icpartner.read, integrity.read, invoiceblock.read, journal.read, open_item.read, parkjv.read, payrun.read, period.read, reconciliation.read, report.read, reportpack.read, treasury.read, treasuryaccount.read, vendorblock.read, vendstmt.read, year_end.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **plm**: asbuilt.read, baseline.read, bom.read, bomxtract.read, change.read, changereq.read, document.read, effectivity.read, gendesign.read, impact.read, mbomxform.read, module.access, requirement.read, routing.read, stdpart.read, tracelink.read, varfamily.read, whereused.read, workcentre.read
- **pp**: alert.read, capacity.read, downtime.read, module.access, mps.read, mrpparam.read, mrprun.read, planorder.read, ppresource.read, prodorder.read, shopholiday.read, summary.read, wcresource.read, workinstr.read
- **workflow**: inbox.read

### CUSTOMER_PORTAL

- **sd**: portal.access, portal.account, portal.orders, portal.tickets

### EMPLOYEE

- **ai**: copilot.use
- **hcm**: cassess.create, cassess.read, checkin.create, checkin.read, cplan.read, empdoc.read, employee.read, enrolment.create, enrolment.read, equity.read, feedback.create, feedback.read, goal.create, goal.read, idp.create, idp.read, inbox.read, jobhistory.read, leavebalance.read, leaverequest.create, leaverequest.read, leaverequest.submit, module.access, onboarding.read, orgchart.read, position.read, rcycle.read, review.create, review.read, review.self, salary.read, self.read, session.read, statement.read, succession.read, survey.read, survey.respond, task.complete, task.read, timesheet.create, timesheet.read, timesheet.submit
- **workflow**: inbox.read

### FINANCE_USER

- **ai**: copilot.use
- **documents**: flow.read
- **fi**: account.create, account.import, account.read, accrualtemplate.read, accrualtemplate.update, asset.capitalise, asset.create, asset.depreciate, asset.dispose, asset.read, asset.revalue, asset.update, assetclass.read, assetclass.update, assetregister.read, audit.read, bankstmt.create, bankstmt.import, bankstmt.match, bankstmt.read, bankstmt.reconcile, bankstmt.update, closerun.create, closerun.override, closerun.read, closerun.run, closerun.update, closetask.read, closetask.update, company.import, company.read, custreceipt.apply, custreceipt.create, custreceipt.post, custreceipt.read, custreceipt.update, deprun.create, deprun.read, deprun.update, determination.read, determination.simulate, document.access, dunningblock.read, dunningblock.update, dunningitemblock.read, dunningitemblock.update, dunninglevel.read, dunninglevel.update, dunningprocedure.read, dunningprocedure.update, dunningrun.create, dunningrun.issue, dunningrun.propose, dunningrun.read, dunningrun.update, fiscal_year.create, icelim.cancel, icelim.create, icelim.read, icelim.release, icelim.run, icelim.update, icpartner.read, icpartner.update, integrity.read, invoiceblock.read, invoiceblock.update, journal.post, journal.read, journal.reverse, open_item.clear, open_item.import, open_item.read, opening_balance.import, parkjv.create, parkjv.post, parkjv.read, parkjv.update, payrun.create, payrun.post, payrun.propose, payrun.read, payrun.update, period.read, period.update, reconciliation.read, report.read, reportpack.read, reportpack.update, revaluation.run, treasury.read, treasuryaccount.read, treasuryaccount.update, vendorblock.read, vendorblock.update, vendstmt.close, vendstmt.compare, vendstmt.create, vendstmt.read, vendstmt.update, year_end.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **workflow**: inbox.read

### FINANCE_VIEWER

- **ai**: copilot.use
- **fi**: account.read, accrualtemplate.read, asset.read, assetclass.read, assetregister.read, audit.read, bankstmt.read, closerun.read, closetask.read, company.read, custreceipt.read, deprun.read, determination.read, dunningblock.read, dunningitemblock.read, dunninglevel.read, dunningprocedure.read, dunningrun.read, icelim.read, icpartner.read, integrity.read, invoiceblock.read, journal.read, open_item.read, parkjv.read, payrun.read, period.read, reconciliation.read, report.read, reportpack.read, treasury.read, treasuryaccount.read, vendorblock.read, vendstmt.read, year_end.read

### HR_USER

- **ai**: copilot.use
- **documents**: flow.read
- **hcm**: analytics.read, application.create, application.decide, application.hire, application.read, application.update, candidate.create, candidate.read, candidate.update, careersite.create, careersite.publish, careersite.read, careersite.update, cassess.create, cassess.read, cassess.update, ccycle.apply, ccycle.create, ccycle.manage, ccycle.read, ccycle.update, checkin.create, checkin.read, checkin.update, compbudget.read, competency.read, competency.update, compliancerule.read, compliancerule.update, countryfield.read, countryfield.update, course.read, course.update, cplan.approve, cplan.create, cplan.read, cplan.submit, cplan.update, demand.create, demand.manage, demand.read, demand.update, diversity.read, empdoc.archive, empdoc.create, empdoc.read, empdoc.update, employee.changejob, employee.create, employee.import, employee.read, employee.terminate, employee.update, enrolment.complete, enrolment.create, enrolment.read, enrolment.update, eqevent.create, eqevent.read, eqevent.update, equity.create, equity.manage, equity.read, equity.update, feedback.create, feedback.read, feedback.update, globalassign.create, globalassign.manage, globalassign.read, globalassign.update, goal.activate, goal.create, goal.read, goal.update, hrrule.read, hrrule.update, idp.activate, idp.create, idp.read, idp.update, inbox.read, interview.create, interview.read, interview.update, jobhistory.create, jobhistory.read, jobhistory.update, labour.read, learning.assign, learning.read, leavebalance.read, leaverequest.create, leaverequest.decide, leaverequest.read, leaverequest.submit, leaverequest.update, leavetype.read, leavetype.update, module.access, ninebox.read, nurture.approve, nurture.create, nurture.read, nurture.send, nurture.update, offer.approve, offer.create, offer.read, offer.send, offer.submit, offer.update, onboarding.create, onboarding.manage, onboarding.read, onboarding.update, onboardingtask.read, onboardingtask.update, orgchart.read, outbound.create, outbound.read, outbound.retry, outbound.update, paygrade.read, paygrade.update, paygroup.read, paygroup.update, payruleset.read, payruleset.update, payrun.approve, payrun.calculate, payrun.create, payrun.post, payrun.read, payrun.update, planning.read, position.close, position.create, position.read, position.update, punch.clock, punch.correct, punch.create, punch.read, punch.update, rcycle.create, rcycle.manage, rcycle.read, rcycle.update, requisition.approve, requisition.create, requisition.post, requisition.read, requisition.submit, requisition.update, review.calibrate, review.create, review.manager, review.read, review.self, review.update, reviewtemplate.read, reviewtemplate.update, rolecompetency.read, rolecompetency.update, roster.create, roster.publish, roster.read, roster.update, salary.create, salary.read, salary.update, scope.all, scorecard.create, scorecard.read, scorecard.submit, scorecard.update, self.read, session.create, session.read, session.update, shift.read, shift.update, statement.read, succession.create, succession.read, succession.update, survey.create, survey.manage, survey.read, survey.respond, survey.results, survey.update, surveyresp.create, surveyresp.read, surveyresp.update, talentpool.read, talentpool.update, task.complete, task.create, task.read, task.update, timesheet.create, timesheet.decide, timesheet.read, timesheet.submit, timesheet.update, workforce.manage, workforce.read
- **workflow**: inbox.read

### MAINTENANCE_USER

- **ai**: copilot.use
- **documents**: flow.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **mm**: module.access, stock.read
- **pm**: calibration.read, compliance.read, costs.read, equipment.create, equipment.from_template, equipment.meter, equipment.read, equipment.update, equiptemplate.read, equiptemplate.update, flow.create, funcloc.create, funcloc.read, funcloc.update, inspectionrequirement.read, inspectionrequirement.update, maintorder.cancel, maintorder.complete, maintorder.confirm, maintorder.create, maintorder.issue, maintorder.read, maintorder.release, maintorder.settle, maintorder.update, maintplan.create, maintplan.read, maintplan.update, maintstrategy.activate, maintstrategy.create, maintstrategy.read, maintstrategy.update, module.access, notification.create, notification.read, notification.update, notification.work, predictive.read, reliability.read, schedule.read, sensor.ingest, sensor.rollup, sensoragg.create, sensoragg.read, sensoragg.update, sensorprofile.create, sensorprofile.read, sensorprofile.update, sensorreading.create, sensorreading.read, sensorreading.update, spares.read, spares.reorder, statinspection.create, statinspection.read, statinspection.update
- **workflow**: inbox.read

### MANAGER

- **ai**: copilot.use
- **hcm**: application.read, candidate.read, cassess.create, cassess.read, ccycle.read, checkin.create, checkin.read, compbudget.read, cplan.create, cplan.read, cplan.submit, empdoc.read, employee.read, enrolment.create, enrolment.read, enrolment.update, equity.read, feedback.create, feedback.read, goal.activate, goal.create, goal.read, idp.activate, idp.create, idp.read, inbox.read, interview.create, interview.read, jobhistory.read, leavebalance.read, leaverequest.create, leaverequest.decide, leaverequest.read, leaverequest.submit, module.access, onboarding.read, orgchart.read, position.read, rcycle.read, requisition.create, requisition.read, requisition.submit, review.create, review.manager, review.read, review.self, salary.read, scorecard.create, scorecard.read, scorecard.submit, self.read, session.read, statement.read, succession.read, survey.read, survey.respond, task.complete, task.read, task.update, timesheet.create, timesheet.decide, timesheet.read, timesheet.submit
- **workflow**: inbox.read

### PROCUREMENT_USER

- **ai**: copilot.use
- **documents**: flow.read
- **fi**: open_item.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **mm**: award.handoff, catalog.activate, catalog.create, catalog.read, catalog.update, contractconsumption.read, extrisk.read, extrisk.update, forecast.read, gr.create, gr.read, gr.update, impship.clear, impship.create, impship.document, impship.read, impship.update, iv.create, iv.post, iv.read, iv.release, iv.update, landedcost.create, landedcost.post, landedcost.read, landedcost.update, match.read, matchar.read, matchar.update, matclass.read, matclass.update, matclassify.create, matclassify.read, matclassify.update, matdoc.read, material_plant.import, module.access, move.create, move.read, move.update, po.cancel, po.convert, po.create, po.read, po.release, po.update, pr.cancel, pr.create, pr.read, pr.update, pricecond.create, pricecond.read, pricecond.supersede, pricecond.update, punchout.create, punchout.read, punchout.return, punchout.update, punchoutsetup.read, punchoutsetup.update, resv.cancel, resv.create, resv.read, resv.update, schedule.cancel, schedule.create, schedule.read, schedule.release, schedule.update, sto.create, sto.read, sto.receive, sto.ship, sto.update, stock.read, stock_opening.import, subcon.close, subcon.create, subcon.issue, subcon.read, subcon.receive, subcon.release, subcon.update, supplierrisk.read, tradecheck.read, tradecheck.update, tradedoc.read, tradedoc.update, valuationclass.read, valuationclass.update, vendoreval.read, vendoreval.source, vendorpurch.create, vendorpurch.read, vendorpurch.update
- **src**: analytics.read, asn.create, asn.read, asn.review, asn.update, aucbid.create, aucbid.read, aucbid.update, auction.award, auction.create, auction.invite, auction.live, auction.manage, auction.read, auction.update, bid.create, bid.evaluate, bid.read, bid.submit, bid.update, bid.withdraw, category.read, category.update, clause.read, clause.update, comparison.read, compliance.scan, contract.activate, contract.cancel, contract.create, contract.draft, contract.negotiate, contract.read, contract.renew, contract.schedule, contract.sweep, contract.update, countryrisk.read, countryrisk.update, ctemplate.read, ctemplate.update, module.access, obligation.create, obligation.manage, obligation.read, obligation.update, onboarding.read, playbook.create, playbook.publish, playbook.read, playbook.update, poack.create, poack.read, poack.review, poack.update, portalacct.create, portalacct.manage, portalacct.read, portalacct.update, portalinv.create, portalinv.read, portalinv.review, portalinv.update, qnaire.activate, qnaire.create, qnaire.read, qnaire.update, rfq.award, rfq.cancel, rfq.close, rfq.create, rfq.invite, rfq.publish, rfq.read, rfq.update, rfxresp.create, rfxresp.evaluate, rfxresp.read, rfxresp.scores, rfxresp.submit, rfxresp.update, risk.run, risksnap.create, risksnap.read, risksnap.update, saving.confirm, saving.create, saving.read, saving.update, scorecard.create, scorecard.read, scorecard.run, scorecard.update, shortlist.read, srcalert.acknowledge, srcalert.create, srcalert.read, srcalert.update, supdoc.create, supdoc.read, supdoc.update, supdoctype.read, supdoctype.update, supplier360.read, supplier_reg.create, supplier_reg.read, supplier_reg.review, supplier_reg.update, supprofile.create, supprofile.read, supprofile.update, supquery.create, supquery.read, supquery.reply, supquery.update
- **wm**: barcodemap.read, bin.read, binstock.read, kit.read, module.access, replen.read, scansession.read, slotting.read, storagetype.read, task.read, visibility.read, wave.read, xdock.read
- **workflow**: inbox.read

### PRODUCTION_USER

- **ai**: copilot.use
- **documents**: flow.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **mm**: module.access, po.read, pr.create, pr.read, stock.read
- **plm**: asbuilt.read, baseline.read, bom.read, bomxtract.read, change.read, changereq.read, document.read, effectivity.read, gendesign.read, impact.read, mbomxform.read, module.access, requirement.read, routing.read, stdpart.read, tracelink.read, varfamily.read, whereused.read, workcentre.read
- **pp**: alert.create, alert.read, alert.scan, alert.update, capacity.read, downtime.create, downtime.read, downtime.update, module.access, mps.create, mps.read, mps.release, mps.update, mrp.run, mrpparam.read, mrpparam.update, mrprun.create, mrprun.read, mrprun.update, planorder.convert, planorder.create, planorder.read, planorder.update, ppresource.read, ppresource.update, prodorder.cancel, prodorder.complete, prodorder.confirm, prodorder.create, prodorder.defect, prodorder.engineer, prodorder.issue, prodorder.read, prodorder.receive, prodorder.release, prodorder.settle, prodorder.step, prodorder.update, schedule.run, shopholiday.read, shopholiday.update, summary.read, wcresource.read, wcresource.update, workinstr.create, workinstr.read, workinstr.update
- **qm**: insplot.read, module.access
- **sd**: module.access, order.read
- **workflow**: inbox.read

### PRODUCT_ENGINEER

- **ai**: copilot.use
- **documents**: flow.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **mm**: module.access
- **plm**: asbuilt.capture, asbuilt.create, asbuilt.read, asbuilt.seal, asbuilt.update, baseline.compare, baseline.create, baseline.read, baseline.thaw, baseline.update, bom.create, bom.read, bom.release, bom.update, bomxtract.confirm, bomxtract.create, bomxtract.discard, bomxtract.extract, bomxtract.read, bomxtract.update, change.approve, change.create, change.implement, change.read, change.submit, change.update, changereq.convert, changereq.create, changereq.decide, changereq.read, changereq.submit, changereq.update, document.create, document.markup, document.read, document.release, document.revise, document.update, effectivity.read, flow.create, gendesign.close, gendesign.create, gendesign.decide, gendesign.generate, gendesign.read, gendesign.update, impact.read, mbomxform.create, mbomxform.prepare, mbomxform.publish, mbomxform.read, mbomxform.review, mbomxform.update, module.access, requirement.approve, requirement.create, requirement.read, requirement.update, routing.create, routing.read, routing.release, routing.update, stdpart.approve, stdpart.create, stdpart.deprecate, stdpart.read, stdpart.update, tracelink.create, tracelink.read, tracelink.remove, tracelink.update, varfamily.activate, varfamily.configure, varfamily.create, varfamily.read, varfamily.update, whereused.read, workcentre.read, workcentre.update
- **pp**: module.access, planorder.read, prodorder.read
- **workflow**: inbox.read

### PROJECT_MANAGER

- **ai**: copilot.use
- **documents**: flow.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **ps**: billplan.activate, billplan.create, billplan.invoice, billplan.read, billplan.update, budget.read, calendar.read, calendar.update, changeorder.approve, changeorder.create, changeorder.read, changeorder.update, evm.read, gatereview.create, gatereview.decide, gatereview.read, gatereview.update, module.access, network.analyse, network.exchange, network.level, portfolio.read, project.close, project.create, project.read, project.release, project.update, pscost.create, pscost.post, pscost.read, pscost.update, psnetwork.create, psnetwork.read, psnetwork.update, psprogress.create, psprogress.read, psprogress.update, pstemplate.create, pstemplate.read, pstemplate.update, resource.read, resource.update, stagegate.read, stagegate.update, template.instantiate
- **workflow**: inbox.read

### QUALITY_USER

- **ai**: copilot.use
- **documents**: flow.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **mm**: gr.read, module.access, po.read
- **pp**: module.access, prodorder.read
- **qm**: auditexport.read, auditprofile.read, auditprofile.update, calibration.read, calrec.create, calrec.read, calrec.update, capa.read, cert.create, cert.read, cert.revoke, cert.update, cert.verify, flow.create, insplot.create, insplot.decide, insplot.read, insplot.record, insplot.update, inspplan.activate, inspplan.create, inspplan.read, inspplan.update, module.access, ncr.close, ncr.create, ncr.read, ncr.update, ncr.work, qualitystandard.read, qualitystandard.update, spc.read, spcparam.create, spcparam.read, spcparam.update, spcsample.create, spcsample.read, spcsample.update, summary.read, supplier.read, visioncheckpoint.read, visioncheckpoint.update, visionresult.create, visionresult.read, visionresult.review, visionresult.update, warranty.analyse, warranty.create, warranty.decide, warranty.read, warranty.update
- **workflow**: inbox.read

### SALES_USER

- **ai**: copilot.use
- **crm**: account_link.create, account_link.end, account_link.read, account_link.update, activity.complete, activity.create, activity.read, activity.update, campaign.create, campaign.read, campaign.run, campaign.update, campaignresponse.read, churn.read, contact.create, contact.read, contact.update, customer360.read, flow.create, forecast.read, lead.convert, lead.create, lead.qualify, lead.read, lead.update, module.access, opportunity.close, opportunity.create, opportunity.handoff, opportunity.read, opportunity.stage, opportunity.update, pipelinestage.read, pipelinestage.update, quota.read, quota.update, sla.read, slapolicy.read, slapolicy.update, ticket.close, ticket.create, ticket.read, ticket.update, ticket.work, ticketmsg.create, ticketmsg.read, ticketmsg.update, touch.create, touch.read, touch.update
- **documents**: flow.read
- **fi**: open_item.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **mm**: module.access, stock.read
- **sd**: atp.read, billing.cancel, billing.create, billing.post, billing.read, billing.update, condition.activate, condition.create, condition.read, condition.update, contract.activate, contract.cancel, contract.close, contract.create, contract.read, contract.update, costing.read, credit.read, credit_memo.cancel, credit_memo.create, credit_memo.post, credit_memo.read, credit_memo.update, creditprofile.read, creditprofile.update, custacct.create, custacct.manage, custacct.read, custacct.update, delivery.cancel, delivery.create, delivery.pick, delivery.post_gi, delivery.read, delivery.ship_info, delivery.update, exportrestriction.read, exportrestriction.update, flow.create, module.access, openorders.read, order.cancel, order.confirm, order.create, order.export_release, order.read, order.update, pricing.read, projbill.create, projbill.read, projbill.update, quotation.accept, quotation.cancel, quotation.create, quotation.read, quotation.send, quotation.update, return.cancel, return.create, return.read, return.receive, return.update, subscription.activate, subscription.bill, subscription.cancel, subscription.create, subscription.end, subscription.read, subscription.suspend, subscription.update
- **wm**: module.access
- **workflow**: inbox.read

### SUPPLIER_PORTAL

- **src**: portal.access, portal.auction, portal.invoice, portal.orders, portal.query, portal.register, portal.rfx, portal.scorecard

### WAREHOUSE_USER

- **ai**: copilot.use
- **documents**: flow.read
- **masterdata**: business_partner.read, currency.read, exchange_rate.read, material.read, uom.read
- **mm**: gr.create, gr.post, gr.read, gr.reverse, gr.update, matdoc.read, matplant.read, module.access, move.create, move.post, move.read, move.update, po.convert, po.read, stock.read
- **wm**: barcodemap.read, barcodemap.update, bin.block, bin.create, bin.read, bin.update, binstock.read, kit.read, module.access, pick.plan, replen.read, rfid.ingest, scan.submit, scansession.cancel, scansession.close, scansession.create, scansession.read, scansession.update, slotting.read, storagetype.read, storagetype.update, task.cancel, task.confirm, task.create, task.read, task.update, visibility.read, wave.cancel, wave.complete, wave.create, wave.read, wave.release, wave.update, xdock.allocate, xdock.cancel, xdock.create, xdock.dispatch, xdock.read, xdock.update
