import { describe, expect, it } from 'vitest';
import { pdfBlob } from '../pdfDownload.js';

describe('pdfBlob', () => {
  it('decodes the base64 envelope into a PDF blob', async () => {
    const b = pdfBlob({ base64: btoa('%PDF-1.4 hello'), filename: 'x.pdf' });
    expect(b.type).toBe('application/pdf');
    expect(b.size).toBe(14);
  });
});
