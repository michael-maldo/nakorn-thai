export const googleReviewListing = 'https://www.google.com/maps/search/?api=1&query=Nakorn%20Thai%20Restaurant%20%26%20Bar&query_place_id=ChIJmevpDuBp1moRh6tSIWiLTZk';

export async function loadTestimonials(signal, request = fetch) {
  const response = await request('/api/public/testimonials', { cache: 'no-store', signal });
  if (!response.ok) return [];
  const feed = await response.json();
  if (feed?.enabled !== true || !Array.isArray(feed.testimonials) || feed.testimonials.length > 9) return [];

  const seen = new Set();
  for (const card of feed.testimonials) {
    if (card?.source !== 'DIRECT_CUSTOMER' || typeof card.id !== 'string'
        || !card.id || seen.has(card.id) || typeof card.wording !== 'string' || !card.wording.trim()
        || typeof card.displayName !== 'string' || !card.displayName.trim()) return [];
    seen.add(card.id);
  }
  return feed.testimonials;
}
