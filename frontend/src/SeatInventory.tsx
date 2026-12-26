import { useEffect, useRef, useState } from 'react';
import type { CatalogEvent } from './api/events';
import { EventNotFoundError, fetchSeats, type InventorySeat } from './api/seats';

type InventoryState = { eventId: number } & (
  { kind: 'loading' } | { kind: 'error' } | { kind: 'not-found' }
  | { kind: 'ready'; seats: InventorySeat[] }
);

interface Props {
  event: CatalogEvent;
  onBack: () => void;
}

export default function SeatInventory({ event, onBack }: Props) {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<InventoryState>({ eventId: event.id, kind: 'loading' });
  const heading = useRef<HTMLHeadingElement>(null);

  useEffect(() => { heading.current?.focus(); }, [event.id]);

  useEffect(() => {
    const controller = new AbortController();
    setState({ eventId: event.id, kind: 'loading' });
    fetchSeats(event.id, controller.signal).then(
      seats => {
        if (!controller.signal.aborted) setState({ eventId: event.id, kind: 'ready', seats });
      },
      error => {
        if (!controller.signal.aborted) {
          setState({ eventId: event.id, kind: error instanceof EventNotFoundError ? 'not-found' : 'error' });
        }
      },
    );
    return () => controller.abort();
  }, [event.id, attempt]);

  // Hide old data on the render that precedes a changed event's request effect.
  const current: InventoryState = state.eventId === event.id ? state : { eventId: event.id, kind: 'loading' };
  const loading = current.kind === 'loading';

  return (
    <section className="inventory" aria-labelledby="inventory-title">
      <button className="back-button" onClick={onBack}>Back to catalog</button>
      <p className="eyebrow">SEAT INVENTORY</p>
      <h1 id="inventory-title" ref={heading} tabIndex={-1}>{event.name}</h1>
      <div className="inventory-toolbar">
        <p id="snapshot-note">Availability is a snapshot from the latest request. Refresh for current availability.
          Viewing this list does not reserve a seat.</p>
        <button aria-disabled={loading} onClick={() => { if (!loading) setAttempt(value => value + 1); }}>
          Refresh seats
        </button>
      </div>
      <div role="status">
        {loading && <div className="state-panel">
          <span className="loader" aria-hidden="true" /><h2>Loading seats…</h2><p>Checking this event's inventory.</p>
        </div>}
        {current.kind === 'ready' && current.seats.length === 0 && <div className="state-panel">
          <h2>No seats listed yet.</h2><p>This event has no seats in its inventory.</p>
        </div>}
        {current.kind === 'ready' && current.seats.length > 0 && <span className="sr-only">
          {current.seats.length} seats loaded. {current.seats.filter(seat => seat.status === 'AVAILABLE').length} available,
          {' '}{current.seats.filter(seat => seat.status === 'HELD').length} held.
        </span>}
      </div>
      {current.kind === 'not-found' && <div className="state-panel">
        <div role="alert"><h2>Event not found.</h2><p>This event may no longer be available. Return to the catalog to choose another event.</p></div>
        <button onClick={onBack}>Return to catalog</button>
      </div>}
      {current.kind === 'error' && <div className="state-panel">
        <div role="alert"><h2>The seat inventory couldn't load.</h2><p>Please try again. No availability could be confirmed.</p></div>
        <button onClick={() => setAttempt(value => value + 1)}>Try again</button>
      </div>}
      {current.kind === 'ready' && current.seats.length > 0 && <>
        <div className="seat-legend" aria-label="Availability legend">
          <span><span className="seat-symbol" aria-hidden="true">✓</span> Available</span>
          <span><span className="seat-symbol" aria-hidden="true">−</span> Held</span>
        </div>
        <ol className="seat-list" aria-label="Seat inventory" aria-describedby="snapshot-note">
          {current.seats.map(seat => <li key={seat.id} className="seat-card">
            <h2 className="seat-label">{seat.label}</h2>
            <span className={`seat-status seat-status-${seat.status.toLowerCase()}`}>
              <span className="seat-symbol" aria-hidden="true">{seat.status === 'AVAILABLE' ? '✓' : '−'}</span>
              {seat.status === 'AVAILABLE' ? 'Available' : 'Held'}
            </span>
          </li>)}
        </ol>
      </>}
    </section>
  );
}
