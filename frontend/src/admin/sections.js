// [path, label, permission needed to see the section]
export const ADMIN_SECTIONS = [
  ['/admin/organisation', 'Organisation', 'org.unit.read'],
  ['/admin/users', 'Users & roles', 'iam.user.read'],
  ['/admin/security', 'Security policy', 'iam.policy.read'],
  ['/admin/ai', 'AI settings', 'ai.settings.read'],
  ['/admin/numbering', 'Number ranges', 'numbering.range.read'],
  ['/admin/masterdata', 'Master data', 'masterdata.business_partner.read'],
  ['/admin/finance', 'Finance setup', 'fi.company.read'],
  ['/admin/determination', 'Account determination', 'fi.determination.read'],
  ['/admin/modules', 'Module configuration', 'config.reference.read'],
  ['/admin/config-items', 'Configuration items', 'config.item.read'],
  ['/admin/chains', 'Approval chains', 'workflow.chain.read'],
  ['/admin/sod', 'Segregation of duties', 'iam.sod.read'],
  ['/admin/audit', 'Audit log', 'audit.event.read'],
  ['/admin/import', 'CSV import', 'masterdata.import.run'],
  ['/admin/migration', 'Data migration', 'migration.import.read'],
];

