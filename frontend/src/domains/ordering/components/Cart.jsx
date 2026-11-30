import { acceptComboChanges } from '../model/cartModel.js';
import ComboQuoteReview from './ComboQuoteReview.jsx';
import { useEffect, useState } from 'react';
import { useCart } from '../model/CartContext';
import { cartTotal, money } from '../model/cartReducer';
import FinancialSummary from './FinancialSummary.jsx';
import useCartQuotation from '../hooks/useCartQuotation.js';
import CheckoutSummary from './CheckoutSummary';

function QuantityInput({ quantity, onCommit }) {
  const [value, setValue] = useState(String(quantity));

  useEffect(() => {
    setValue(String(quantity));
  }, [quantity]);

  function commit(nextValue = value) {
    const parsed = Math.trunc(Number(nextValue));

    const finalValue = Number.isFinite(parsed)
      ? Math.max(1, Math.min(20, parsed))
      : 1;

    setValue(String(finalValue));
    onCommit(finalValue);
  }

  function decrement() {
    const current = Math.max(1, Number(value) || 1);
    commit(current - 1);
  }

  function increment() {
    const current = Math.max(1, Number(value) || 1);
    commit(current + 1);
  }

  return (
    <div className="quantity-control">
      <button
        type="button"
        className="quantity-button"
        onClick={decrement}
        aria-label="Decrease quantity"
      >
        −
      </button>

      <input
        className="quantity-input"
        type="number"
        min="1"
        max="20"
        inputMode="numeric"
        value={value}
        onChange={(event) => {
          const next = event.target.value;

          if (next === '' || /^\d+$/.test(next)) {
            setValue(next);
          }
        }}
        onBlur={() => commit()}
        onKeyDown={(event) => {
          if (event.key === 'Enter') {
            event.currentTarget.blur();
          }
        }}
      />

      <button
        type="button"
        className="quantity-button"
        onClick={increment}
        aria-label="Increase quantity"
      >
        +
      </button>
    </div>
  );
}



export default function Cart({ checkoutEnabled = true, open = true, full = false }) {
  const { cart, dispatch } = useCart();
  const { quotation, quoteError, refreshQuotation, changes } = useCartQuotation(cart, checkoutEnabled && open);
  const [expired, setExpired] = useState(null);
  useEffect(() => {
    if (!quotation) return;
    const timer = setTimeout(() => setExpired(quotation), Math.max(0, Date.parse(quotation.expiresAt) - Date.now()));
    return () => clearTimeout(timer);
  }, [quotation]);
  const currentQuote = quotation && expired !== quotation ? quotation : null;
  const hasCombos = cart.some(line => line.comboId);
  const canCheckout = checkoutEnabled && (!hasCombos || (currentQuote?.quotationToken && !changes.length));
  return <section className="order-panel" aria-label="Your pickup order">
    {!full && <h2>Your pickup order</h2>}
    {!cart.length ? <p>Your cart is empty. Add a dish to get started.</p> :
      <div className={full ? 'checkout-layout' : undefined}>
        <div>
          {cart.map(line => <div className="cart-line" key={line.key}>
            <CheckoutSummary line={line} />
            <label>Quantity for {line.dishName}
              <QuantityInput quantity={line.quantity} onCommit={quantity =>
                dispatch({ type: 'quantity', id: line.key, quantity })} />
            </label>
            {!line.comboId && <strong>{money(line.unitPriceMinor * line.quantity)}</strong>}
            <button type="button" aria-label={`Remove ${line.dishName}`}
              onClick={() => dispatch({ type: 'remove', id: line.key })}>Remove</button>
          </div>)}
        </div>
        <div>
          <ComboQuoteReview changes={changes}
            onReview={() => dispatch({ type: 'replace', lines: acceptComboChanges(cart, changes) })}
            onRemove={id => dispatch({ type: 'remove', id })} />
          <div aria-live="polite">{currentQuote ? <FinancialSummary {...currentQuote} /> : <>
            <p>Estimated subtotal {money(cartTotal(cart))}</p>
            {checkoutEnabled && <p>{quoteError || (quotation ? 'This quotation expired.' : 'Checking current prices…')}</p>}
            {checkoutEnabled && (quotation || quoteError) && <button type="button" onClick={refreshQuotation}>Request a new quote</button>}
          </>}</div>
          {canCheckout && <a className="button button-primary" href="#/checkout">
            {cart.some(line => line.issue) ? 'Review cart at checkout' : 'Checkout for pickup'}
          </a>}
        </div>
      </div>}
  </section>;
}
