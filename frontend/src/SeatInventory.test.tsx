import { act, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import SeatInventory from './SeatInventory';

const eventA = { id: 7, name: 'Evening A', startsAt: '2026-12-27T18:00:00Z' };
const eventB = { ...eventA, id: 8, name: 'Evening B' };
const seats = [
  { id: 10, label: '<b>A 01</b>', status: 'AVAILABLE' },
  { id: 20, label: '  A-02  ', status: 'HELD' },
  { id: 30, label: 'Balcony 3', status: 'AVAILABLE' },
];
const json = (data: unknown) => new Response(JSON.stringify(data), { status: 200 });
function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((res, rej) => { resolve = res; reject = rej; });
  return { promise, resolve, reject };
}
afterEach(() => vi.unstubAllGlobals());

describe('seat inventory', () => {
  it('loads only the selected event URL and announces delayed loading', () => {
    const fetch = vi.fn(() => new Promise<Response>(() => {}));
    vi.stubGlobal('fetch', fetch);
    render(<SeatInventory event={eventA} onBack={vi.fn()} />);
    expect(fetch).toHaveBeenCalledTimes(1);
    expect(fetch).toHaveBeenCalledWith('/api/v1/events/7/seats', expect.objectContaining({ signal: expect.any(AbortSignal) }));
    expect(screen.getByRole('status')).toHaveTextContent('Loading seats');
    expect(screen.getByRole('heading', { name: eventA.name })).toHaveFocus();
    expect(screen.getByRole('button', { name: 'Refresh seats' })).toHaveAttribute('aria-disabled', 'true');
    expect(screen.queryByRole('list')).not.toBeInTheDocument();
  });

  it('keeps exact labels, order and availability text without interpreting markup', async () => {
    const responseOrder = [seats[2], seats[0], seats[1]];
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(responseOrder)));
    render(<SeatInventory event={eventA} onBack={vi.fn()} />);
    const list = await screen.findByRole('list', { name: 'Seat inventory' });
    expect(within(list).getAllByRole('heading').map(el => el.textContent)).toEqual(responseOrder.map(seat => seat.label));
    expect(list.querySelector('b')).toBeNull();
    const items = within(list).getAllByRole('listitem');
    expect(items[0]).toHaveTextContent('Available');
    expect(items[2]).toHaveTextContent('Held');
    expect(screen.getByRole('status')).toHaveTextContent('3 seats loaded. 2 available, 1 held.');
    expect(screen.getByText(/Viewing this list does not reserve a seat/)).toBeVisible();
  });

  it('shows a clear empty state', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json([])));
    render(<SeatInventory event={eventA} onBack={vi.fn()} />);
    expect(await screen.findByText('No seats listed yet.')).toBeVisible();
    expect(screen.queryByRole('list')).not.toBeInTheDocument();
  });

  it('handles 404 without displaying server content and offers return to catalog', async () => {
    const user = userEvent.setup();
    const back = vi.fn();
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('secret database exception', { status: 404 })));
    render(<SeatInventory event={eventA} onBack={back} />);
    expect(await screen.findByRole('alert')).toHaveTextContent('Event not found.');
    expect(screen.queryByText(/secret database/)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Return to catalog' }));
    expect(back).toHaveBeenCalledTimes(1);
  });

  const failures = [
    ['network', () => Promise.reject(new TypeError('sensitive network error'))],
    ['http 500', () => Promise.resolve(new Response('secret exception', { status: 500 }))],
    ['http 400', () => Promise.resolve(new Response('secret exception', { status: 400 }))],
    ['invalid JSON', () => Promise.resolve(new Response('not json', { status: 200 }))],
    ['non-array', () => Promise.resolve(json({ seats }))],
    ['unknown status', () => Promise.resolve(json([{ ...seats[0], status: 'BOOKED' }]))],
    ['missing status', () => Promise.resolve(json([{ id: 1, label: 'A' }]))],
    ['invalid id', () => Promise.resolve(json([{ ...seats[0], id: -1 }]))],
    ['invalid label', () => Promise.resolve(json([{ ...seats[0], label: null }]))],
    ['duplicate ids', () => Promise.resolve(json([seats[0], seats[0]]))],
    ['null item', () => Promise.resolve(json([null]))],
  ] as const;
  it.each(failures)('recovers from %s with a new keyboard-triggered GET', async (_name, firstResponse) => {
    const user = userEvent.setup();
    const fetch = vi.fn().mockImplementationOnce(firstResponse).mockResolvedValueOnce(json(seats));
    vi.stubGlobal('fetch', fetch);
    render(<SeatInventory event={eventA} onBack={vi.fn()} />);
    expect(await screen.findByRole('alert')).toHaveTextContent("The seat inventory couldn't load.");
    expect(screen.queryByRole('list')).not.toBeInTheDocument();
    expect(screen.queryByText(/secret exception|sensitive network/)).not.toBeInTheDocument();
    screen.getByRole('button', { name: 'Try again' }).focus();
    await user.keyboard('{Enter}');
    expect(await screen.findByRole('list')).toBeVisible();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(fetch).toHaveBeenCalledTimes(2);
    for (const [url, options] of fetch.mock.calls) {
      expect(url).toBe('/api/v1/events/7/seats');
      expect(options.method).toBeUndefined();
      expect(options.body).toBeUndefined();
    }
  });

  it('refreshes AVAILABLE -> HELD -> AVAILABLE from successive authoritative responses', async () => {
    const user = userEvent.setup();
    const pending = deferred<Response>();
    const fetch = vi.fn()
      .mockResolvedValueOnce(json([seats[0]]))
      .mockImplementationOnce(() => pending.promise)
      .mockResolvedValueOnce(json([seats[0]]));
    vi.stubGlobal('fetch', fetch);
    render(<SeatInventory event={eventA} onBack={vi.fn()} />);
    expect(within(await screen.findByRole('list')).getByText('Available')).toBeVisible();
    const refresh = screen.getByRole('button', { name: 'Refresh seats' });
    refresh.focus();
    await user.keyboard('{Enter}');
    expect(refresh).toHaveFocus();
    expect(screen.getByRole('status')).toHaveTextContent('Loading seats');
    expect(screen.queryByRole('list')).not.toBeInTheDocument();
    await user.keyboard('{Enter}');
    expect(fetch).toHaveBeenCalledTimes(2);
    await act(async () => pending.resolve(json([{ ...seats[0], status: 'HELD' }])));
    expect(within(await screen.findByRole('list')).getByText('Held')).toBeVisible();
    await user.keyboard('{Enter}');
    expect(within(await screen.findByRole('list')).getByText('Available')).toBeVisible();
    expect(fetch).toHaveBeenCalledTimes(3);
    expect(fetch.mock.calls.every(([, options]) => options.method === undefined && options.body === undefined)).toBe(true);
  });

  it.each(['resolve', 'reject'] as const)('ignores a late A %s after switching to B even when transport ignores abort', async completion => {
    const pending = deferred<Response>();
    let aSignal!: AbortSignal;
    const fetch = vi.fn().mockImplementationOnce((_url, options: RequestInit) => {
      aSignal = options.signal as AbortSignal;
      return pending.promise;
    }).mockResolvedValueOnce(json([{ id: 1, label: 'B seat', status: 'HELD' }]));
    vi.stubGlobal('fetch', fetch);
    const { rerender } = render(<SeatInventory event={eventA} onBack={vi.fn()} />);
    rerender(<SeatInventory event={eventB} onBack={vi.fn()} />);
    expect(aSignal.aborted).toBe(true);
    expect(await screen.findByRole('list')).toHaveTextContent('B seat');
    await act(async () => {
      if (completion === 'resolve') pending.resolve(json([{ id: 2, label: 'Late A seat', status: 'AVAILABLE' }]));
      else pending.reject(new Error('Late A error'));
    });
    expect(screen.getByRole('list')).toHaveTextContent('B seat');
    expect(screen.queryByText('Late A seat')).not.toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.getByRole('heading', { name: eventB.name })).toHaveFocus();
  });

  it('clears loaded A data immediately while B loads', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(json(seats)).mockImplementationOnce(() => new Promise<Response>(() => {})));
    const { rerender } = render(<SeatInventory event={eventA} onBack={vi.fn()} />);
    await screen.findByRole('list');
    rerender(<SeatInventory event={eventB} onBack={vi.fn()} />);
    expect(screen.queryByRole('list')).not.toBeInTheDocument();
    expect(screen.getByRole('status')).toHaveTextContent('Loading seats');
  });

  it('aborts on unmount and ignores subsequent completion', async () => {
    const pending = deferred<Response>();
    let signal!: AbortSignal;
    vi.stubGlobal('fetch', vi.fn((_url, options: RequestInit) => {
      signal = options.signal as AbortSignal;
      return pending.promise;
    }));
    const { unmount } = render(<SeatInventory event={eventA} onBack={vi.fn()} />);
    unmount();
    expect(signal.aborted).toBe(true);
    await act(async () => pending.resolve(json(seats)));
    expect(screen.queryByRole('list')).not.toBeInTheDocument();
  });
});
