import { useEffect, useState } from 'react';
import { Link, Navigate, Route, Routes, useParams } from 'react-router-dom';
import { Async, Badge, Card, Empty, PageHeader } from '../../components/ui.jsx';
import { useQuery } from '../../api.js';
import { RequireAuth } from '../../platform/Auth.jsx';
import { Feedback, useAction } from '../../admin/common.jsx';
import ModuleShell from '../../docs/ModuleShell.jsx';
import { portal } from '../../docs/docApi.js';
import { showValue } from '../../docs/fields.js';

const NAV = [
  ['/supplier-portal/events', 'Invitations', 'src.portal.rfx'],
  ['/supplier-portal/auctions', 'Auctions', 'src.portal.auction'],
  ['/supplier-portal/orders', 'Orders', 'src.portal.orders'],
  ['/supplier-portal/scorecard', 'My scorecard', 'src.portal.scorecard'],
  ['/supplier-portal/queries', 'Queries and disputes', 'src.portal.query'],
  ['/supplier-portal/registration', 'My registration', 'src.portal.register'],
  ['/supplier-portal/changes', 'Change my details', 'src.portal.supplier_change'],
];
const R = '/supplier-portal';
// Prices are entered in major units (rupees) and sent in minor units: the portal only knows the order currency's two decimals.
const toMinor = (t) => Math.round(Number(String(t).replace(',', '.')) * 100);
const money = (v) => showValue({ type: 'MONEY' }, v);
const today = () => new Date().toISOString().slice(0, 10);

function Table({ label, cols, rows, empty }) {
  if (!rows || rows.length === 0) return <Empty>{empty ?? 'Nothing here.'}</Empty>;
  return (
    <table className="tbl compact" aria-label={label}>
      <thead><tr>{cols.map(([, h, r]) => <th key={h} className={r ? 'r' : ''}>{h}</th>)}</tr></thead>
      <tbody>{rows.map((row, i) => <tr key={row.key ?? row.number ?? row.po ?? i}>{cols.map(([k, h, r, fmt]) => <td key={h} className={r ? 'r num' : ''}>{fmt ? fmt(row[k], row) : String(row[k] ?? '')}</td>)}</tr>)}</tbody>
    </table>
  );
}

function Home() {
  const q = useQuery(() => portal.me(), []);
  return (
    <>
      <PageHeader title="Supplier portal" subtitle="Your invitations, auctions, orders, invoices and scorecard. You see only your own company's documents." />
      <Async q={q}>{(me) => (
        <Card><p role="status">Signed in as <strong>{me.displayName}</strong>{me.vendor ? <> for supplier <span className="mono">{me.vendor}</span></> : <> as an applicant (registration <span className="mono">{me.registration}</span>)</>}.</p>
          {!me.vendor && <p className="small">Orders, invitations and invoices open when your registration has been approved. Meanwhile you can see what is still needed under <Link to={`${R}/registration`}>My registration</Link>.</p>}</Card>
      )}</Async>
    </>
  );
}

function Events() {
  const q = useQuery(() => portal.events(), []);
  return (
    <>
      <PageHeader title="Invitations" subtitle="Requests for information, proposals and quotations you were invited to." />
      <Card><Async q={q}>{(rows) => (
        <Table label="Invitations" empty="No invitations." rows={rows.map((r) => ({ ...r, key: r.number }))}
          cols={[['number', 'Event', false, (v) => <Link className="mono" to={`${R}/events/${v}`}>{v}</Link>], ['rfxType', 'Type'], ['title', 'Title'], ['deadline', 'Deadline'], ['status', 'Status'], ['myBid', 'My bid'], ['myResponse', 'My answers']]} />
      )}</Async></Card>
    </>
  );
}

