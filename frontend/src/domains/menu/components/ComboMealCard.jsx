import MenuPhoto from './MenuPhoto';
import ComboComponents from '../../ordering/components/ComboComponents.jsx';
import { configurationKey } from '../../ordering/model/cartModel.js';
import { money, remainingCartQuantity } from '../../ordering/model/cartReducer.js';

export default function ComboMealCard({ offer, cart, dispatch, onAdded }) {
  const { line, image, description, savingsPercentage } = offer;
  const remaining = remainingCartQuantity(cart, configurationKey(line));
  return <article className="restaurant-menu-item">
    {image ? <MenuPhoto src={image.url} alt={image.altText || line.name} className="restaurant-menu-photo" loading="lazy" />
      : <div className="dish-photo-placeholder combo-photo-placeholder">Photo coming soon</div>}
    <div className="restaurant-menu-item-content">
      <h3>{line.name}</h3>
      {description && <p>{description}</p>}
      <details>
        <summary>What’s included</summary>
        <ComboComponents components={line.components} quantity={1} />
      </details>
      <p>{line.savingsMinor > 0 && <><span>Standard price </span><s>{money(line.standardUnitPriceMinor)}</s><br /></>}
        <strong className="menu-unit-price">{money(line.unitPriceMinor)}</strong></p>
      {line.savingsMinor > 0 && <p>Save {money(line.savingsMinor)} ({savingsPercentage}%)</p>}
      <button type="button" className="button button-primary" disabled={!remaining || !offer.available} onClick={() => {
        dispatch({ type: 'add', line: { ...line, dishName: line.name, issue: '' } });
        onAdded(`${line.name} added to your cart.`);
      }} aria-label={`Add to cart: ${line.name}`}>{remaining ? 'Add to cart' : 'Cart limit reached'}</button>
    </div>
  </article>;
}
