import { money } from '../model/cartReducer.js';

export default function FinancialSummary({ totalMinor, financialSnapshot }) {
  const base = financialSnapshot?.baseTotalMinor ?? totalMinor;
  const rate = financialSnapshot?.holidaySurchargePercentage;
  return <div className="financial-summary">
    <p><span>Subtotal</span><span>{money(base)}</span></p>
    {Number.isFinite(rate) && rate > 0 && <p>
      <span>{financialSnapshot.holidayName || 'Holiday'} surcharge ({rate.toFixed(2)}%)</span>
      <span>{money(financialSnapshot.holidaySurchargeMinor)}</span>
    </p>}
    <p className="checkout-total"><span>Total <small>AUD</small></span><strong>{money(totalMinor)}</strong></p>
  </div>;
}