function EventDetail() {
  const { number } = useParams();
  const q = useQuery(() => portal.event(number), [number]);
  const [run, st] = useAction();
  const [bid, setBid] = useState(null);
  const [ans, setAns] = useState({});
  return (
    <Async q={q}>{(ev) => {
      const open = ev.status === 'PUBLISHED';
      const lines = ev.lines ?? [];
      const b = bid ?? { validUntil: ev.bid?.data?.validUntil ?? '', leadTimeDays: ev.bid?.data?.leadTimeDays ?? '', paymentTerms: ev.bid?.data?.paymentTerms ?? '', prices: Object.fromEntries((ev.bid?.data?.lines ?? []).map((l) => [l.rfqLine, String(l.unitPrice / 100)])) };
      const a = (n) => ans[n] ?? (ev.response?.data?.lines ?? []).find((l) => l.qNo === n)?.answer ?? '';
      const needsBid = ev.rfxType !== 'RFI';
      const bidBody = (submit) => ({ header: { validUntil: b.validUntil, leadTimeDays: Number(b.leadTimeDays), paymentTerms: b.paymentTerms || undefined }, lines: lines.map((l) => ({ rfqLine: l.lineNo, unitPrice: toMinor(b.prices[l.lineNo]) })), submit });
      return (
        <>
          <PageHeader title={`${ev.rfxType} ${ev.number}: ${ev.title}`} subtitle={`Deadline ${ev.deadline}. Currency ${ev.currency}. Status ${ev.status}.`} />
          {ev.description && <Card title="Description"><p>{ev.description}</p></Card>}
          <Feedback state={st} />
          {needsBid && <Card title="Items"><Table label="Items" rows={lines} cols={[['lineNo', 'Line'], ['material', 'Material'], ['qty', 'Quantity', true], ['uom', 'Unit'], ['targetDate', 'Needed by']]} /></Card>}
          {(ev.questions ?? []).length > 0 && (
            <Card title="Questionnaire" right={ev.response && <Badge tone={ev.response.status === 'DRAFT' ? 'orange' : 'green'}>Answers {ev.response.status}</Badge>}>
              <form aria-label="Questionnaire" onSubmit={(e) => e.preventDefault()}>
                {ev.questions.map((qu) => (
                  <label key={qu.qNo} className="block">{qu.qNo}. [{qu.section}] {qu.question}{qu.mandatory ? ' *' : ''}
                    {qu.qtype === 'YESNO' ? <select aria-label={`Answer ${qu.qNo}`} disabled={!open || (ev.response && ev.response.status !== 'DRAFT')} value={a(qu.qNo)} onChange={(e) => setAns({ ...ans, [qu.qNo]: e.target.value })}><option value=""></option><option>YES</option><option>NO</option></select>
                      : qu.qtype === 'CHOICE' ? <select aria-label={`Answer ${qu.qNo}`} disabled={!open || (ev.response && ev.response.status !== 'DRAFT')} value={a(qu.qNo)} onChange={(e) => setAns({ ...ans, [qu.qNo]: e.target.value })}><option value=""></option>{(qu.options ?? []).map((o) => <option key={o}>{o}</option>)}</select>
                      : <input aria-label={`Answer ${qu.qNo}`} disabled={!open || (ev.response && ev.response.status !== 'DRAFT')} value={a(qu.qNo)} onChange={(e) => setAns({ ...ans, [qu.qNo]: e.target.value })} />}
                  </label>
                ))}
                {open && (!ev.response || ev.response.status === 'DRAFT') && (
                  <div className="actions">
                    <button className="btn" disabled={st.busy} onClick={() => run(() => portal.answers(number, { answers: ev.questions.filter((qu) => a(qu.qNo) !== '').map((qu) => ({ qNo: qu.qNo, answer: a(qu.qNo) })), submit: false }), 'Answers saved.')}>Save answers</button>
                    <button className="btn primary" disabled={st.busy} onClick={() => run(() => portal.answers(number, { answers: ev.questions.filter((qu) => a(qu.qNo) !== '').map((qu) => ({ qNo: qu.qNo, answer: a(qu.qNo) })), submit: true }), 'Answers submitted.')}>Submit answers</button>
                  </div>
                )}
              </form>
            </Card>
          )}
          {needsBid && (
            <Card title="My bid" right={ev.bid && <Badge tone={ev.bid.status === 'SUBMITTED' ? 'green' : 'orange'}>{ev.bid.status}</Badge>}>
              <form className="form-grid" aria-label="My bid" onSubmit={(e) => e.preventDefault()}>
                {lines.map((l) => (
                  <label key={l.lineNo}>Unit price for line {l.lineNo} ({l.material}) in {ev.currency}
                    <input aria-label={`Price line ${l.lineNo}`} inputMode="decimal" disabled={!open || (ev.bid && ev.bid.status !== 'DRAFT')} value={b.prices[l.lineNo] ?? ''} onChange={(e) => setBid({ ...b, prices: { ...b.prices, [l.lineNo]: e.target.value } })} /></label>
                ))}
                <label>Bid valid until<input aria-label="Valid until" placeholder="YYYY-MM-DD" disabled={!open || (ev.bid && ev.bid.status !== 'DRAFT')} value={b.validUntil} onChange={(e) => setBid({ ...b, validUntil: e.target.value })} /></label>
                <label>Delivery lead time (days)<input aria-label="Lead time" type="number" disabled={!open || (ev.bid && ev.bid.status !== 'DRAFT')} value={b.leadTimeDays} onChange={(e) => setBid({ ...b, leadTimeDays: e.target.value })} /></label>
                <label>Payment terms<input aria-label="Payment terms" disabled={!open || (ev.bid && ev.bid.status !== 'DRAFT')} value={b.paymentTerms} onChange={(e) => setBid({ ...b, paymentTerms: e.target.value })} /></label>
              </form>
              {open && (!ev.bid || ev.bid.status === 'DRAFT') && (
                <div className="actions">
                  <button className="btn" disabled={st.busy} onClick={() => run(() => portal.bid(number, bidBody(false)), 'Bid saved as draft.')}>Save draft</button>
                  <button className="btn primary" disabled={st.busy} onClick={() => run(() => portal.bid(number, bidBody(true)), 'Bid submitted.')}>Submit bid</button>
                </div>
              )}
              {open && ev.bid?.status === 'SUBMITTED' && <div className="actions"><button className="btn" disabled={st.busy} onClick={() => run(() => portal.withdraw(number), 'Bid withdrawn; you can submit a new one.')}>Withdraw bid</button></div>}
              {!open && <p className="muted small">The event is {ev.status}; bids can no longer be changed.</p>}
            </Card>
          )}
          {needsBid && open && ev.bid?.status === 'SUBMITTED' && <BidRevision ev={ev} lines={lines} run={run} st={st} />}
          {needsBid && open && ev.bid?.status === 'DRAFT' && <BidFiles number={number} />}
        </>
      );
    }}</Async>
  );
}

