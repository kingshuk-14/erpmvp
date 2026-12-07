import { describe, it, expect } from 'vitest';
import { availableActions, blankRow, buildBody, canEdit, extraEntries, findType, fromInput, showValue, stateFromDoc, statusTone, toInput } from '../fields.js';
import { docRoute } from '../../platform/Approvals.jsx';

const po = {
  kind: 'PO', label: 'Purchase order', editableStatuses: ['DRAFT'], createPermission: 'mm.po.create',
  fields: [
    { name: 'vendor', label: 'Vendor', type: 'PARTNER', required: true, options: [] },
    { name: 'docDate', label: 'Order date', type: 'DATE', required: true, options: [] },
    { name: 'urgent', label: 'Urgent', type: 'BOOL', required: false, options: [] },
  ],
  lineFields: [
    { name: 'material', label: 'Material', type: 'MATERIAL', required: true, options: [] },
    { name: 'qty', label: 'Quantity', type: 'QTY', required: true, options: [] },
    { name: 'unitPrice', label: 'Unit price', type: 'MONEY', required: true, options: [] },
  ],
  transitions: [
    { action: 'release', label: 'Release', from: ['DRAFT'], to: 'RELEASED', permission: 'mm.po.release', approval: true, params: [] },
    { action: 'cancel', label: 'Cancel', from: ['DRAFT', 'RELEASED'], to: 'CANCELLED', permission: 'mm.po.cancel', approval: false, params: [] },
  ],
};

describe('field conversion', () => {
  it('turns money text into integer minor units and back without floating point drift', () => {
    expect(fromInput({ type: 'MONEY', label: 'Price' }, '1250.50')).toBe(125050);
    expect(fromInput({ type: 'MONEY', label: 'Price' }, '0.07')).toBe(7);
    expect(fromInput({ type: 'MONEY', label: 'Price' }, '1,00,000')).toBe(10000000);
    expect(() => fromInput({ type: 'MONEY', label: 'Price' }, '12.345')).toThrow(/Price/);
    expect(toInput({ type: 'MONEY' }, 125050)).toBe('1250.50');
    expect(toInput({ type: 'MONEY' }, 7)).toBe('0.07');
  });
  it('accepts quantities with up to 3 decimals only', () => {
    expect(fromInput({ type: 'QTY', label: 'Quantity' }, '2.5')).toBe(2.5);
    expect(() => fromInput({ type: 'QTY', label: 'Quantity' }, '2.5555')).toThrow();
    expect(() => fromInput({ type: 'QTY', label: 'Quantity' }, '-1')).toThrow();
  });
  it('leaves blank optional fields out and keeps checked booleans', () => {
    expect(fromInput({ type: 'TEXT', label: 'Note' }, '  ')).toBeUndefined();
    expect(fromInput({ type: 'BOOL', label: 'Urgent' }, false)).toBeUndefined();
    expect(fromInput({ type: 'BOOL', label: 'Urgent' }, true)).toBe(true);
  });
});

describe('request bodies', () => {
  it('builds header and lines and reports every bad input with its line number', () => {
    const ok = buildBody(po, { vendor: '100001', docDate: '2026-11-19', urgent: false }, [{ material: 'M1', qty: '10', unitPrice: '50.00' }]);
    expect(ok.errors).toEqual([]);
    expect(ok.header).toEqual({ vendor: '100001', docDate: '2026-11-19' });
    expect(ok.lines).toEqual([{ material: 'M1', qty: 10, unitPrice: 5000 }]);
    const bad = buildBody(po, { vendor: 'V', docDate: '2026-11-19' }, [{ material: 'M1', qty: 'x', unitPrice: '1' }, { material: 'M2', qty: '1', unitPrice: 'abc' }]);
    expect(bad.errors).toHaveLength(2);
    expect(bad.errors[0]).toMatch(/^Line 1: Quantity/);
    expect(bad.errors[1]).toMatch(/^Line 2: Unit price/);
  });
  it('round-trips a stored document into form state', () => {
    const s = stateFromDoc(po, { data: { vendor: 'V1', docDate: '2026-11-19', lines: [{ lineNo: 1, material: 'M1', qty: 2.5, unitPrice: 12345 }] } });
    expect(s.header.vendor).toBe('V1');
    expect(s.lines[0]).toEqual({ material: 'M1', qty: '2.5', unitPrice: '123.45' });
    expect(blankRow(po.lineFields)).toEqual({ material: '', qty: '', unitPrice: '' });
  });
});

describe('actions and display', () => {
  const can = (p) => ['mm.po.release', 'mm.po.create'].includes(p);
  it('offers only actions valid for the status and permitted for the user', () => {
    expect(availableActions(po, { status: 'DRAFT' }, can).map((t) => t.action)).toEqual(['release']);
    expect(availableActions(po, { status: 'RELEASED' }, can)).toEqual([]);
    expect(canEdit(po, { status: 'DRAFT' }, can)).toBe(true);
    expect(canEdit(po, { status: 'RELEASED' }, can)).toBe(false);
  });
  it('finds a type from a URL segment, any case', () => {
    expect(findType({ types: [po] }, 'po')).toBe(po);
    expect(findType({ types: [po] }, 'gr')).toBeUndefined();
  });
  it('lists engine-stored values that are not declared fields', () => {
    const e = extraEntries(po, { data: { vendor: 'V', lines: [], approval: {}, fiNumber: '0000001', match: { clean: true }, nothing: null } });
    expect(e.map(([k]) => k)).toEqual(['fiNumber', 'match']);
  });
  it('formats money in major units and has a tone for every status it knows', () => {
    expect(showValue({ type: 'MONEY' }, 125050)).toBe('1,250.50');
    expect(showValue({ type: 'BOOL' }, true)).toBe('Yes');
    expect(statusTone('BLOCKED')).toBe('red');
    expect(statusTone('SOMETHING_NEW')).toBe('gray');
  });
});

describe('approval links', () => {
  it('opens the document of a request in its module', () => {
    expect(docRoute('mm.PO', 'PO-0000001')).toBe('/mm/po/PO-0000001');
    expect(docRoute('fi.PAYRUN', 'PY-0000002')).toBe('/finance/docs/payrun/PY-0000002');
    expect(docRoute('xx.THING', '1')).toBeNull();
  });
});
