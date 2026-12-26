export interface CatalogEvent {
  id: number;
  name: string;
  startsAt: string;
}

function isEvent(value: unknown): value is CatalogEvent {
  if (typeof value !== 'object' || value === null) return false;
  const event = value as Record<string, unknown>;
  return typeof event.id === 'number' && Number.isFinite(event.id)
    && typeof event.name === 'string'
    && typeof event.startsAt === 'string'
    && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z$/.test(event.startsAt)
    && Number.isFinite(Date.parse(event.startsAt));
}

export async function fetchEvents(signal: AbortSignal): Promise<CatalogEvent[]> {
  const response = await fetch('/api/v1/events', { signal, headers: { Accept: 'application/json' } });
  if (!response.ok) throw new Error('Unable to load catalog');
  const data: unknown = await response.json();
  if (!Array.isArray(data) || !data.every(isEvent)) throw new Error('Invalid catalog response');
  return data;
}