// SRC-006: a revision replaces the submitted bid when it is submitted; an alternative offer stands beside it. Both are bids of their own and start from the prices of the bid they refer to.
function BidRevision({ ev, lines, run, st }) {
  const [f, setF] = useState({ kind: 'REVISION', label: '', validUntil: ev.bid?.data?.validUntil ?? '', leadTimeDays: ev.bid?.data?.leadTimeDays ?? '', prices: Object.fromEntries((ev.bid?.data?.lines ?? []).map((l) => [l.rfqLine, String(l.unitPrice / 100)])) });
  const body = (submit) => ({ header: { validUntil: f.validUntil, leadTimeDays: Number(f.leadTimeDays), [f.kind === 'REVISION' ? 'revisionOf' : 'alternativeOf']: ev.bid.number, ...(f.kind === 'ALTERNATIVE' && f.label ? { alternativeLabel: f.label } : {}) }, lines: lines.map((l) => ({ rfqLine: l.lineNo, unitPrice: toMinor(f.prices[l.lineNo]) })), submit });
  return (
    <Card title="Revise my bid or offer an alternative">
      <form className="form-grid" aria-label="Revision or alternative" onSubmit={(e) => e.preventDefault()}>
        <label>This is<select aria-label="Revision kind" value={f.kind} onChange={(e) => setF({ ...f, kind: e.target.value })}><option value="REVISION">A revision that replaces my bid</option><option value="ALTERNATIVE">An alternative offer beside my bid</option></select></label>
        {f.kind === 'ALTERNATIVE' && <label>What the alternative offers<input aria-label="Alternative label" value={f.label} onChange={(e) => setF({ ...f, label: e.target.value })} /></label>}
        {lines.map((l) => <label key={l.lineNo}>Unit price for line {l.lineNo} ({l.material}) in {ev.currency}<input aria-label={`New price line ${l.lineNo}`} inputMode="decimal" value={f.prices[l.lineNo] ?? ''} onChange={(e) => setF({ ...f, prices: { ...f.prices, [l.lineNo]: e.target.value } })} /></label>)}
        <label>Bid valid until<input aria-label="New valid until" placeholder="YYYY-MM-DD" value={f.validUntil} onChange={(e) => setF({ ...f, validUntil: e.target.value })} /></label>
        <label>Delivery lead time (days)<input aria-label="New lead time" type="number" value={f.leadTimeDays} onChange={(e) => setF({ ...f, leadTimeDays: e.target.value })} /></label>
      </form>
      <div className="actions">
        <button className="btn" disabled={st.busy} onClick={() => run(() => portal.bid(ev.number, body(false)), 'Saved as a draft.')}>Save draft</button>
        <button className="btn primary" disabled={st.busy || lines.some((l) => !f.prices[l.lineNo])} onClick={() => run(() => portal.bid(ev.number, body(true)), f.kind === 'REVISION' ? 'Revision submitted; your earlier bid is replaced.' : 'Alternative submitted.')}>Submit</button>
      </div>
    </Card>
  );
}

