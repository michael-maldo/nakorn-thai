import ComboComponents from './ComboComponents.jsx';
import { money } from '../model/cartReducer';
import OrderItemOptions from './OrderItemOptions';

export default function CheckoutSummary({ line, historical = false, compact = false }) {
  if (line.comboId) return <div className="checkout-line-summary">
    <strong>{line.quantity} × {line.name}</strong>
    <ComboComponents components={line.components} quantity={line.quantity} />
    <p>Line total <strong>{money(line.unitPriceMinor * line.quantity)}</strong></p>
    {line.standardUnitPriceMinor > line.unitPriceMinor && <p>Combo savings {money((line.standardUnitPriceMinor - line.unitPriceMinor) * line.quantity)}</p>}
  </div>;
  return <div className="checkout-line-summary">
    <strong>{line.quantity} × {line.dishName} ({line.variationName})</strong>
    {line.collectionName && <p>{line.collectionName}</p>}
    <OrderItemOptions options={line.selectedOptions ?? []} />
    {!historical && !compact && <p>Base {money(line.basePriceMinor)} + options {money(line.selectedOptions.reduce((sum, option) => sum + option.priceDeltaMinor * option.quantity, 0))} = {money(line.unitPriceMinor)} per dish</p>}
    {historical && !compact && <p>{money(line.unitPriceMinor)} per dish</p>}
    <p>Line total: <strong>{money(line.unitPriceMinor * line.quantity)}</strong></p>
    {line.issue && <p role="alert" className="dish-unavailable">{line.issue} <a href="#/menu">Choose this dish again</a>, then remove this cart line.</p>}
  </div>;
}
