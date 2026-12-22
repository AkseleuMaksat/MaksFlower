import { ArrowDown, Sparkles } from 'lucide-react';
import { navigate } from '../router';
import { Photo } from '../ui/Photo';

export function Hero() {
  return (
    <section className="shell grid gap-10 pt-8 pb-14 lg:grid-cols-12 lg:gap-8 lg:pt-14 lg:pb-24">
      <div className="flex flex-col justify-center lg:col-span-7 lg:pr-10">
        <p className="eyebrow">Цветочный бутик · Алматы</p>
        <h1 className="mt-5 text-[2.7rem] leading-[1.02] text-emerald sm:text-6xl xl:text-[4.5rem]">
          MaksFlower — свежие букеты с гарантией наличия <em className="font-medium text-rose">даже 8 Марта</em>
        </h1>
        <p className="mt-6 max-w-md text-base leading-relaxed text-muted sm:text-lg">
          Остаток на витрине настоящий и обновляется на глазах. Букет бронируется за вами на 10 минут, пока вы платите.
        </p>
        <div className="mt-8 flex flex-col gap-3 sm:flex-row">
          <button type="button" data-testid="hero-cta-catalog" onClick={() => document.getElementById('catalog')?.scrollIntoView({ behavior: 'smooth' })} className="btn btn-primary min-h-13 !px-8">
            Выбрать букет
            <ArrowDown aria-hidden="true" className="size-4" />
          </button>
          <button type="button" data-testid="hero-cta-ai" onClick={() => navigate('/ai')} className="btn btn-ghost min-h-13 !px-8">
            <Sparkles aria-hidden="true" className="size-4 text-rose" />
            Подобрать с AI-флористом
          </button>
        </div>
      </div>
      <figure className="relative lg:col-span-5">
        <Photo slug="hero" eager alt="Букет в стеклянной вазе у окна флористической мастерской" className="aspect-[4/5] w-full rounded-t-[999px] rounded-b-2xl" />
        <figcaption className="absolute bottom-4 -left-2 max-w-[14rem] rounded-2xl border border-line bg-card/95 px-5 py-4 shadow-lift lg:-left-10">
          <span className="block font-display text-3xl font-semibold text-emerald">10 минут</span>
          <span className="block text-xs leading-snug text-muted">букет ждёт вашей оплаты и никому больше не достанется</span>
        </figcaption>
      </figure>
    </section>
  );
}
