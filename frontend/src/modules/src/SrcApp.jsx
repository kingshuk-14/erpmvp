import { Navigate, Route, Routes } from 'react-router-dom';
import { RequireAuth } from '../../platform/Auth.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { a1Page } from '../a1/A1Reports.jsx';
import { w2ActionPage } from '../w2/actions.jsx';
import { w4ActionPage } from '../w4/actions.jsx';
import { Analytics, RiskAndScorecards, Shortlist, Supplier360 } from './SrcPages.jsx';
import { AuctionLive, Comparison, ContractPanels, Evaluation, Onboarding, QueryThread } from './SrcExtras.jsx';

const SrcDashboard = a1Page('src-dashboard'), SrcSpend = a1Page('src-spend'), SrcRegReq = a1Page('src-registration-requirements'), SrcSvcCatalogue = a1Page('src-service-catalogue');
const SrcInviteEmail = w4ActionPage('src-invite-email');
const SrcOptimiseExact = a1Page('src-optimise-exact'), SrcBidHistory = a1Page('src-bid-history');
const SrcBidSecurityDue = a1Page('src-bid-security-due'), SrcGuided = w2ActionPage('src-guided');
const SrcTechView = a1Page('src-technical-view'), SrcOptimise = a1Page('src-optimise'), SrcSurveyScores = a1Page('src-survey-scores'), SrcConsumption = a1Page('src-consumption'), SrcCostObjects = a1Page('src-cost-objects');

const NAV = [
  ['/src/dashboard', 'Sourcing dashboard', 'src.b2dashboard.read'],
  ['/src/analytics', 'Spend and compliance', 'src.analytics.read'],
  ['/src/spend', 'Spend incl. non-PO invoices', 'src.b2spend.read'],
  ['/src/cost-objects', 'Spend by cost object', 'src.costobjectspend.read'],
  ['/src/consumption', 'Rate-card consumption', 'src.contractconsumption.read'],
  ['/src/technical-view', 'Bids without prices', 'src.rfq.technical_view'],
  ['/src/optimise', 'Award optimiser', 'src.award.optimise'],
  ['/src/survey-scores', 'Supplier survey scores', 'src.surveyscores.read'],
  ['/src/guided', 'Guided request for a service', 'src.guided.request'],
  ['/src/bid_security', 'Bid security (EMD, guarantees)', 'src.bid_security.read'],
  ['/src/bid-security-due', 'Bid securities expiring', 'src.bidsecurity.report'],
  ['/src/optimise-exact', 'Exact award optimiser', 'src.award.optimise_exact'],
  ['/src/invite-email', 'Invite a supplier by e-mail', 'src.rfq.invite_email'],
  ['/src/bid-history', 'Bid history of a supplier', 'src.bid.evaluate'],
  ['/src/supplier_change', 'Supplier change requests', 'src.supplier_change.read'],
  ['/src/supsurvey', 'Supplier surveys', 'src.supsurvey.read'],
  ['/src/src_task', 'Sourcing tasks', 'src.src_task.read'],
  ['/src/risk', 'Risk and scorecards', 'src.analytics.read'],
  ['/src/supplier360', 'Supplier 360', 'src.supplier360.read'],
  ['/src/shortlist', 'Shortlist and benchmark', 'src.shortlist.read'],
  ['/src/rfq', 'Sourcing events (RFI, RFP, RFQ)', 'src.rfq.read'],
  ['/src/qnaire', 'Questionnaires', 'src.qnaire.read'],
  ['/src/rfxresp', 'Questionnaire responses', 'src.rfxresp.read'],
  ['/src/bid', 'Bids', 'src.bid.read'],
  ['/src/auction', 'Auctions', 'src.auction.read'],
  ['/src/contract', 'Contracts', 'src.contract.read'],
  ['/src/obligation', 'Obligations', 'src.obligation.read'],
  ['/src/supplier_reg', 'Supplier registrations', 'src.supplier_reg.read'],
  ['/src/supdoc', 'Supplier documents', 'src.supdoc.read'],
  ['/src/supprofile', 'Supplier profiles', 'src.supprofile.read'],
  ['/src/portalacct', 'Portal accounts', 'src.portalacct.read'],
  ['/src/poack', 'Order acknowledgements', 'src.poack.read'],
  ['/src/asn', 'Shipping notices', 'src.asn.read'],
  ['/src/portalinv', 'Supplier invoices', 'src.portalinv.read'],
  ['/src/supquery', 'Supplier queries', 'src.supquery.read'],
  ['/src/srcalert', 'Alerts', 'src.srcalert.read'],
  ['/src/scorecard', 'Scorecards', 'src.scorecard.read'],
  ['/src/saving', 'Savings', 'src.saving.read'],
  ['/src/rfxqa', 'Event questions and answers', 'src.rfxqa.read'],
  ['/src/splitaward', 'Split awards', 'src.splitaward.read'],
  ['/src/bideval', 'Evaluator scoring', 'src.bideval.read'],
  ['/src/attest', 'Attestations (NDA, COI)', 'src.attest.read'],
  ['/src/supcar', 'Supplier corrective actions', 'src.supcar.read'],
  ['/src/registration-requirements', 'Registration requirements', 'src.b2regreq.read'],
  ['/src/service-catalogue', 'Services catalogue', 'src.module.access'],
  ['/src/playbook', 'Category playbooks', 'src.playbook.read'],
];
const R = '/src';
const today = () => new Date().toISOString().slice(0, 10);

