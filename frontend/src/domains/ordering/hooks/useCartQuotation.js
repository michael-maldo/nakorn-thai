import { useEffect, useState } from 'react';
import { quoteOrder } from '../api/publicOrderWrites.js';
import { changedCombos, orderLines } from '../model/cartModel.js';

export default function useCartQuotation(cart, enabled = true) {
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState(null);

  useEffect(() => {
    if (!enabled || !cart.length) return;
    const controller = new AbortController();
    const timer = setTimeout(async () => {
      try {
        const quotation = await quoteOrder(orderLines(cart), controller.signal);
        if (!controller.signal.aborted) setResult({ cart, revision, quotation });
      } catch (failure) {
        if (!controller.signal.aborted) setResult({ cart, revision, error: failure instanceof TypeError
          ? 'Unable to verify your order total. Your cart has been preserved.' : failure.message });
      }
    }, 250);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [cart, enabled, revision]);

  const current = enabled && result?.cart === cart && result.revision === revision ? result : null;
  const changes = current?.quotation ? changedCombos(cart, current.quotation.comboLines ?? []) : [];
  return { changes, quotation: current?.quotation, quoteError: current?.error, refreshQuotation: () => setRevision(value => value + 1) };
}
