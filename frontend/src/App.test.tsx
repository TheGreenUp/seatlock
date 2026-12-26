import { act, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import App from './App';

const events = [
  { id: 30, name: '<img src=x onerror=alert(1)>', startsAt: '2026-12-12T18:00:00Z' },
  { id: 40, name: 'Board Game Night', startsAt: '2026-12-12T18:00:00Z' },
  { id: 10, name: 'Film Screening', startsAt: '2026-12-13T00:15:30Z' },
];
const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });
afterEach(() => vi.unstubAllGlobals());

describe('event catalog', () => {
  it('announces loading and requests the relative API', () => {
    const fetch = vi.fn(() => new Promise<Response>(() => {}));
    vi.stubGlobal('fetch', fetch);
    render(<App />);
    expect(screen.getByRole('status')).toHaveTextContent('Loading the event catalog.');
    expect(fetch).toHaveBeenCalledWith('/api/v1/events', expect.objectContaining({ signal: expect.any(AbortSignal) }));
  });

  it('shows an empty catalog', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json([])));
    render(<App />);
    expect(await screen.findByText('A little quiet, for now.')).toBeVisible();
    expect(screen.queryByRole('list')).not.toBeInTheDocument();
  });

  it('preserves server order, including tied timestamps, and renders names as text', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(events)));
    render(<App />);
    const list = await screen.findByRole('list');
    expect(within(list).getAllByRole('heading').map(heading => heading.textContent)).toEqual(events.map(event => event.name));
    expect(list.querySelector('img')).toBeNull();
    expect(screen.getByRole('status')).toHaveTextContent('3 events loaded.');
  });

  it('renders the same instant in UTC including seconds and a date boundary', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(events)));
    render(<App />);
    const list = await screen.findByRole('list');
    const times = list.querySelectorAll('time');
    expect(times[2]).toHaveAttribute('datetime', '2026-12-13T00:15:30Z');
    expect(times[2]).toHaveTextContent('13 December 2026');
    expect(times[2]).toHaveTextContent('00:15:30 UTC');
    expect(times[0]).toHaveTextContent('18:00:00 UTC');
  });

  it.each(['network', 'http'] as const)('recovers from a %s failure using keyboard retry', async failure => {
    const user = userEvent.setup();
    let finish!: (response: Response) => void;
    const fetch = vi.fn();
    if (failure === 'network') fetch.mockRejectedValueOnce(new TypeError('Network unavailable'));
    else fetch.mockResolvedValueOnce(new Response('undocumented error body', { status: 503 }));
    fetch.mockImplementationOnce(() => new Promise<Response>(resolve => { finish = resolve; }));
    vi.stubGlobal('fetch', fetch);
    render(<App />);
    expect(await screen.findByRole('alert')).toHaveTextContent("The calendar couldn't load.");
    screen.getByRole('button', { name: /try again/i }).focus();
    await user.keyboard('{Enter}');
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(screen.getByRole('status')).toHaveTextContent('Loading the event catalog.');
    finish(json(events));
    expect(await screen.findByRole('list')).toBeVisible();
    expect(fetch).toHaveBeenCalledTimes(2);
  });

  it.each([{}, [{ id: 1, name: 'Invalid', startsAt: 'yesterday' }], [{ id: 1, name: 'No timezone', startsAt: '2026-12-12T18:00:00' }]])('handles malformed response %j', async payload => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(json(payload)));
    render(<App />);
    expect(await screen.findByRole('alert')).toBeVisible();
    expect(screen.getByRole('button', { name: /try again/i })).toBeVisible();
  });

  it('handles invalid JSON', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('not json', { status: 200 })));
    render(<App />);
    expect(await screen.findByRole('alert')).toBeVisible();
  });

  it('aborts an in-flight request on unmount', () => {
    let signal: AbortSignal | undefined;
    vi.stubGlobal('fetch', vi.fn((_url, options: RequestInit) => {
      signal = options.signal as AbortSignal;
      return new Promise<Response>(() => {});
    }));
    const { unmount } = render(<App />);
    unmount();
    expect(signal?.aborted).toBe(true);
  });

  it('opens the chosen inventory and returns keyboard focus to the same event without reloading the catalog', async () => {
    const user = userEvent.setup();
    const fetch = vi.fn().mockResolvedValueOnce(json(events)).mockResolvedValueOnce(json([
      { id: 1, label: 'B 1', status: 'HELD' },
    ]));
    vi.stubGlobal('fetch', fetch);
    render(<App />);
    const action = await screen.findByRole('button', { name: 'View seats for Board Game Night' });
    action.focus();
    await user.keyboard('{Enter}');
    expect(await screen.findByRole('list', { name: 'Seat inventory' })).toHaveTextContent('B 1');
    expect(screen.getByRole('heading', { level: 1, name: 'Board Game Night' })).toHaveFocus();
    expect(fetch.mock.calls.map(([url]) => url)).toEqual(['/api/v1/events', '/api/v1/events/40/seats']);
    await user.tab({ shift: true });
    expect(screen.getByRole('button', { name: 'Back to catalog' })).toHaveFocus();
    await user.keyboard('{Enter}');
    expect(action).toHaveFocus();
    expect(screen.getByRole('list')).toBeVisible();
    expect(fetch).toHaveBeenCalledTimes(2);
  });

  it('leaving pending inventory aborts it and choosing another event cannot display the old seats', async () => {
    const user = userEvent.setup();
    let finish!: (response: Response) => void;
    let oldSignal!: AbortSignal;
    const fetch = vi.fn().mockResolvedValueOnce(json(events))
      .mockImplementationOnce((_url, options: RequestInit) => {
        oldSignal = options.signal as AbortSignal;
        return new Promise<Response>(resolve => { finish = resolve; });
      })
      .mockResolvedValueOnce(json([{ id: 2, label: 'New event seat', status: 'AVAILABLE' }]));
    vi.stubGlobal('fetch', fetch);
    render(<App />);
    await user.click(await screen.findByRole('button', { name: 'View seats for Board Game Night' }));
    await user.click(screen.getByRole('button', { name: 'Back to catalog' }));
    expect(oldSignal.aborted).toBe(true);
    await user.click(screen.getByRole('button', { name: 'View seats for Film Screening' }));
    expect(await screen.findByRole('list', { name: 'Seat inventory' })).toHaveTextContent('New event seat');
    // Let the obsolete request complete despite its aborted signal.
    await act(async () => finish(json([{ id: 1, label: 'Obsolete seat', status: 'HELD' }])));
    await screen.findByText('New event seat');
    expect(screen.queryByText('Obsolete seat')).not.toBeInTheDocument();
  });
});
