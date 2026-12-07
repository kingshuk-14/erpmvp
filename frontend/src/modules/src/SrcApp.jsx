import { Navigate, Route, Routes } from 'react-router-dom';
import { RequireAuth } from '../../platform/Auth.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { DocDetail, DocForm, DocList } from '../../docs/DocPages.jsx';
import { Analytics, RiskAndScorecards, Shortlist, Supplier360 } from './SrcPages.jsx';
import { AuctionLive, Comparison, ContractPanels, Evaluation, Onboarding, QueryThread } from './SrcExtras.jsx';

const NAV = [
  ['/src/analytics', 'Spend and compliance', 'src.analytics.read'],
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
