import { useEffect, useState } from 'react';
import SectionTitle from './SectionTitle';
import { googleReviewListing, loadTestimonials } from './testimonialFeed';

export default function Testimonials() {
  const [cards, setCards] = useState([]);

  useEffect(() => {
    let pending;
    function refresh() {
      pending?.abort();
      const controller = new AbortController();
      pending = controller;
      loadTestimonials(controller.signal)
        .then(items => { if (!controller.signal.aborted) setCards(items); })
        .catch(() => { if (!controller.signal.aborted) setCards([]); });
    }
    function visibilityChanged() {
      pending?.abort();
      setCards([]);
      if (!document.hidden) refresh();
    }
    refresh();
    const interval = window.setInterval(visibilityChanged, 30_000);
    document.addEventListener('visibilitychange', visibilityChanged);
    return () => {
      pending?.abort();
      window.clearInterval(interval);
      document.removeEventListener('visibilitychange', visibilityChanged);
    };
  }, []);

  if (cards.length === 0) return null;
  return (
    <section className="testimonials section" aria-labelledby="testimonials-title">
      <div className="page-width">
        <SectionTitle eyebrow="Guest testimonials"><span id="testimonials-title">In our guests’ words</span></SectionTitle>
        <p className="testimonials-disclosure">Nakorn Thai selected these testimonials from feedback shared directly by guests. They are a selection of individual experiences.</p>
        <div className="testimonials-grid">
          {cards.map(card => (
            <figure className="testimonial-card" key={card.id}>
              <blockquote>{card.wording}</blockquote>
              <figcaption>{card.displayName} <span>Shared directly with Nakorn Thai</span></figcaption>
            </figure>
          ))}
        </div>
        <details className="testimonials-disclosure">
          <summary>How we publish testimonials</summary>
          <p>We select from genuine customer feedback submitted directly to Nakorn Thai. We publish the customer-approved wording and display name, and remove testimonials when permission expires or is withdrawn.</p>
          <p><a href="#contact">Contact Nakorn Thai about a testimonial</a>.</p>
        </details>
        <p className="testimonials-disclosure"><a href={googleReviewListing}>See the full Google review listing</a></p>
      </div>
    </section>
  );
}