const extras = (doc, type) => {
  switch (type.kind) {
    case 'RFQ': return <><Comparison doc={doc} /><Evaluation doc={doc} /></>;
    case 'SUPPLIER_REG': return <Onboarding doc={doc} />;
    case 'AUCTION': return <AuctionLive doc={doc} />;
    case 'CONTRACT': return <ContractPanels doc={doc} />;
    case 'SUPQUERY': return <QueryThread doc={doc} />;
    default: return null;
  }
};

export default function SrcApp() {
  return (
    <RequireAuth permission="src.module.access">
      <Routes>
        <Route element={<ModuleShell title="Sourcing (SRC)" tag="RFx, questionnaires, auctions, contracts, supplier onboarding, risk and analytics" nav={NAV} />}>
          <Route index element={<Navigate to="rfq" replace />} />
          <Route path="analytics" element={<Analytics />} />
          <Route path="guided" element={<SrcGuided />} />
          <Route path="bid-security-due" element={<SrcBidSecurityDue />} />
          <Route path="optimise-exact" element={<SrcOptimiseExact />} />
          <Route path="invite-email" element={<SrcInviteEmail />} />
          <Route path="bid-history" element={<SrcBidHistory />} />
          <Route path="dashboard" element={<SrcDashboard />} />
          <Route path="spend" element={<SrcSpend />} />
          <Route path="cost-objects" element={<SrcCostObjects />} />
          <Route path="consumption" element={<SrcConsumption />} />
          <Route path="technical-view" element={<SrcTechView />} />
          <Route path="optimise" element={<SrcOptimise />} />
          <Route path="survey-scores" element={<SrcSurveyScores />} />
          <Route path="registration-requirements" element={<SrcRegReq />} />
          <Route path="service-catalogue" element={<SrcSvcCatalogue />} />
          <Route path="risk" element={<RiskAndScorecards />} />
          <Route path="supplier360" element={<Supplier360 />} />
          <Route path="shortlist" element={<Shortlist />} />
          <Route path=":kind" element={<DocList module="src" route={R} />} />
          <Route path=":kind/new" element={<DocForm module="src" route={R} defaults={() => ({ companyCode: '1000', currency: 'INR', docDate: today() })} />} />
          <Route path=":kind/:number" element={<DocDetail module="src" route={R} extras={extras} />} />
          <Route path=":kind/:number/edit" element={<DocForm module="src" route={R} />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