// SRC-019: files (data sheets, certificates) on the supplier's own draft bid. Needs the file switch and a storage adapter on the server.
function BidFiles({ number }) {
  const [tick, setTick] = useState(0);
  const q = useQuery(() => portal.bidFiles(number), [number, tick]);
  const [run, st] = useAction();
  const pick = (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = async () => {
      const base64 = String(reader.result).split(',')[1] ?? '';
      await run(() => portal.uploadBidFile(number, { name: file.name, contentType: file.type || 'application/octet-stream', base64 }), 'File attached to your bid.');
      setTick((x) => x + 1);
    };
    reader.readAsDataURL(file);
    e.target.value = '';
  };
  return (
    <Card title="Files on my bid">
      <Feedback state={st} />
      <Async q={q}>{(rows) => <Table label="Bid files" empty="No files attached." rows={rows.map((r) => ({ ...r, key: r.id ?? r.name }))} cols={[['name', 'File'], ['contentType', 'Type'], ['size', 'Bytes', true]]} />}</Async>
      <label>Attach a file<input type="file" aria-label="Bid file" disabled={st.busy} onChange={pick} /></label>
      <p className="muted small">Files can be added while your bid is a draft.</p>
    </Card>
  );
}

function Auctions() {
  const q = useQuery(() => portal.auctions(), []);
  return (
    <>
      <PageHeader title="Auctions" subtitle="Reverse auctions you were invited to: bid a lower unit price than the starting price and your own last bid." />
      <Card><Async q={q}>{(rows) => (
        <Table label="Auctions" empty="No auctions." rows={rows.map((r) => ({ ...r, key: r.auction }))}
          cols={[['auction', 'Auction', false, (v) => <Link className="mono" to={`${R}/auctions/${v}`}>{v}</Link>], ['title', 'Title'], ['status', 'Status'], ['round', 'Round'], ['startAt', 'Start'], ['endAt', 'Ends']]} />
      )}</Async></Card>
    </>
  );
}

function AuctionRoom() {
  const { number } = useParams();
  const [tick, setTick] = useState(0);
  const q = useQuery(() => portal.auction(number), [number, tick]);
  const [price, setPrice] = useState('');
  const [run, st] = useAction();
  useEffect(() => { const t = setInterval(() => setTick((x) => x + 1), 3000); return () => clearInterval(t); }, []);
  return (
    <Async q={q}>{(a) => (
      <>
        <PageHeader title={`Auction ${a.auction}: ${a.title}`} subtitle={`${a.qty} ${a.uom} of ${a.material}. Starting price ${money(a.startPrice)} per unit. Round ${a.round}.`} />
        <Card title="Status" right={<Badge tone={a.status === 'LIVE' ? 'green' : 'gray'}>{a.status}</Badge>}>
          {a.myRank != null && <p className="rank-big" role="status" aria-label="My rank">Your rank: {a.myRank}{a.bidders ? ` of ${a.bidders}` : ''}</p>}
          {a.bestPrice != null && <p>Best price: <strong className="num">{money(a.bestPrice)}</strong></p>}
          {a.visibility === 'SEALED' && <p className="muted small">Sealed auction: you do not see ranks or prices of others.</p>}
          {!a.participating && <p className="muted small">You are not part of this round.</p>}
          <Table label="My bids" rows={a.myBids} cols={[['round', 'Round'], ['price', 'Price', true, money], ['at', 'At']]} empty="You have not bid yet." />
          <Feedback state={st} />
          {a.status === 'LIVE' && a.participating && (
            <form className="form-grid" aria-label="Place bid" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => portal.auctionBid(number, toMinor(price)), 'Bid placed.'); if (r) setPrice(''); setTick((x) => x + 1); }}>
              <label>Your unit price<input aria-label="Bid price" inputMode="decimal" value={price} onChange={(e) => setPrice(e.target.value)} /></label>
              <div className="self-end"><button className="btn primary" disabled={st.busy || !price}>Place bid</button></div>
            </form>
          )}
        </Card>
      </>
    )}</Async>
  );
}

function Orders() {
  const q = useQuery(() => portal.orders(), []);
  return (
    <>
      <PageHeader title="Orders" subtitle="Purchase orders released to you." />
      <Card><Async q={q}>{(rows) => (
        <Table label="Orders" empty="No orders." rows={rows.map((r) => ({ ...r, key: r.po }))}
          cols={[['po', 'Order', false, (v) => <Link className="mono" to={`${R}/orders/${v}`}>{v}</Link>], ['orderDate', 'Date'], ['status', 'Status'], ['lines', 'Lines', true], ['value', 'Value', true, money], ['currency', 'Currency']]} />
      )}</Async></Card>
    </>
  );
}

