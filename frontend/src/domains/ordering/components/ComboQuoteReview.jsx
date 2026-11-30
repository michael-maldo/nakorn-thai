import { money } from '../model/cartReducer.js';
import ComboComponents from './ComboComponents.jsx';

export default function ComboQuoteReview({ changes, onReview, onRemove }) {
  if (!changes.length) return null;
  return <section aria-label="Changes to Combo Meals">
    <h3>Your Combo Meals have changed</h3>
    {changes.map(({ previous, updated }) => <div key={previous.comboId}>
      <h4>{previous.name}</h4>
      <p>Previous price {money(previous.unitPriceMinor)} · Updated price {money(updated.unitPriceMinor)} per combo</p>
      {previous.standardUnitPriceMinor !== updated.standardUnitPriceMinor &&
        <p>Previous standard value {money(previous.standardUnitPriceMinor)} · Updated standard value {money(updated.standardUnitPriceMinor)}</p>}
      <p>Updated contents for {updated.name}</p>
      <ComboComponents components={updated.components} quantity={updated.quantity} />
      <button type="button" onClick={() => onRemove(previous.key)}>Remove {previous.name}</button>
    </div>)}
    <button type="button" className="button button-outline" onClick={onReview}>Accept updated Combo Meals</button>
  </section>;
}
