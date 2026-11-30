import { useEffect, useRef, useState } from 'react';
import { useCart } from '../model/CartContext';
import { getOrderingOptions } from '../api/orderApi';
import { observeOptions } from '../../restaurant/model/observeOptions.js';
import Cart from './Cart';

export default function CartDock() {
  const { cart, notice, dismissNotice } = useCart();
  const dialog = useRef(null);
  const trigger = useRef(null);
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [inCheckout, setInCheckout] = useState(() => ['#/cart', '#/checkout'].includes(window.location.hash.split('?')[0]));
  const [enabled, setEnabled] = useState(null);
  const [orderingMessage, setOrderingMessage] = useState('Online ordering is closed or unavailable.');
  const count = cart.reduce((sum, line) => sum + line.quantity, 0);
  useEffect(() => {
    document.body.classList.toggle('has-cart-dock', count > 0 && !inCheckout);
    if (!count) dialog.current?.close();
    return () => document.body.classList.remove('has-cart-dock');
  }, [count, inCheckout]);
  useEffect(() => {
    const close = () => {
      dialog.current?.close();
      setInCheckout(['#/cart', '#/checkout'].includes(window.location.hash.split('?')[0]));
    };
    window.addEventListener('hashchange', close);
    return () => window.removeEventListener('hashchange', close);
  }, []);
  useEffect(() => {
    if (!drawerOpen) return;
    return observeOptions(getOrderingOptions, options => {
      setEnabled(options.enabled === true);
      setOrderingMessage(options.message || 'Online ordering is closed or unavailable.');
    }, () => {
      setEnabled(false);
      setOrderingMessage('Ordering availability could not be checked. Please try again.');
    });
  }, [drawerOpen]);
  function open() {
    dialog.current?.showModal();
    setEnabled(null);
    setDrawerOpen(true);
  }
  return <>
    {notice && <aside className="cart-notice" role="status"><p>{notice}</p><a href="#/menu">Choose dishes</a> <a href="#/checkout">Check saved submission</a> <button type="button" onClick={dismissNotice}>Dismiss</button></aside>}
    {count > 0 && !inCheckout && <div className="cart-dock"><button ref={trigger} className="button button-primary" onClick={open} aria-haspopup="dialog"><span>View cart · {count} {count === 1 ? 'item' : 'items'}</span></button></div>}
    <dialog ref={dialog} className="cart-dialog" aria-labelledby="cart-dialog-title" onClose={() => { setDrawerOpen(false); trigger.current?.focus(); }} onClick={(event) => { if (event.target === dialog.current) dialog.current.close(); }}>
      <div className="cart-dialog-heading"><h2 id="cart-dialog-title">Your shopping cart</h2><button type="button" autoFocus onClick={() => dialog.current.close()} aria-label="Close shopping cart">Close ×</button></div>
      <p>{enabled === null ? 'Checking ordering availability…' : enabled ? 'Order for pickup. Staff will confirm your order. Review pricing and choose how to pay at checkout.' : `${orderingMessage} Your cart is saved.`}</p>
      <a href="#/cart">View full cart</a>
      <Cart checkoutEnabled={enabled === true} open={drawerOpen} />
    </dialog>
  </>;
}
