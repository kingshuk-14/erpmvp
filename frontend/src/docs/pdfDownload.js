// Turns the { filename, base64 } envelope of a PDF endpoint into a browser download (invoice PDF, purchase-order PDF).
export function pdfBlob(r) {
  const bytes = Uint8Array.from(atob(r.base64), (c) => c.charCodeAt(0));
  return new Blob([bytes], { type: r.contentType || 'application/pdf' });
}

export function downloadPdf(r) {
  const url = URL.createObjectURL(pdfBlob(r));
  const a = document.createElement('a');
  a.href = url;
  a.download = r.filename || 'document.pdf';
  a.click();
  URL.revokeObjectURL(url);
}
