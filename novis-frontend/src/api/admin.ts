import axiosInstance from './axiosInstance';

export const getPendingKyc = () => axiosInstance.get('/admin/kyc/pending');
export const reviewKyc = (id: number, data: { action: string; rejectionReason?: string }) => axiosInstance.post(`/admin/kyc/${id}/review`, data);
export const getFraudFlags = () => axiosInstance.get('/admin/fraud/flags');
export const resolveFlag = (id: number, data: { action: string; reviewNote?: string }) => axiosInstance.post(`/admin/fraud/flags/${id}/resolve`, data);
export const getReconciliation = () => axiosInstance.get('/admin/reconciliation');
export const getAuditLogs = (page = 0) => axiosInstance.get(`/admin/audit-logs?page=${page}&size=50`);
export interface AdminTxFilters {
  q?: string;
  status?: string;
  type?: string;
  from?: string; // yyyy-mm-dd
  to?: string;   // yyyy-mm-dd
  minAmount?: string;
  page?: number;
  size?: number;
}
export const getAdminTransactions = (filters: AdminTxFilters) => {
  const params: Record<string, string | number> = {};
  Object.entries(filters).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '' && v !== 'ALL') params[k] = v as string | number;
  });
  return axiosInstance.get('/admin/transactions', { params });
};
export const getAdminTransactionSummary = () => axiosInstance.get('/admin/transactions/summary');
