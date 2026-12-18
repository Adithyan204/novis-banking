import { useCallback, useEffect, useState } from 'react';
import { getAdminTransactions, getAdminTransactionSummary, AdminTxFilters } from '../../api/admin';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '../../components/Table';
import { Button } from '../../components/Button';
import { Alert } from '../../components/Alert';
import { ArrowRight, Download, Search } from 'lucide-react';

interface Party { accountId: number; accountNumber: string; name: string | null; email: string | null; }
interface Row {
  id: number;
  type: 'TRANSFER' | 'DEPOSIT';
  source: string;
  status: string;
  amount: number;
  currency: string;
  description: string | null;
  from: Party | null;
  to: Party | null;
  initiatedBy: string | null;
  ipAddress: string | null;
  createdAt: string;
  completedAt: string | null;
  fraudRules: string[];
}
interface Summary {
  totalTransactions: number;
  completed: number;
  flagged: number;
  failed: number;
  pending: number;
  completedTransferVolume: number;
  completedDepositVolume: number;
  transfersLast24h: number;
  transferVolumeLast24h: number;
}

const STATUS_STYLES: Record<string, string> = {
  COMPLETED: 'bg-green-100 text-green-800',
  FLAGGED: 'bg-red-100 text-red-800',
  FAILED: 'bg-slate-200 text-slate-700',
  PENDING: 'bg-amber-100 text-amber-800',
};

const money = (v: number | null | undefined, currency = 'USD') =>
  `${currency === 'USD' ? '$' : ''}${Number(v ?? 0).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}${currency !== 'USD' ? ' ' + currency : ''}`;

const when = (iso: string | null) => (iso ? new Date(iso + (iso.endsWith('Z') ? '' : 'Z')).toLocaleString() : '—');

const PartyCell = ({ p, fallback }: { p: Party | null; fallback: string }) =>
  p ? (
    <div>
      <p className="font-medium text-slate-900">{p.name ?? p.email}</p>
      <p className="text-xs text-slate-500 font-mono">{p.accountNumber}</p>
    </div>
  ) : (
    <p className="text-slate-500 italic">{fallback}</p>
  );

const Stat = ({ label, value, sub }: { label: string; value: string | number; sub?: string }) => (
  <div className="bg-white rounded-xl border border-slate-200 p-4">
    <p className="text-xs font-medium uppercase tracking-wider text-slate-500">{label}</p>
    <p className="text-xl font-semibold text-slate-900 mt-1">{value}</p>
    {sub && <p className="text-xs text-slate-500 mt-1">{sub}</p>}
  </div>
);

const csvCell = (v: unknown) => {
  const s = v === null || v === undefined ? '' : String(v);
  return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
};

const EMPTY: AdminTxFilters = { q: '', status: 'ALL', type: 'ALL', from: '', to: '', minAmount: '' };
const PAGE_SIZE = 25;

