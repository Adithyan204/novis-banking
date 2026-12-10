import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { getMyAccounts } from '../../api/accounts';
import { createPaymentOrder, getPaymentConfig, verifyPayment, PaymentConfig, CreateOrderResponse } from '../../api/payments';
import { useAuth } from '../../hooks/useAuth';
import { Account } from '../../types';
import { Alert } from '../../components/Alert';
import { Button } from '../../components/Button';

declare global {
  interface Window {
    Razorpay?: any;
  }
}

const CHECKOUT_SRC = 'https://checkout.razorpay.com/v1/checkout.js';
const QUICK_AMOUNTS = [500, 1000, 5000, 10000];

/** Loads Razorpay Checkout once. Resolves false if the script can't be loaded. */
const loadCheckout = (): Promise<boolean> =>
  new Promise((resolve) => {
    if (window.Razorpay) return resolve(true);
    const existing = document.querySelector(`script[src="${CHECKOUT_SRC}"]`);
    const script = (existing as HTMLScriptElement) || document.createElement('script');
    script.src = CHECKOUT_SRC;
    script.onload = () => resolve(true);
    script.onerror = () => resolve(false);
    if (!existing) document.body.appendChild(script);
  });

export const AddMoneyPage = () => {
  const { user } = useAuth();
  const [config, setConfig] = useState<PaymentConfig | null>(null);
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [accountId, setAccountId] = useState<number | null>(null);
  const [amount, setAmount] = useState('1000');
  const [loading, setLoading] = useState(true);
  const [paying, setPaying] = useState(false);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState('');

  useEffect(() => {
    Promise.all([getPaymentConfig(), getMyAccounts()])
      .then(([cfg, acc]) => {
        setConfig(cfg.data.data);
        const list: Account[] = Array.isArray(acc.data.data) ? acc.data.data : [];
        setAccounts(list);
        if (list.length > 0) setAccountId(list[0].id);
      })
      .catch(() => setError('Could not load payment settings. Please try again.'))
      .finally(() => setLoading(false));
  }, []);

  const amountNum = Number(amount) || 0;
  const selected = accounts.find((a) => a.id === accountId);
  const rate = config?.inrPerUsd ?? 83.5;
  const creditPreview =
    selected?.currency === 'INR' ? amountNum : Math.floor((amountNum / rate) * 100) / 100;

  const handlePay = async () => {
    setError('');
    setSuccess('');
    if (!config || !accountId) return;
    if (amountNum < config.minAmountInr || amountNum > config.maxAmountInr) {
      setError(`Enter an amount between ₹${config.minAmountInr} and ₹${config.maxAmountInr}.`);
      return;
    }

    setPaying(true);
    try {
      const loaded = await loadCheckout();
      if (!loaded) {
        setError('Could not load Razorpay Checkout. Check your connection and try again.');
        setPaying(false);
        return;
      }

      const res = await createPaymentOrder(accountId, amountNum);
      const order: CreateOrderResponse = res.data.data;

      const checkout = new window.Razorpay({
        key: order.keyId,
        order_id: order.orderId,
        amount: order.amountMinor,
        currency: order.currency,
        name: 'Novis',
        description: 'Add money (test mode)',
        prefill: { name: order.customerName, email: order.customerEmail },
        theme: { color: '#4f46e5' },
        handler: async (response: any) => {
          try {
            const result = await verifyPayment(
              response.razorpay_order_id,
              response.razorpay_payment_id,
              response.razorpay_signature,
            );
            const r = result.data.data;
            setSuccess(`Payment received. ${Number(r.creditAmount).toFixed(2)} ${r.creditCurrency} has been added to your account.`);
          } catch (err: any) {
            setError(err.response?.data?.message || 'Payment went through but could not be confirmed. It will be credited automatically shortly.');
          } finally {
            setPaying(false);
          }
        },
        modal: {
          ondismiss: () => setPaying(false),
        },
      });
      checkout.on('payment.failed', (resp: any) => {
        setError(resp?.error?.description || 'Payment failed. No money was added.');
        setPaying(false);
      });
      checkout.open();
    } catch (err: any) {
      setError(err.response?.data?.message || 'Could not start the payment. Please try again.');
      setPaying(false);
    }
  };

  if (loading) {
    return (
      <div className="flex items-center justify-center h-64">
        <div className="animate-spin rounded-full h-10 w-10 border-b-2 border-indigo-600" />
      </div>
    );
  }

  return (
    <div className="max-w-xl space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-slate-900">Add money</h1>
        <p className="text-slate-500 mt-1">Top up your account with UPI, card or netbanking through Razorpay.</p>
      </div>

      <Alert variant="warning">
        <strong>Test mode:</strong> no real money is charged. Use Razorpay's test card, UPI ID or netbanking option at checkout.
      </Alert>

      {config && !config.enabled && (
        <Alert variant="info">Add money is not switched on for this server yet.</Alert>
      )}

      {user?.kycStatus !== 'VERIFIED' && (
        <Alert variant="warning">
          Complete KYC verification before adding money. <Link to="/kyc" className="underline font-medium">Upload documents →</Link>
        </Alert>
      )}

      {error && <Alert variant="danger">{error}</Alert>}
      {success && (
        <Alert variant="success">
          {success} <Link to="/dashboard" className="underline font-medium">Back to dashboard →</Link>
        </Alert>
      )}

      <div className="bg-white rounded-xl border border-slate-200 p-6 space-y-5">
        <div>
          <label className="block text-sm font-medium text-slate-700 mb-1">To account</label>
          <select
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            value={accountId ?? ''}
            onChange={(e) => setAccountId(Number(e.target.value))}
          >
            {accounts.map((a) => (
              <option key={a.id} value={a.id}>
                {a.accountType} ••••{a.accountNumber?.slice(-4)} ({(a.balance ?? 0).toFixed(2)} {a.currency})
              </option>
            ))}
          </select>
        </div>

        <div>
          <label className="block text-sm font-medium text-slate-700 mb-1">Amount (₹)</label>
          <input
            type="number"
            min={config?.minAmountInr ?? 10}
            max={config?.maxAmountInr ?? 100000}
            step="1"
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
            value={amount}
            onChange={(e) => setAmount(e.target.value)}
          />
          <div className="flex gap-2 mt-2">
            {QUICK_AMOUNTS.map((q) => (
              <button
                key={q}
                type="button"
                onClick={() => setAmount(String(q))}
                className="px-3 py-1 rounded-full border border-slate-300 text-sm text-slate-700 hover:bg-slate-50"
              >
                ₹{q.toLocaleString('en-IN')}
              </button>
            ))}
          </div>
        </div>

        {selected && amountNum > 0 && (
          <div className="rounded-lg bg-slate-50 p-4 text-sm text-slate-700">
            You pay <strong>₹{amountNum.toLocaleString('en-IN')}</strong>, and{' '}
            <strong>{creditPreview.toFixed(2)} {selected.currency}</strong> is credited
            {selected.currency !== 'INR' && <> (rate ₹{rate} = 1 {selected.currency})</>}.
          </div>
        )}

        <Button
          className="w-full"
          onClick={handlePay}
          disabled={paying || !config?.enabled || user?.kycStatus !== 'VERIFIED' || !accountId}
        >
          {paying ? 'Processing…' : `Pay ₹${amountNum.toLocaleString('en-IN')}`}
        </Button>
      </div>
    </div>
  );
};
