import { useEffect, useState } from 'react';
import Header from '../../../website/components/Header';
import { observeOptions } from '../../restaurant/model/observeOptions.js';
import { getOrderingOptions } from '../api/orderApi.js';
import Cart from '../components/Cart.jsx';
import '../../../styles/checkout.css';

export default function CartPage() {
  const [status, setStatus] = useState({ enabled: false, message: 'Checking ordering availability…' });
  useEffect(() => observeOptions(getOrderingOptions, setStatus,
    error => setStatus({ enabled: false, message: error.message })), []);
  return <><Header /><main className="restaurant-menu page-width customer-checkout">
    <h1>Your shopping cart</h1>
    {!status.enabled && <p role="status">{status.message}</p>}
    <Cart checkoutEnabled={status.enabled} full />
    <a href="#/menu">Back to menu</a>
  </main></>;
}
