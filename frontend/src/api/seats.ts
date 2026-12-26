export interface InventorySeat {
  id: number;
  label: string;
  status: 'AVAILABLE' | 'HELD';
}

export class EventNotFoundError extends Error {
  constructor() {
    super('Event not found');
    this.name = 'EventNotFoundError';
  }
}

function isSeat(value: unknown): value is InventorySeat {
  if (typeof value !== 'object' || value === null) return false;
  const seat = value as Record<string, unknown>;
  return typeof seat.id === 'number' && Number.isSafeInteger(seat.id) && seat.id > 0
    && typeof seat.label === 'string'
    && (seat.status === 'AVAILABLE' || seat.status === 'HELD');
}

export async function fetchSeats(eventId: number, signal: AbortSignal): Promise<InventorySeat[]> {
  if (!Number.isSafeInteger(eventId) || eventId <= 0) throw new Error('Invalid event identifier');
  const response = await fetch(`/api/v1/events/${eventId}/seats`, {
    signal,
    headers: { Accept: 'application/json' },
  });
  if (response.status === 404) throw new EventNotFoundError();
  if (!response.ok) throw new Error('Unable to load seats');
  const data: unknown = await response.json();
  if (!Array.isArray(data) || !data.every(isSeat)
    || new Set(data.map(seat => seat.id)).size !== data.length) {
    throw new Error('Invalid seat inventory response');
  }
  return data;
}
