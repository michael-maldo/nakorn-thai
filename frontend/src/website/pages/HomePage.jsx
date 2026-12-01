import Header from '../components/Header';
import Hero from '../components/Hero';
import SignatureDishes from '../components/SignatureDishes';
import Features from '../components/Features';
import Location from '../components/Location';
import Testimonials from '../components/Testimonials';
import Footer from '../components/Footer';

export default function HomePage({ hash }) {
  return (
    <>
      <Header currentPage={hash === '#contact' ? 'Contact' : 'Home'} />
      <main>
        <Hero />
        <SignatureDishes />
        <Features />
        <Testimonials />
        <Location />
      </main>
      <Footer />
    </>
  );
}
