import axiosInstance from './axiosInstance';

// The backend wraps the list: { success, data: { accounts: [...] } }.
// Pages expect res.data.data to be the array itself, so unwrap it here once for every caller.
export const getMyAccounts = () =>
  axiosInstance.get('/accounts/me').then((res) => {
    const data = res?.data?.data;
    if (data && !Array.isArray(data) && Array.isArray(data.accounts)) {
      res.data.data = data.accounts;
    }
    return res;
  });
export const getAccountById = (id: number) => axiosInstance.get(`/accounts/${id}`);
export const getAccountTransactions = (id: number, page = 0, size = 20) =>
  axiosInstance.get(`/accounts/${id}/transactions?page=${page}&size=${size}`);
