import axiosInstance from './axiosInstance';

export interface PaymentConfig {
  enabled: boolean;
  keyId: string | null;
  inrPerUsd: number;
  minAmountInr: number;
  maxAmountInr: number;
}

export interface CreateOrderResponse {
  orderId: string;
  keyId: string;
  amountMinor: number;
  currency: string;
  creditAmount: number;
  creditCurrency: string;
  customerName: string;
  customerEmail: string;
}

export const getPaymentConfig = () => axiosInstance.get('/payments/config');
export const createPaymentOrder = (accountId: number, amountInr: number) =>
  axiosInstance.post('/payments/orders', { accountId, amountInr });
export const verifyPayment = (orderId: string, paymentId: string, signature: string) =>
  axiosInstance.post('/payments/verify', { orderId, paymentId, signature });
