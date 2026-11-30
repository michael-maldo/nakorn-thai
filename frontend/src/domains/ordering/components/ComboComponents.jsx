export default function ComboComponents({ components, quantity }) {
  return <ul>{components.map((component) => <li key={component.componentId}>
    {component.quantityPerCombo * quantity} × {component.itemName}
    {component.variationName && !component.itemName.toLowerCase().includes(component.variationName.toLowerCase())
      && <span> ({component.variationName})</span>}
    {component.options.length > 0 && <ul>{component.options.map((option) => <li key={option.optionId}>
      {component.quantityPerCombo * option.quantityPerComponent * quantity} × {option.name}
    </li>)}</ul>}
  </li>)}</ul>;
}
