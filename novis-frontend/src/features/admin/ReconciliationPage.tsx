import { useState } from 'react';
import { getReconciliation } from '../../api/admin';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '../../components/Table';
import { Button } from '../../components/Button';
import { Alert } from '../../components/Alert';
import { CheckCircle2, XCircle, AlertTriangle } from 'lucide-react';

interface AccountResult {
  accountId: number;
  accountNumber: string;
  ownerEmail: string | null;
  status: string | null;
  entryCount: number;
  ledgerBalance: number;
  recordedBalance: number;
  consistent: boolean;
  issues: string[];
}

interface Issue {
  severity: 'CRITICAL' | 'WARNING';
  check: string;
  reference: string;
  detail: string;
}

interface Report {
  generatedAt: string;
  passed: boolean;
  accountsChecked: number;
  transactionsChecked: number;
  ledgerEntriesChecked: number;
  totalDeposits: number;
  totalCustomerBalances: number;
  accounts: AccountResult[];
  issues: Issue[];
}

const money = (v: number | null | undefined) =>
  `$${Number(v ?? 0).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;

const Stat = ({ label, value }: { label: string; value: string | number }) => (
  <div className="bg-white rounded-xl border border-slate-200 p-4">
    <p className="text-xs font-medium uppercase tracking-wider text-slate-500">{label}</p>
    <p className="text-xl font-semibold text-slate-900 mt-1">{value}</p>
  </div>
);

export const ReconciliationPage = () => {
  const [report, setReport] = useState<Report | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const runReconciliation = async () => {
    setLoading(true);
    setError('');
    try {
      const res = await getReconciliation();
      setReport(res.data.data);
    } catch (err: any) {
      setError(err.response?.data?.message || 'Failed to run reconciliation');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="space-y-6">
      <div className="flex justify-between items-start gap-4 flex-wrap">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">Ledger Reconciliation</h1>
          <p className="text-slate-500 mt-1 text-sm max-w-2xl">
            Replays every ledger entry, checks each transaction is posted correctly (one debit and one credit per
            transfer, nothing posted for held or failed ones), and confirms customer balances add up to the money
            deposited. Also runs automatically every night at 02:00.
          </p>
        </div>
        <Button onClick={runReconciliation} disabled={loading}>
          {loading ? 'Running…' : 'Run Reconciliation Now'}
        </Button>
      </div>

      {error && <Alert variant="danger">{error}</Alert>}

      {!report && !loading && !error && (
        <div className="bg-white rounded-xl border border-slate-200 p-8 text-center text-slate-500">
          Run reconciliation to check the ledger.
        </div>
      )}

      {report && (
        <>
          {report.passed ? (
            <div className="flex items-center gap-3 rounded-xl border border-green-200 bg-green-50 p-4 text-green-800">
              <CheckCircle2 className="w-6 h-6 shrink-0" />
              <div>
                <p className="font-semibold">Ledger reconciled: no discrepancies</p>
                <p className="text-sm">Checked at {new Date(report.generatedAt).toLocaleString()}</p>
              </div>
            </div>
          ) : (
            <div className="flex items-center gap-3 rounded-xl border border-red-200 bg-red-50 p-4 text-red-800">
              <XCircle className="w-6 h-6 shrink-0" />
              <div>
                <p className="font-semibold">{report.issues.length} discrepanc{report.issues.length === 1 ? 'y' : 'ies'} found</p>
                <p className="text-sm">Checked at {new Date(report.generatedAt).toLocaleString()}. Details below.</p>
              </div>
            </div>
          )}

          <div className="grid grid-cols-2 lg:grid-cols-5 gap-4">
            <Stat label="Accounts" value={report.accountsChecked} />
            <Stat label="Transactions" value={report.transactionsChecked} />
            <Stat label="Ledger entries" value={report.ledgerEntriesChecked} />
            <Stat label="Total deposited" value={money(report.totalDeposits)} />
            <Stat label="Customer balances" value={money(report.totalCustomerBalances)} />
          </div>

          {report.issues.length > 0 && (
            <div className="bg-white rounded-xl shadow-sm border border-slate-200">
              <h2 className="text-base font-semibold text-slate-900 px-6 pt-5 pb-3">Issues</h2>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>Severity</TableHead>
                    <TableHead>Check</TableHead>
                    <TableHead>Where</TableHead>
                    <TableHead>Detail</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {report.issues.map((i, idx) => (
                    <TableRow key={idx}>
                      <TableCell>
                        <span className={`inline-flex items-center gap-1 text-xs font-semibold px-2 py-0.5 rounded-full ${i.severity === 'CRITICAL' ? 'bg-red-100 text-red-800' : 'bg-amber-100 text-amber-800'}`}>
                          <AlertTriangle className="w-3 h-3" /> {i.severity}
                        </span>
                      </TableCell>
                      <TableCell>{i.check}</TableCell>
                      <TableCell className="font-mono text-sm">{i.reference}</TableCell>
                      <TableCell className="text-sm">{i.detail}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </div>
          )}

          <div className="bg-white rounded-xl shadow-sm border border-slate-200">
            <h2 className="text-base font-semibold text-slate-900 px-6 pt-5 pb-3">Accounts</h2>
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Account</TableHead>
                  <TableHead>Owner</TableHead>
                  <TableHead>Entries</TableHead>
                  <TableHead>Ledger balance</TableHead>
                  <TableHead>Recorded balance</TableHead>
                  <TableHead>Result</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {report.accounts.map((a) => (
                  <TableRow key={a.accountId}>
                    <TableCell className="font-mono">{a.accountNumber}</TableCell>
                    <TableCell className="text-sm">{a.ownerEmail ?? '—'}</TableCell>
                    <TableCell>{a.entryCount}</TableCell>
                    <TableCell>{money(a.ledgerBalance)}</TableCell>
                    <TableCell>{money(a.recordedBalance)}</TableCell>
                    <TableCell>
                      {a.consistent ? (
                        <span className="flex items-center text-green-600"><CheckCircle2 className="w-5 h-5 mr-1" /> Consistent</span>
                      ) : (
                        <span className="flex items-start text-red-600" title={a.issues.join('\n')}>
                          <XCircle className="w-5 h-5 mr-1 shrink-0" /> {a.issues[0]}
                        </span>
                      )}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        </>
      )}
    </div>
  );
};
