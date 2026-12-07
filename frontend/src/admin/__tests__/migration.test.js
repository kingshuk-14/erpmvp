import { describe, it, expect } from 'vitest';
import { autoMap, batchActions, countsLine, csvHeaders, groupImporters, mappingBody, missingRequired } from '../migrationLogic.js';

const cols = [{ name: 'legacyId', label: 'Legacy id', required: true }, { name: 'name', label: 'Name', required: true }, { name: 'email', label: 'Email', required: false }];

describe('csv headers', () => {
  it('reads quotes, BOM and both separators', () => {
    expect(csvHeaders('﻿legacyId,"Name, full",email\n1,2,3')).toEqual(['legacyId', 'Name, full', 'email']);
    expect(csvHeaders('a;b;c\r\n1;2;3')).toEqual(['a', 'b', 'c']);
    expect(csvHeaders('')).toEqual([]);
  });
});

describe('column mapping', () => {
  it('matches by name or label ignoring case and punctuation, leaves the rest unmapped', () => {
    const m = autoMap(cols, ['Legacy ID', 'NAME', 'Phone']);
    expect(m).toEqual({ legacyId: 'Legacy ID', name: 'NAME', email: '' });
    expect(missingRequired(cols, m)).toEqual([]);
    expect(missingRequired(cols, { ...m, name: '' })).toEqual(['Name']);
    expect(mappingBody(m)).toEqual({ legacyId: 'Legacy ID', name: 'NAME' });
  });
});

describe('batch actions', () => {
  const rev = { rollback: 'REVERSE' }, none = { rollback: 'NONE' };
  it('commit only a clean READY batch', () => {
    expect(batchActions({ status: 'READY', invalid: 0, valid: 3 }, rev).canCommit).toBe(true);
    expect(batchActions({ status: 'STAGED', invalid: 1, valid: 2 }, rev).canCommit).toBe(false);
    expect(batchActions({ status: 'READY', invalid: 0, valid: 0 }, rev).canCommit).toBe(false);
    expect(batchActions({ status: 'PARTIAL', invalid: 0, valid: 2 }, rev).canCommit).toBe(true);
  });
  it('rollback depends on the importer', () => {
    expect(batchActions({ status: 'COMMITTED' }, rev).canRollback).toBe(true);
    expect(batchActions({ status: 'COMMITTED' }, none)).toMatchObject({ canRollback: false, rollbackBlocked: true });
    expect(batchActions({ status: 'ROLLED_BACK' }, rev).canRollback).toBe(false);
  });
});

describe('summaries', () => {
  it('counts line and importer grouping in load order', () => {
    expect(countsLine({ total: 5, valid: 3, invalid: 2, duplicate: 0, committed: 0 })).toBe('5 rows · 3 valid · 2 invalid');
    expect(countsLine({ total: 5, valid: 0, invalid: 0, duplicate: 2, committed: 3 })).toContain('2 already imported');
    const g = groupImporters([{ code: 'B', module: 'fi', order: 70 }, { code: 'A', module: 'org', order: 10 }, { code: 'C', module: 'fi', order: 40 }]);
    expect(g.map(([m, l]) => [m, l.map((i) => i.code)])).toEqual([['org', ['A']], ['fi', ['C', 'B']]]);
  });
});