function OrderDetail() {
  const { po } = useParams();
  const q = useQuery(() => portal.order(po), [po]);
  const [run, st] = useAction();
  const [ack, setAck] = useState({ response: 'ACKNOWLEDGED', promisedDate: '', note: '' });
  const [ship, setShip] = useState({ shipDate: today(), expectedArrival: '', carrier: '', trackingRef: '', qty: {} });
  const [inv, setInv] = useState({ invoiceNumber: '', invoiceDate: today(), amount: '', note: '', docKind: 'INVOICE', creditFor: '', qty: {}, price: {}, tax: {} });
  const invLines = (o) => o.lines.filter((l) => inv.qty[l.line]).map((l) => ({ poLine: l.line, qty: Number(inv.qty[l.line]), unitPrice: toMinor(inv.price[l.line] ?? String(l.unitPrice / 100)), taxAmount: toMinor(inv.tax[l.line] || '0') }));
  return (
    <Async q={q}>{(o) => (
      <>
        <PageHeader title={`Order ${o.po}`} subtitle={`${o.status}, ordered ${o.orderDate}, ${o.currency}`} />
        <Card title="Lines"><Table label="Order lines" rows={o.lines} cols={[['line', 'Line'], ['material', 'Material'], ['qty', 'Ordered', true], ['received', 'Received', true], ['uom', 'Unit'], ['unitPrice', 'Unit price', true, money], ['value', 'Value', true, money], ['deliveryDate', 'Delivery']]} /></Card>
        <Feedback state={st} />
        <Card title="Acknowledgement">
          <Table label="Acknowledgements" rows={o.acknowledgements.map((d) => ({ number: d.number, response: d.data.response, promised: d.data.promisedDate, status: d.status }))} cols={[['number', 'Document'], ['response', 'Your answer'], ['promised', 'Promised date'], ['status', 'Buyer review']]} empty="Not acknowledged yet." />
          <form className="form-grid" aria-label="Acknowledge order" onSubmit={async (e) => { e.preventDefault(); await run(() => portal.acknowledge(po, { response: ack.response, promisedDate: ack.promisedDate || undefined, note: ack.note || undefined }), 'Your answer was sent.'); }}>
            <label>Answer<select aria-label="Answer" value={ack.response} onChange={(e) => setAck({ ...ack, response: e.target.value })}><option value="ACKNOWLEDGED">Acknowledge</option><option value="DECLINED">Decline</option><option value="CHANGE_PROPOSED">Propose another date</option></select></label>
            <label>Promised delivery date<input aria-label="Promised date" placeholder="YYYY-MM-DD" value={ack.promisedDate} onChange={(e) => setAck({ ...ack, promisedDate: e.target.value })} /></label>
            <label>Note<input aria-label="Note" value={ack.note} onChange={(e) => setAck({ ...ack, note: e.target.value })} /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy}>Send answer</button></div>
          </form>
        </Card>
        <Card title="Advance shipping notice">
          <Table label="Shipping notices" rows={o.shipments.map((d) => ({ number: d.number, ship: d.data.shipDate, arrival: d.data.expectedArrival, carrier: d.data.carrier, status: d.status }))} cols={[['number', 'Notice'], ['ship', 'Shipped'], ['arrival', 'Expected'], ['carrier', 'Carrier'], ['status', 'Status']]} empty="No shipping notice sent." />
          <form className="form-grid" aria-label="Send shipping notice" onSubmit={async (e) => { e.preventDefault(); await run(() => portal.ship(po, { shipDate: ship.shipDate, expectedArrival: ship.expectedArrival, carrier: ship.carrier || undefined, trackingRef: ship.trackingRef || undefined, lines: o.lines.filter((l) => ship.qty[l.line]).map((l) => ({ poLine: l.line, qty: Number(ship.qty[l.line]) })) }), 'Shipping notice sent.'); }}>
            <label>Shipped on<input aria-label="Ship date" value={ship.shipDate} onChange={(e) => setShip({ ...ship, shipDate: e.target.value })} /></label>
            <label>Expected arrival<input aria-label="Expected arrival" placeholder="YYYY-MM-DD" value={ship.expectedArrival} onChange={(e) => setShip({ ...ship, expectedArrival: e.target.value })} /></label>
            <label>Carrier<input aria-label="Carrier" value={ship.carrier} onChange={(e) => setShip({ ...ship, carrier: e.target.value })} /></label>
            <label>Tracking reference<input aria-label="Tracking" value={ship.trackingRef} onChange={(e) => setShip({ ...ship, trackingRef: e.target.value })} /></label>
            {o.lines.map((l) => <label key={l.line}>Quantity shipped, line {l.line}<input aria-label={`Ship qty line ${l.line}`} inputMode="decimal" value={ship.qty[l.line] ?? ''} onChange={(e) => setShip({ ...ship, qty: { ...ship.qty, [l.line]: e.target.value } })} /></label>)}
            <div className="self-end"><button className="btn primary" disabled={st.busy || !ship.expectedArrival}>Send notice</button></div>
          </form>
        </Card>
        <Card title="Invoice">
          <Table label="Invoices" rows={o.invoices.map((d) => ({ number: d.number, inv: d.data.invoiceNumber, date: d.data.invoiceDate, amount: d.amount, status: d.status }))} cols={[['number', 'Submission'], ['inv', 'Your invoice'], ['date', 'Date'], ['amount', 'Total', true, money], ['status', 'Status']]} empty="No invoice submitted." />
          <form className="form-grid" aria-label="Submit invoice" onSubmit={async (e) => { e.preventDefault(); await run(() => portal.invoice(po, { invoiceNumber: inv.invoiceNumber, invoiceDate: inv.invoiceDate, amount: toMinor(inv.amount), note: inv.note || undefined }), 'Invoice submitted.'); }}>
            <label>Your invoice number<input aria-label="Invoice number" value={inv.invoiceNumber} onChange={(e) => setInv({ ...inv, invoiceNumber: e.target.value })} /></label>
            <label>Invoice date<input aria-label="Invoice date" value={inv.invoiceDate} onChange={(e) => setInv({ ...inv, invoiceDate: e.target.value })} /></label>
            <label>Total as printed ({o.currency})<input aria-label="Invoice total" inputMode="decimal" value={inv.amount} onChange={(e) => setInv({ ...inv, amount: e.target.value })} /></label>
            <label>Note<input aria-label="Invoice note" value={inv.note} onChange={(e) => setInv({ ...inv, note: e.target.value })} /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !inv.invoiceNumber || !inv.amount}>Submit invoice</button></div>
          </form>
          <form className="form-grid" aria-label="Invoice by line" onSubmit={async (e) => { e.preventDefault(); await run(() => portal.invoice(po, { invoiceNumber: inv.invoiceNumber, invoiceDate: inv.invoiceDate, docKind: inv.docKind, creditFor: inv.creditFor || undefined, note: inv.note || undefined, lines: invLines(o) }), 'Invoice with lines submitted.'); }}>
            <h4>Invoice or credit memo by line</h4>
            <label>Kind<select aria-label="Invoice kind" value={inv.docKind} onChange={(e) => setInv({ ...inv, docKind: e.target.value })}><option value="INVOICE">Invoice</option><option value="CREDIT_MEMO">Credit memo</option></select></label>
            {inv.docKind === 'CREDIT_MEMO' && <label>Credit for invoice<input aria-label="Credit for" value={inv.creditFor} onChange={(e) => setInv({ ...inv, creditFor: e.target.value })} /></label>}
            {o.lines.map((l) => (
              <div key={l.line} className="form-grid" role="group" aria-label={`Invoice line ${l.line}`}>
                <label>Quantity, line {l.line}<input aria-label={`Invoice qty line ${l.line}`} inputMode="decimal" value={inv.qty[l.line] ?? ''} onChange={(e) => setInv({ ...inv, qty: { ...inv.qty, [l.line]: e.target.value } })} /></label>
                <label>Unit price ({o.currency})<input aria-label={`Invoice price line ${l.line}`} inputMode="decimal" placeholder={String(l.unitPrice / 100)} value={inv.price[l.line] ?? ''} onChange={(e) => setInv({ ...inv, price: { ...inv.price, [l.line]: e.target.value } })} /></label>
                <label>Tax amount ({o.currency})<input aria-label={`Invoice tax line ${l.line}`} inputMode="decimal" value={inv.tax[l.line] ?? ''} onChange={(e) => setInv({ ...inv, tax: { ...inv.tax, [l.line]: e.target.value } })} /></label>
              </div>
            ))}
            <div className="self-end"><button className="btn primary" disabled={st.busy || !inv.invoiceNumber || invLines(o).length === 0}>Send lines</button></div>
          </form>
          <p className="muted small">Submitting here does not post the invoice: the buyer checks it against the order and the goods receipt first. The line form needs the line switch on the buyer side; otherwise use the total above.</p>
        </Card>
      </>
    )}</Async>
  );
}