export const AllTransactionsPage = () => {
  const [draft, setDraft] = useState<AdminTxFilters>(EMPTY);
  const [filters, setFilters] = useState<AdminTxFilters>(EMPTY);
  const [page, setPage] = useState(0);
  const [rows, setRows] = useState<Row[]>([]);
  const [total, setTotal] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [summary, setSummary] = useState<Summary | null>(null);
  const [loading, setLoading] = useState(true);
  const [exporting, setExporting] = useState(false);
  const [error, setError] = useState('');

  const load = useCallback(() => {
    setLoading(true);
    setError('');
    getAdminTransactions({ ...filters, page, size: PAGE_SIZE })
      .then((res) => {
        const d = res.data.data;
        setRows(d.content ?? []);
        setTotal(d.totalElements ?? 0);
        setTotalPages(d.totalPages ?? 0);
      })
      .catch((err) => setError(err.response?.data?.message || 'Could not load transactions'))
      .finally(() => setLoading(false));
  }, [filters, page]);

  useEffect(() => { load(); }, [load]);
  useEffect(() => {
    getAdminTransactionSummary().then((res) => setSummary(res.data.data)).catch(() => {});
  }, []);

  const apply = (e?: React.FormEvent) => {
    e?.preventDefault();
    setPage(0);
    setFilters({ ...draft });
  };
  const reset = () => {
    setDraft(EMPTY);
    setPage(0);
    setFilters(EMPTY);
  };

  const exportCsv = async () => {
    setExporting(true);
    try {
      const res = await getAdminTransactions({ ...filters, page: 0, size: 1000 });
      const data: Row[] = res.data.data.content ?? [];
      const header = ['ID', 'Created', 'Completed', 'Type', 'Source', 'Status', 'Amount', 'Currency',
        'From name', 'From email', 'From account', 'To name', 'To email', 'To account',
        'Description', 'Fraud rules', 'Initiated by', 'IP address'];
      const lines = data.map((r) => [
        r.id, r.createdAt, r.completedAt, r.type, r.source, r.status, r.amount, r.currency,
        r.from?.name, r.from?.email, r.from?.accountNumber, r.to?.name, r.to?.email, r.to?.accountNumber,
        r.description, r.fraudRules.join('; '), r.initiatedBy, r.ipAddress,
      ].map(csvCell).join(','));
      const blob = new Blob([[header.join(','), ...lines].join('\n')], { type: 'text/csv' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `novis-transactions-${new Date().toISOString().slice(0, 10)}.csv`;
      a.click();
      URL.revokeObjectURL(url);
    } catch (err: any) {
      setError(err.response?.data?.message || 'Export failed');
    } finally {
      setExporting(false);
    }
  };

  const input = 'rounded-md border border-slate-300 px-3 py-2 text-sm bg-white';

  return (
    <div className="space-y-6">
      <div className="flex justify-between items-start gap-4 flex-wrap">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">All Transactions</h1>
          <p className="text-slate-500 mt-1 text-sm">Every transfer and deposit across the bank: who sent what to whom.</p>
        </div>
        <Button onClick={exportCsv} disabled={exporting || total === 0}>
          <Download className="w-4 h-4 mr-2 inline" />
          {exporting ? 'Exporting…' : 'Export CSV'}
        </Button>
      </div>

      {summary && (
        <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
          <Stat label="Transactions" value={summary.totalTransactions}
                sub={`${summary.completed} completed · ${summary.flagged} flagged · ${summary.failed} failed`} />
          <Stat label="Transfer volume" value={money(summary.completedTransferVolume)} sub="Completed transfers, all time" />
          <Stat label="Last 24 hours" value={summary.transfersLast24h}
                sub={`${money(summary.transferVolumeLast24h)} transferred`} />
          <Stat label="Money deposited" value={money(summary.completedDepositVolume)} sub="Welcome deposits + Add Money" />
        </div>
      )}

      <form onSubmit={apply} className="bg-white rounded-xl border border-slate-200 p-4 grid grid-cols-1 md:grid-cols-6 gap-3 items-end">
        <div className="md:col-span-2">
          <label className="block text-xs font-medium text-slate-600 mb-1">Search</label>
          <div className="relative">
            <Search className="w-4 h-4 absolute left-3 top-2.5 text-slate-400" />
            <input className={`${input} w-full pl-9`} placeholder="Name, email, account no., description or ID"
                   value={draft.q} onChange={(e) => setDraft({ ...draft, q: e.target.value })} />
          </div>
        </div>
        <div>
          <label className="block text-xs font-medium text-slate-600 mb-1">Status</label>
          <select className={`${input} w-full`} value={draft.status} onChange={(e) => setDraft({ ...draft, status: e.target.value })}>
            <option value="ALL">All</option>
            <option value="COMPLETED">Completed</option>
            <option value="FLAGGED">Flagged</option>
            <option value="FAILED">Failed</option>
            <option value="PENDING">Pending</option>
          </select>
        </div>
        <div>
          <label className="block text-xs font-medium text-slate-600 mb-1">Type</label>
          <select className={`${input} w-full`} value={draft.type} onChange={(e) => setDraft({ ...draft, type: e.target.value })}>
            <option value="ALL">All</option>
            <option value="TRANSFER">Transfers</option>
            <option value="DEPOSIT">Deposits</option>
          </select>
        </div>
        <div>
          <label className="block text-xs font-medium text-slate-600 mb-1">From date</label>
          <input type="date" className={`${input} w-full`} value={draft.from} onChange={(e) => setDraft({ ...draft, from: e.target.value })} />
        </div>
        <div>
          <label className="block text-xs font-medium text-slate-600 mb-1">To date</label>
          <input type="date" className={`${input} w-full`} value={draft.to} onChange={(e) => setDraft({ ...draft, to: e.target.value })} />
        </div>
        <div>
          <label className="block text-xs font-medium text-slate-600 mb-1">Min amount ($)</label>
          <input type="number" min="0" className={`${input} w-full`} value={draft.minAmount}
                 onChange={(e) => setDraft({ ...draft, minAmount: e.target.value })} />
        </div>
        <div className="md:col-span-5 flex gap-2 md:justify-end">
          <Button type="submit">Apply filters</Button>
          <button type="button" onClick={reset} className="px-4 py-2 text-sm rounded-md border border-slate-300 text-slate-700 hover:bg-slate-50">
            Reset
          </button>
        </div>
      </form>

      {error && <Alert variant="danger">{error}</Alert>}

      <div className="bg-white rounded-xl shadow-sm border border-slate-200">
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>When</TableHead>
              <TableHead>ID</TableHead>
              <TableHead>From</TableHead>
              <TableHead></TableHead>
              <TableHead>To</TableHead>
              <TableHead>Amount</TableHead>
              <TableHead>Status</TableHead>
              <TableHead>Details</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {loading && (
              <TableRow><TableCell colSpan={8} className="text-center text-slate-500 py-8">Loading…</TableCell></TableRow>
            )}
            {!loading && rows.length === 0 && (
              <TableRow><TableCell colSpan={8} className="text-center text-slate-500 py-8">No transactions match these filters.</TableCell></TableRow>
            )}
            {!loading && rows.map((r) => (
              <TableRow key={r.id}>
                <TableCell className="whitespace-nowrap text-sm">{when(r.createdAt)}</TableCell>
                <TableCell className="font-mono text-sm">#{r.id}</TableCell>
                <TableCell><PartyCell p={r.from} fallback={r.source} /></TableCell>
                <TableCell><ArrowRight className="w-4 h-4 text-slate-400" /></TableCell>
                <TableCell><PartyCell p={r.to} fallback="—" /></TableCell>
                <TableCell className="whitespace-nowrap font-semibold">{money(r.amount, r.currency)}</TableCell>
                <TableCell>
                  <span className={`text-xs font-semibold px-2 py-0.5 rounded-full ${STATUS_STYLES[r.status] ?? 'bg-slate-100 text-slate-700'}`}>
                    {r.status}
                  </span>
                </TableCell>
                <TableCell className="text-sm max-w-xs">
                  {r.description && <p className="text-slate-700">{r.description}</p>}
                  {r.type === 'DEPOSIT' && <p className="text-xs text-slate-500">{r.source}</p>}
                  {r.fraudRules.length > 0 && (
                    <p className="text-xs text-red-700 mt-1">Fraud rules: {r.fraudRules.join(', ')}</p>
                  )}
                  {r.initiatedBy && r.type === 'TRANSFER' && (
                    <p className="text-xs text-slate-400 mt-1">By {r.initiatedBy}{r.ipAddress ? ` · ${r.ipAddress}` : ''}</p>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
        <div className="flex items-center justify-between px-6 py-4 text-sm text-slate-600">
          <span>{total} transaction{total === 1 ? '' : 's'}{totalPages > 1 ? ` · page ${page + 1} of ${totalPages}` : ''}</span>
          <div className="flex gap-2">
            <button className="px-3 py-1 rounded-md border border-slate-300 disabled:opacity-40" disabled={page === 0 || loading}
                    onClick={() => setPage((p) => p - 1)}>Previous</button>
            <button className="px-3 py-1 rounded-md border border-slate-300 disabled:opacity-40" disabled={page + 1 >= totalPages || loading}
                    onClick={() => setPage((p) => p + 1)}>Next</button>
          </div>
        </div>
      </div>
    </div>
  );
};
