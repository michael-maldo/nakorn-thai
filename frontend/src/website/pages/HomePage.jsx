import Header from '../components/Header';
import Hero from '../components/Hero';
import SignatureDishes from '../components/SignatureDishes';
import Features from '../components/Features';
import Location from '../components/Location';
import Footer from '../components/Footer';

export default function HomePage({ hash }) {
  return (
    <>
      <Header currentPage={hash === '#contact' ? 'Contact' : 'Home'} />
      <main>
        <Hero />
        <SignatureDishes />
        <Features />
        <Location />
      </main>
      <Footer />
    </>
  );
}
