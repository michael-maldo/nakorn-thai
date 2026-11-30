import { fetchWithIdentity } from '../../identity/api/identityApi.js';

async function request(path, options) {
  const response = await fetchWithIdentity(`/api/orders${path}`, {
    ...options, credentials: 'same-origin', cache: 'no-store',
  });
  const detail = await response.json().catch(() => null);
  if (!response.ok) {
    const error = new Error(response.status === 403 ? 'Your security token expired. Please try again.'
      : detail?.message || 'The ordering service is unavailable. Please try again.');
    error.status = response.status;
    error.code = detail?.code;
    throw error;
  }
  if (!detail) throw new Error('The ordering service returned an invalid response.');
  return detail;
}

async function write(path, payload, signal) {
  const csrf = await request('/csrf', { signal });
  signal?.throwIfAborted();
  return request(path, {
    method: 'POST', signal, body: JSON.stringify(payload),
    headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
  });
}

export function submitOrder(payload) {
  return write('', payload);
}

export async function quoteOrder(items, signal) {
  const result = await write('/quote', { items }, signal);
  const snapshot = result.financialSnapshot;
  const signed = typeof result.quotationToken === 'string' && result.quotationToken.length > 0;
  const requestedCombos = items.filter(line => line.comboId);
  if (requestedCombos.length && (!signed || !Array.isArray(result.comboLines)
    || result.comboLines.length !== requestedCombos.length
    || requestedCombos.some(line => !result.comboLines.some(quoted => quoted.comboId === line.comboId
      && quoted.quantity === line.quantity && Array.isArray(quoted.components) && quoted.components.length)))) {
    throw new Error('The ordering service returned an invalid Combo Meals quotation.');
  }
  if (result.currency !== 'AUD' || !Number.isFinite(Date.parse(result.expiresAt))
    || ![result.totalMinor, snapshot?.baseTotalMinor, snapshot?.holidaySurchargeMinor]
      .every(amount => Number.isSafeInteger(amount) && amount >= 0)
    || (!signed && (result.quotationToken !== null || snapshot.holidaySurchargeMinor !== 0
      || snapshot.baseTotalMinor !== result.totalMinor || snapshot.holidaySurchargePercentage !== 0))) {
    throw new Error('The ordering service returned an invalid quotation.');
  }
  return result;
}
