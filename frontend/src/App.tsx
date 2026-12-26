import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { fetchEvents, type CatalogEvent } from './api/events';
import SeatInventory from './SeatInventory';

type CatalogState = { kind: 'loading' } | { kind: 'error' } | { kind: 'ready'; events: CatalogEvent[] };
const dateFormat = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'UTC', day: 'numeric', month: 'long', year: 'numeric',
});
const timeFormat = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'UTC', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
});

export default function App() {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<CatalogState>({ kind: 'loading' });
  const [selectedEvent, setSelectedEvent] = useState<CatalogEvent | null>(null);
  const returnTarget = useRef<HTMLButtonElement | null>(null);

  useLayoutEffect(() => {
    if (!selectedEvent) returnTarget.current?.focus();
  }, [selectedEvent]);

  useEffect(() => {
    const controller = new AbortController();
    setState({ kind: 'loading' });
    fetchEvents(controller.signal).then(
      events => { if (!controller.signal.aborted) setState({ kind: 'ready', events }); },
      () => { if (!controller.signal.aborted) setState({ kind: 'error' }); },
    );
    return () => controller.abort();
  }, [attempt]);

  return (
    <>
      <a className="skip-link" href="#catalog">{selectedEvent ? 'Skip to seats' : 'Skip to events'}</a>
      <header className="site-header">
        <a className="brand" href="/" aria-label="SeatLock home">
          <span className="brand-mark" aria-hidden="true">S</span>SeatLock<span className="accent">.</span>
        </a>
        <span className="header-caption">Good moments start here</span>
      </header>
      <main id="catalog" tabIndex={-1}>
        <div hidden={selectedEvent !== null}>
        <section className="intro" aria-labelledby="page-title">
          <p className="eyebrow"><span aria-hidden="true" /> THE EVENT CATALOG</p>
          <h1 id="page-title">Make time for<br /><em>something good.</em></h1>
          <p className="intro-copy">A night out. A new perspective. A moment together.<br />Discover what's on the calendar.</p>
          <div className="intro-art" aria-hidden="true">
            <div className="orbit" />
            <div className="ticket"><span>SEATLOCK</span><strong>Be<br />there.</strong><i /><small>A MOMENT TO REMEMBER</small></div>
            <span className="spark">✳</span>
          </div>
        </section>
        <section className="catalog" aria-labelledby="events-title">
          <div className="section-heading">
            <h2 id="events-title">On the calendar <span aria-hidden="true">↗</span></h2>
            <p>All times in UTC</p>
          </div>
          <div role="status">
            {state.kind === 'loading' && <div className="state-panel">
              <span className="loader" aria-hidden="true" /><h3>Finding your next moment…</h3><p>Loading the event catalog.</p>
            </div>}
            {state.kind === 'ready' && state.events.length === 0 && <div className="state-panel">
              <span className="state-symbol" aria-hidden="true">◷</span><h3>A little quiet, for now.</h3>
              <p>There are no events on the calendar yet. Check back soon.</p>
            </div>}
            {state.kind === 'ready' && state.events.length > 0 && <span className="sr-only">{state.events.length} events loaded.</span>}
          </div>
          {state.kind === 'error' && <div className="state-panel">
            <div role="alert"><h3>The calendar couldn't load.</h3><p>Please check your connection and try again.</p></div>
            <button onClick={() => setAttempt(value => value + 1)}>Try again <span aria-hidden="true">↗</span></button>
          </div>}
          {state.kind === 'ready' && state.events.length > 0 && <ol className="event-list">
            {state.events.map((event, index) => <li key={event.id} className="event-row">
              <span className="event-number" aria-hidden="true">{String(index + 1).padStart(2, '0')}</span>
              <h3>{event.name}</h3>
              <time dateTime={event.startsAt}>
                <span>{dateFormat.format(new Date(event.startsAt))}</span>
                <span className="event-hour">{timeFormat.format(new Date(event.startsAt))} UTC</span>
              </time>
              <button className="view-seats" aria-label={`View seats for ${event.name}`} onClick={click => {
                returnTarget.current = click.currentTarget;
                setSelectedEvent(event);
              }}>View seats</button>
            </li>)}
          </ol>}
        </section>
        </div>
        {selectedEvent && <SeatInventory key={selectedEvent.id} event={selectedEvent} onBack={() => setSelectedEvent(null)} />}
      </main>
      <footer><span>SeatLock<span className="accent">.</span></span><p>A place for your next experience.</p><span className="footer-note">SHOW UP. MAKE MEMORIES.</span></footer>
    </>
  );
}