const TONE = { A: 'green', B: 'orange', C: 'red' };
function Scorecard() {
  const q = useQuery(() => portal.scorecard(), []);
  return (
    <>
      <PageHeader title="My scorecard" subtitle="How the buyer rates your deliveries, quality and responsiveness." />
      <Card><Async q={q}>{(s) => s.overall == null ? <Empty>There is no scorecard yet.</Empty> : (
        <>
          <p role="status">Period {s.period}: overall <strong>{s.overall}/100</strong> <Badge tone={TONE[s.tier]}>Tier {s.tier}</Badge></p>
          <Table label="Scorecard parts" rows={[{ part: 'On time in full', v: s.otifBp }, { part: 'Quality acceptance', v: s.qualityBp }, { part: 'Responsiveness', v: s.responseBp }]} cols={[['part', 'Measure'], ['v', 'Result', true, (v) => (v == null ? 'no data' : `${(v / 100).toFixed(1)}%`)]]} />
        </>
      )}</Async></Card>
    </>
  );
}

function Queries() {
  const q = useQuery(() => portal.queries(), []);
  const [run, st] = useAction();
  const [f, setF] = useState({ subject: '', category: 'QUERY', relatedDoc: '', text: '' });
  const [reply, setReply] = useState({});
  return (
    <>
      <PageHeader title="Queries and disputes" subtitle="Ask the buyer about an order, a payment or a delivery." />
      <Feedback state={st} />
      <Card title="New query">
        <form className="form-grid" aria-label="New query" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => portal.raise({ ...f, relatedDoc: f.relatedDoc || undefined }), 'Query sent.'); if (r) setF({ ...f, subject: '', text: '' }); }}>
          <label>Subject *<input aria-label="Subject" value={f.subject} onChange={(e) => setF({ ...f, subject: e.target.value })} /></label>
          <label>Kind<select aria-label="Kind" value={f.category} onChange={(e) => setF({ ...f, category: e.target.value })}><option value="QUERY">Query</option><option value="DISPUTE">Dispute</option></select></label>
          <label>Order or invoice<input aria-label="Related" value={f.relatedDoc} onChange={(e) => setF({ ...f, relatedDoc: e.target.value })} /></label>
          <label>Message *<textarea aria-label="Message" value={f.text} onChange={(e) => setF({ ...f, text: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.subject || !f.text}>Send</button></div>
        </form>
      </Card>
      <Async q={q}>{(rows) => rows.length === 0 ? <Empty>No queries yet.</Empty> : rows.map((d) => (
        <Card key={d.number} title={`${d.number}: ${d.data.subject}`} right={<Badge tone={d.status === 'CLOSED' ? 'gray' : 'green'}>{d.status}</Badge>}>
          {(d.data.messages ?? []).map((m, i) => <div key={i} className={`msg ${m.side === 'SUPPLIER' ? 'in' : 'out'}`}><strong>{m.side === 'SUPPLIER' ? 'You' : 'Buyer'}</strong> <span className="muted small">{m.at}</span><p>{m.text}</p></div>)}
          {d.status !== 'CLOSED' && (
            <form className="form-grid" aria-label={`Reply to ${d.number}`} onSubmit={async (e) => { e.preventDefault(); await run(() => portal.reply(d.number, reply[d.number]), 'Reply sent.'); setReply({ ...reply, [d.number]: '' }); }}>
              <label>Reply<input aria-label={`Reply ${d.number}`} value={reply[d.number] ?? ''} onChange={(e) => setReply({ ...reply, [d.number]: e.target.value })} /></label>
              <div className="self-end"><button className="btn" disabled={st.busy || !reply[d.number]}>Reply</button></div>
            </form>
          )}
        </Card>
      ))}</Async>
    </>
  );
}

