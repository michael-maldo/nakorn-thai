import { useEffect, useState } from 'react';
import { getComboOffers } from '../api/menuApi.js';

export default function useComboOffers(attempt = 0) {
  const [offers, setOffers] = useState([]);
  useEffect(() => {
    const controller = new AbortController();
    getComboOffers(controller.signal).then((next) => {
      if (!controller.signal.aborted) setOffers(next);
    }).catch(() => {
      if (!controller.signal.aborted) setOffers([]);
    });
    return () => controller.abort();
  }, [attempt]);
  return offers;
}
