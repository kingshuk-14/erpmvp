/** Approval delegation: client-side checks (the server repeats them) and the state word of a delegation row. */
export const validateDelegation = ({ delegate, fromDate, toDate, docType }) => {
  const p = [];
  if (!delegate || !delegate.trim()) p.push('Name the substitute.');
  if (!fromDate || !toDate) p.push('Give both dates.');
  else if (toDate < fromDate) p.push('The last day must not be before the first day.');
  if (docType && docType.trim() && !/^[a-z][a-z0-9_]*\.[A-Z][A-Z0-9_]*$/.test(docType.trim())) p.push('Document type looks like hcm.LEAVEREQUEST, or leave it empty for all.');
  return p;
};

export const delegationState = (d, today) => {
  if (d.status !== 'ACTIVE') return 'Revoked';
  if (d.data.toDate < today) return 'Expired';
  if (d.data.fromDate > today) return 'Planned';
  return 'Active';
};