const CHANGE_KINDS = ['PROFILE', 'CONTACT', 'BANK', 'TAX'];
// SRC-023: the supplier asks for a change of its own master data; the buyer reviews it, and only the buyer's approval changes anything.
function SupplierChanges() {
  const [tick, setTick] = useState(0);
  const q = useQuery(() => portal.supplierChanges(), [tick]);
  const [run, st] = useAction();
  const [f, setF] = useState({ changeKind: 'CONTACT', fieldName: '', currentValue: '', proposedValue: '', reason: '' });
  return (
    <>
      <PageHeader title="Change my details" subtitle="Ask the buyer to change your company's contact, bank or tax details. Nothing changes until the buyer approves the request." />
      <Feedback state={st} />
      <Card title="New request">
        <form className="form-grid" aria-label="Change request" onSubmit={async (e) => { e.preventDefault(); const r = await run(() => portal.raiseSupplierChange({ ...f, currentValue: f.currentValue || undefined, reason: f.reason || undefined }), 'Request sent to the buyer.'); if (r) { setF({ ...f, fieldName: '', currentValue: '', proposedValue: '', reason: '' }); setTick((x) => x + 1); } }}>
          <label>Kind<select aria-label="Change kind" value={f.changeKind} onChange={(e) => setF({ ...f, changeKind: e.target.value })}>{CHANGE_KINDS.map((k) => <option key={k}>{k}</option>)}</select></label>
          <label>Field *<input aria-label="Field" value={f.fieldName} onChange={(e) => setF({ ...f, fieldName: e.target.value })} /></label>
          <label>Current value<input aria-label="Current value" value={f.currentValue} onChange={(e) => setF({ ...f, currentValue: e.target.value })} /></label>
          <label>New value *<input aria-label="New value" value={f.proposedValue} onChange={(e) => setF({ ...f, proposedValue: e.target.value })} /></label>
          <label>Reason<input aria-label="Reason for change" value={f.reason} onChange={(e) => setF({ ...f, reason: e.target.value })} /></label>
          <div className="self-end"><button className="btn primary" disabled={st.busy || !f.fieldName || !f.proposedValue}>Send request</button></div>
        </form>
      </Card>
      <Card title="My requests"><Async q={q}>{(rows) => (
        <Table label="My change requests" empty="No requests yet." rows={rows.map((d) => ({ key: d.number, number: d.number, kind: d.changeKind, field: d.fieldName, proposed: d.proposedValue, status: d.status }))}
          cols={[['number', 'Request'], ['kind', 'Kind'], ['field', 'Field'], ['proposed', 'New value'], ['status', 'Status']]} />
      )}</Async></Card>
    </>
  );
}

