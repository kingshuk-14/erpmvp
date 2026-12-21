/** Saves text the server returned (CSV extracts) as a file in the browser. Nothing is sent anywhere. */
export function downloadText(filename, content, mediaType = 'text/csv') {
  const url = URL.createObjectURL(new Blob([content], { type: `${mediaType};charset=utf-8` }));
  const a = document.createElement('a');
  a.href = url; a.download = filename; a.click();
  URL.revokeObjectURL(url);
}
