import { describe, expect, it } from 'vitest';
import { renderToStaticMarkup as html } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { ExceptionsCard, TravellerCard } from '../PpPlanning.jsx';
import { OeeCharts, plantOee } from '../PpDashboard.jsx';
import Barcode from '../Barcode.jsx';

const r = (el) => html(<MemoryRouter>{el}</MemoryRouter>);

describe('MRP exception messages', () => {
  it('renders nothing when the run has no exception list (flag off)', () => {
    expect(r(<ExceptionsCard doc={{ data: {} }} />)).toBe('');
  });
  it('says so when there is no exception, and lists messages with their proposed date', () => {
    expect(r(<ExceptionsCard doc={{ data: { exceptions: [] } }} />)).toContain('No exception');
    const m = r(<ExceptionsCard doc={{ data: { exceptions: [{ type: 'RESCHEDULE_IN', supplyKind: 'Production order', supplyNumber: 'PRD-1', material: 'M1', openQtyMilli: 10000, supplyDate: '2026-12-30', needDate: '2026-12-15', proposedDate: '2026-12-15' }] } }} />);
    expect(m).toContain('Bring forward'); expect(m).toContain('PRD-1'); expect(m).toContain('2026-12-15'); expect(m).toContain('aria-label="MRP exception messages"');
  });
});

describe('traveller and barcode', () => {
  it('draws an accessible barcode per operation and for the order', () => {
    const m = r(<TravellerCard doc={{ number: 'PRD-7', status: 'RELEASED', data: { material: 'M1', qtyMilli: 10000, operations: [{ no: 10, description: 'Assemble', workCentre: 'WC1', plannedMinutesMilli: 50000 }] } }} />);
    expect(m).toContain('aria-label="Barcode PRD-7"'); expect(m).toContain('aria-label="Barcode PRD-7/10"'); expect(m).toContain('Print traveller');
  });
  it('falls back to plain text for what Code 128 B cannot print', () => {
    expect(r(<Barcode value="Zoë" />)).toContain('Zoë');
  });
});

describe('OEE dashboard', () => {
  const d = { workCentres: [{ workCentre: 'WC1', capacityMilli: 480000, oeeBp: 7000, availabilityBp: 9000, performanceBp: 9000, qualityBp: 8600, utilisationBp: 8300, bottleneck: true }, { workCentre: 'WC2', capacityMilli: 480000, oeeBp: 5000, availabilityBp: 9000, performanceBp: 6000, qualityBp: 9000, utilisationBp: 40 }], downtimePareto: [{ reason: 'BREAKDOWN', minutesMilli: 60000, cumulativeBp: 10000 }] };
  it('averages the OEE of the work centres that have capacity', () => {
    expect(plantOee(d)).toBe(6000);
    expect(plantOee({ workCentres: [{ capacityMilli: 0, oeeBp: 10000 }] })).toBeNull();
  });
  it('renders tiles and charts with a table alternative, and leaves a period without confirmations as a gap', () => {
    const trend = { buckets: [{ from: '2026-11-09', to: '2026-11-15', plantOeeBp: null, workCentres: [{ workCentre: 'WC1', oeeBp: 10000, confirmedMilli: 0 }] }, { from: '2026-11-16', to: '2026-11-22', plantOeeBp: 7000, workCentres: [{ workCentre: 'WC1', oeeBp: 7000, confirmedMilli: 40000 }] }] };
    const m = r(<OeeCharts d={d} trend={trend} />);
    expect(m).toContain('Plant OEE'); expect(m).toContain('Bottleneck'); expect(m).toContain('WC1'); expect(m).toContain('Downtime by reason'); expect(m).toContain('OEE trend'); expect(m).toContain('View as table');
  });
  it('is honest when there is nothing to chart', () => {
    const m = r(<OeeCharts d={{ workCentres: [], downtimePareto: [] }} trend={{ buckets: [] }} />);
    expect(m).toContain('No unplanned downtime'); expect(m).toContain('No trend for this period');
  });
});