function Registration() {
  const q = useQuery(() => portal.registration(), []);
  const [run, st] = useAction();
  const [f, setF] = useState({ docType: '', reference: '', issuedOn: '', validTo: '' });
  const tone = { VERIFIED: 'green', RECEIVED: 'orange', MISSING: 'red', EXPIRED: 'red', REJECTED: 'red' };
  return (
    <>
      <PageHeader title="My registration" subtitle="The documents the buyer needs before your company can be approved as a supplier." />
      <Feedback state={st} />
      <Card><Async q={q}>{(c) => (
        <>
          <p role="status">Registration <span className="mono">{c.registration}</span>: {c.status}.</p>
          <Table label="Required documents" rows={c.documents.map((d) => ({ ...d, key: d.docType }))} cols={[['name', 'Document'], ['required', 'Required', false, (v) => (v ? 'Yes' : 'No')], ['status', 'Status', false, (v) => <Badge tone={tone[v] ?? 'gray'}>{v}</Badge>]]} />
          {c.blockers?.length > 0 && <ul className="small" aria-label="Still needed">{c.blockers.filter((b) => !/compliance/i.test(b)).map((b) => <li key={b}>{b}</li>)}</ul>}
          <form className="form-grid" aria-label="Add document" onSubmit={async (e) => { e.preventDefault(); await run(() => portal.addDocument({ docType: f.docType, reference: f.reference, issuedOn: f.issuedOn || undefined, validTo: f.validTo || undefined }), 'Document reference sent.'); }}>
            <label>Document type<select aria-label="Document type" value={f.docType} onChange={(e) => setF({ ...f, docType: e.target.value })}><option value=""></option>{c.documents.map((d) => <option key={d.docType} value={d.docType}>{d.name}</option>)}</select></label>
            <label>Where the document is kept (reference) *<input aria-label="Reference" value={f.reference} onChange={(e) => setF({ ...f, reference: e.target.value })} /></label>
            <label>Issued on<input aria-label="Issued on" placeholder="YYYY-MM-DD" value={f.issuedOn} onChange={(e) => setF({ ...f, issuedOn: e.target.value })} /></label>
            <label>Valid until<input aria-label="Valid until date" placeholder="YYYY-MM-DD" value={f.validTo} onChange={(e) => setF({ ...f, validTo: e.target.value })} /></label>
            <div className="self-end"><button className="btn primary" disabled={st.busy || !f.docType || !f.reference}>Send document</button></div>
          </form>
          <p className="muted small">Files are not uploaded here yet: give the reference of the document in your shared storage.</p>
        </>
      )}</Async></Card>
    </>
  );
}

export default function PortalApp() {
  return (
    <RequireAuth permission="src.portal.access">
      <Routes>
        <Route element={<ModuleShell title="Supplier portal" tag="Invitations, auctions, orders, invoices and your scorecard" nav={NAV} />}>
          <Route index element={<Home />} />
          <Route path="events" element={<Events />} />
          <Route path="events/:number" element={<EventDetail />} />
          <Route path="auctions" element={<Auctions />} />
          <Route path="auctions/:number" element={<AuctionRoom />} />
          <Route path="orders" element={<Orders />} />
          <Route path="orders/:po" element={<OrderDetail />} />
          <Route path="scorecard" element={<Scorecard />} />
          <Route path="queries" element={<Queries />} />
          <Route path="registration" element={<Registration />} />
          <Route path="changes" element={<SupplierChanges />} />
          <Route path="*" element={<Navigate to={R} replace />} />
        </Route>
      </Routes>
    </RequireAuth>
  );
}
